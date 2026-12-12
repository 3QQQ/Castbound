package dev.forgebound.equipment;

import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.PackData;
import dev.forgebound.material.TraitAction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.event.entity.living.LivingDropsEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Resolves one pack rule per victim, then rolls its drops independently. */
final class SeveringDrops {
    private static final Codec<Double> PROBABILITY = Codec.doubleRange(0,1);
    private static final Codec<Either<ResourceLocation,TagKey<EntityType<?>>>> ENTITY = Codec.either(
            ResourceLocation.CODEC,TagKey.hashedCodec(Registries.ENTITY_TYPE));
    private static MaterialReload.Extension<List<ActiveRule>> rules;

    private record Drop(ResourceLocation item, int count, double perLevel, double lootingBonus, boolean adultsOnly, boolean unique) {
        private static final Codec<Drop> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                ResourceLocation.CODEC.fieldOf("item").forGetter(Drop::item),
                Codec.intRange(1,64).optionalFieldOf("count",1).forGetter(Drop::count),
                PROBABILITY.fieldOf("chance_per_level").forGetter(Drop::perLevel),
                PROBABILITY.optionalFieldOf("looting_bonus",0d).forGetter(Drop::lootingBonus),
                Codec.BOOL.optionalFieldOf("adults_only",false).forGetter(Drop::adultsOnly),
                Codec.BOOL.optionalFieldOf("unique",false).forGetter(Drop::unique)
        ).apply(fields,Drop::new));
    }

    private record Rule(Either<ResourceLocation,TagKey<EntityType<?>>> entity, List<Drop> drops) {
        private static final Codec<Rule> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                ENTITY.fieldOf("entity").forGetter(Rule::entity),
                Drop.CODEC.listOf(0,16).fieldOf("drops").forGetter(Rule::drops)
        ).apply(fields,Rule::new));

        boolean matches(EntityType<?> type) {
            return entity.map(id -> id.equals(BuiltInRegistries.ENTITY_TYPE.getKey(type)),type::is);
        }
    }

    private record ResolvedDrop(Drop drop, Item item) {}
    private record ActiveRule(Rule rule, List<ResolvedDrop> drops) {}

    private SeveringDrops() {}

    static void register() {
        rules = MaterialReload.registerData(EquipmentContent.id("severing_drops"), (packs,catalog) -> packs
                .read("forgebound/severing_drops",Rule.CODEC).values().stream()
                .sorted(Comparator.comparingInt(PackData.Entry<Rule>::priority).reversed()
                        .thenComparing(entry -> entry.value().entity().right().isPresent())
                        .thenComparing(PackData.Entry::id))
                .map(entry -> {
                    var rule = entry.value();
                    var drops = rule.drops().stream().flatMap(drop -> BuiltInRegistries.ITEM.getOptional(drop.item())
                            .filter(item -> item != Items.AIR).stream().map(item -> new ResolvedDrop(drop,item))).toList();
                    return new ActiveRule(rule,drops);
                }).toList());
    }

    static List<ItemStack> drops(ServerPlayer player, LivingDropsEvent event, List<TriggeredMaterialTraits.Applied> actions) {
        if (!event.isRecentlyHit()) return List.of();
        double strength = actions.stream().filter(action -> action.rule().kind() == TraitAction.Kind.SEVERING)
                .mapToDouble(action -> action.rule().chance() * action.rank()).sum();
        if (strength <= 0) return List.of();
        var active = rules.get(player.server.getResourceManager());
        if (active == null) return List.of();
        var victim = event.getEntity();
        var matching = active.stream().filter(rule -> rule.rule().matches(victim.getType())).findFirst().orElse(null);
        if (matching == null || matching.drops().isEmpty()) return List.of();
        int looting = LootLuck.effectiveLooting(event.getSource());
        var result = new ArrayList<ItemStack>();
        for (var resolved : matching.drops()) {
            var drop = resolved.drop();
            var item = resolved.item();
            if (drop.adultsOnly() && victim.isBaby()) continue;
            if (drop.unique() && (event.getDrops().stream().anyMatch(entity -> entity.getItem().is(item))
                    || result.stream().anyMatch(stack -> stack.is(item)))) continue;
            double chance = drop.perLevel() * strength + drop.lootingBonus() * looting;
            if (chance <= 0 || chance < 1 && player.getRandom().nextDouble() >= chance) continue;
            var stack = new ItemStack(item);
            for (int left = drop.count(); left > 0; left -= stack.getMaxStackSize())
                result.add(stack.copyWithCount(Math.min(left,stack.getMaxStackSize())));
        }
        return result;
    }
}
