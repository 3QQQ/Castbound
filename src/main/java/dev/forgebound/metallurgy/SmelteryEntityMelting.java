package dev.forgebound.metallurgy;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.PackData;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.material.Fluid;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/** Classic living inputs in a formed furnace containing liquid. */
final class SmelteryEntityMelting {
    private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("forgebound", "smeltery");
    private static final ResourceKey<DamageType> DAMAGE = ResourceKey.create(Registries.DAMAGE_TYPE, ID);
    private static final Codec<Either<ResourceLocation, TagKey<EntityType<?>>>> ENTITY = Codec.either(
            ResourceLocation.CODEC, TagKey.hashedCodec(Registries.ENTITY_TYPE));
    private static MaterialReload.Extension<List<ActiveRule>> rules;

    private record Yield(ResourceLocation liquid, int amount, Optional<Integer> babyAmount) {
        private static final Codec<Integer> AMOUNT = Codec.intRange(1, 10_000);
        static final Codec<Yield> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                ResourceLocation.CODEC.fieldOf("fluid").forGetter(Yield::liquid),
                AMOUNT.fieldOf("amount").forGetter(Yield::amount),
                AMOUNT.optionalFieldOf("baby_amount").forGetter(Yield::babyAmount)
        ).apply(fields, Yield::new));

        int volume(LivingEntity entity) { return entity.isBaby() ? babyAmount.orElse(amount) : amount; }
    }

    private record Rule(Optional<Either<ResourceLocation, TagKey<EntityType<?>>>> entity, Optional<Yield> result) {
        static final Codec<Rule> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                ENTITY.optionalFieldOf("entity").forGetter(Rule::entity),
                Yield.CODEC.optionalFieldOf("result").forGetter(Rule::result)
        ).apply(fields, Rule::new));

        int specificity() { return entity.map(selector -> selector.left().isPresent() ? 2 : 1).orElse(0); }

        boolean matches(EntityType<?> type) {
            return entity.map(selector -> selector.map(id -> id.equals(BuiltInRegistries.ENTITY_TYPE.getKey(type)), type::is)).orElse(true);
        }
    }

    private record ActiveRule(Rule rule, Fluid liquid) {}

    private SmelteryEntityMelting() {}

    static void register() {
        rules = MaterialReload.registerData(ID.withSuffix("_entity_melting"), (packs, catalog) -> load(packs));
    }

    private static List<ActiveRule> load(PackData packs) {
        return packs.read("forgebound/smeltery_entity_melting", Rule.CODEC).values().stream()
                .sorted(Comparator.comparingInt(PackData.Entry<Rule>::priority).reversed()
                        .thenComparing(Comparator.comparingInt((PackData.Entry<Rule> entry) -> entry.value().specificity()).reversed())
                        .thenComparing(PackData.Entry::id))
                .flatMap(entry -> {
                    var rule = entry.value();
                    if (rule.result().isEmpty()) return Stream.of(new ActiveRule(rule, null));
                    return BuiltInRegistries.FLUID.getOptional(rule.result().orElseThrow().liquid())
                            .filter(liquid -> liquid != Fluids.EMPTY)
                            .stream().map(liquid -> new ActiveRule(rule, liquid));
                }).toList();
    }

    static void melt(ServerLevel level, SmelteryBlockEntity furnace) {
        var active = rules.get(level.getServer().getResourceManager());
        if (active == null || active.isEmpty()) return;
        var entities = level.getEntitiesOfClass(LivingEntity.class, furnace.structure().interior(), LivingEntity::isAlive);
        if (entities.isEmpty()) return;
        var damage = new DamageSource(level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(DAMAGE));
        for (var entity : entities) {
            if (furnace.tank.isEmpty() || furnace.isRemoved() || furnace.structure() == null) return;
            var result = fluidFor(active,entity);
            if (result.isEmpty() || !entity.hurt(damage,5F) || !furnace.refreshStructure()) continue;
            if (!furnace.tank.isEmpty() && furnace.tank.fill(result, FluidAction.SIMULATE) == result.getAmount()) {
                furnace.tank.fill(result, FluidAction.EXECUTE);
            }
        }
    }

    static FluidStack fluidFor(ServerLevel level,LivingEntity entity) {
        var active = rules.get(level.getServer().getResourceManager());
        return active == null ? FluidStack.EMPTY : fluidFor(active,entity);
    }

    private static FluidStack fluidFor(List<ActiveRule> active,LivingEntity entity) {
        var match = active.stream().filter(rule -> rule.rule().matches(entity.getType())).findFirst().orElse(null);
        return match == null || match.liquid() == null ? FluidStack.EMPTY
                : new FluidStack(match.liquid(),match.rule().result().orElseThrow().volume(entity));
    }
}
