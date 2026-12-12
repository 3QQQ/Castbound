package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.MaterialTraits;
import dev.forgebound.material.TraitAction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.TreeMap;
import java.util.function.Function;
import org.jetbrains.annotations.Nullable;

/** Resolves shared ranged effects for item use, client rendering and the projectile snapshot. */
record RangedTraitEffects(double charge, double spread, int multishot, int pierce, double zoom, boolean fins, boolean returning,
                          Flight flight,int crystalWear, boolean barebow, boolean redirected, boolean sinistral,int warCapacity,double warRate,
                          int blockBounces,List<ResourceLocation> crystalItems) {
    record Flight(double velocity,double damage,int fuseTicks,double shooterDamage,double impactSurvival) {
        static final Flight NONE = new Flight(0,0,0,0,0);
        static final MapCodec<Flight> CODEC = RecordCodecBuilder.mapCodec(fields -> fields.group(
                Codec.doubleRange(-.75,2).optionalFieldOf("velocity",0d).forGetter(Flight::velocity),
                Codec.doubleRange(0,16).optionalFieldOf("damage",0d).forGetter(Flight::damage),
                Codec.intRange(0,1200).optionalFieldOf("fuse_ticks",0).forGetter(Flight::fuseTicks),
                Codec.doubleRange(0,8).optionalFieldOf("shooter_damage",0d).forGetter(Flight::shooterDamage),
                Codec.doubleRange(0,1).optionalFieldOf("impact_survival",0d).forGetter(Flight::impactSurvival)
        ).apply(fields,Flight::new));
    }

    static final RangedTraitEffects NONE = new RangedTraitEffects(0,1,0,0,0,false,false,Flight.NONE,0,false,false,false,0,0,0,List.of());
    static final Codec<RangedTraitEffects> CODEC = RecordCodecBuilder.create(fields -> fields.group(
            Codec.doubleRange(0, .75).fieldOf("charge").forGetter(RangedTraitEffects::charge),
            Codec.doubleRange(.05, 4).fieldOf("spread").forGetter(RangedTraitEffects::spread),
            Codec.intRange(0, 2).fieldOf("multishot").forGetter(RangedTraitEffects::multishot),
            Codec.intRange(0, 5).fieldOf("pierce").forGetter(RangedTraitEffects::pierce),
            Codec.doubleRange(0, .75).fieldOf("zoom").forGetter(RangedTraitEffects::zoom),
            Codec.BOOL.fieldOf("fins").forGetter(RangedTraitEffects::fins),
            Codec.BOOL.fieldOf("returning").forGetter(RangedTraitEffects::returning),
            Flight.CODEC.forGetter(RangedTraitEffects::flight),
            Codec.intRange(0,20).optionalFieldOf("crystal_wear",0).forGetter(RangedTraitEffects::crystalWear),
            Codec.BOOL.optionalFieldOf("barebow",false).forGetter(RangedTraitEffects::barebow),
            Codec.BOOL.optionalFieldOf("redirected",false).forGetter(RangedTraitEffects::redirected),
            Codec.BOOL.optionalFieldOf("sinistral",false).forGetter(RangedTraitEffects::sinistral),
            Codec.intRange(0,100).optionalFieldOf("war_capacity",0).forGetter(RangedTraitEffects::warCapacity),
            Codec.doubleRange(0,.05).optionalFieldOf("war_rate",0d).forGetter(RangedTraitEffects::warRate),
            Codec.intRange(0,TraitAction.MAX_PROJECTILE_BOUNCES).optionalFieldOf("block_bounces",0).forGetter(RangedTraitEffects::blockBounces),
            ResourceLocation.CODEC.listOf(0,8).optionalFieldOf("crystal_items",List.of()).forGetter(RangedTraitEffects::crystalItems)
    ).apply(fields, RangedTraitEffects::new));

    static RangedTraitEffects get(ItemStack stack) {
        return stack.getOrDefault(EquipmentContent.RANGED_TRAIT_EFFECTS.get(), NONE);
    }

    double velocity() { return flight.velocity(); }
    double damage() { return flight.damage(); }
    int fuseTicks() { return flight.fuseTicks(); }
    double shooterDamage() { return flight.shooterDamage(); }
    double impactSurvival() { return flight.impactSurvival(); }

    ItemStack crystalRound(@Nullable RandomSource random) {
        if (crystalWear <= 0) return ItemStack.EMPTY;
        if (crystalItems.isEmpty()) return Items.AMETHYST_SHARD.getDefaultInstance();
        var available = crystalItems.stream().map(BuiltInRegistries.ITEM::getOptional).flatMap(Optional::stream)
                .filter(item -> item != Items.AIR).toList();
        if (available.isEmpty()) return ItemStack.EMPTY;
        int index = random == null || available.size()==1 ? 0 : random.nextInt(available.size());
        return available.get(index).getDefaultInstance();
    }

    boolean isCrystalRound(ItemStack stack) {
        return crystalWear > 0 && (crystalItems.isEmpty() ? stack.is(Items.AMETHYST_SHARD)
                : crystalItems.contains(BuiltInRegistries.ITEM.getKey(stack.getItem())));
    }

    static boolean refresh(ItemStack stack, MaterialTraits rules, List<ForgeboundApi.Part> parts) {
        var type = EquipmentContent.RANGED_TRAIT_EFFECTS.get();
        var kind = EquipmentContent.gearKind(stack);
        if (kind == null || !kind.isRanged() && kind != ToolKind.DAGGER) return stack.remove(type) != null;
        var levels = EquipmentActions.equipmentTraits(rules,stack,parts,false);
        double survival = kind.hasReserve() ? MaterialWearActions.projectileSurvival(rules, stack, levels,
                EquipmentActions.equipmentTraits(rules,stack,parts,true)) : 0;
        var next = resolve(rules, stack, parts, levels, survival);
        if (next.equals(NONE)) return stack.remove(type) != null;
        if (next.equals(stack.get(type))) return false;
        stack.set(type, next);
        return true;
    }

    static Map<ResourceLocation,Integer> ammunitionLevels(ServerLevel level, ItemStack launcher, ItemStack ammo) {
        return ammunitionLevels(level,launcher,ammo,false);
    }

    static Map<ResourceLocation,Integer> ammunitionLevels(ServerLevel level, ItemStack launcher, ItemStack ammo, boolean nativeOnly) {
        var levels = EquipmentActions.equipmentTraits(level,ammo,nativeOnly);
        if (levels.isEmpty() || !get(launcher).redirected() || launcher == ammo) return levels;
        var kind = EquipmentContent.gearKind(ammo);
        if (kind == null || !kind.hasReserve()) return levels;
        var parts = EquipmentContent.traitParts(ammo);
        if (parts.isEmpty() || !parts.getFirst().role().equals("head")) return levels;
        var rules = MaterialReload.traitRules(level.getServer().getResourceManager());
        var adjusted = new TreeMap<>(levels);
        rules.partTraits(parts.getFirst(),0).forEach((id,rank) ->
                adjusted.computeIfPresent(id,(key,active) -> Math.clamp((long)active + rank,1,Integer.MAX_VALUE)));
        return adjusted;
    }

    static RangedTraitEffects launchAmmo(ServerLevel level, ItemStack launcher, ItemStack ammo) {
        var kind = EquipmentContent.gearKind(ammo);
        if (!get(launcher).redirected() || kind == null || !kind.hasReserve()) return get(ammo);
        var rules = MaterialReload.traitRules(level.getServer().getResourceManager());
        var levels = ammunitionLevels(level,launcher,ammo);
        return resolve(rules, ammo, EquipmentContent.traitParts(ammo), levels, MaterialWearActions.projectileSurvival(rules, ammo, levels,
                ammunitionLevels(level,launcher,ammo,true)));
    }

    static boolean carriedFins(ServerLevel level,ItemStack gear) {
        var rules = MaterialReload.traitRules(level.getServer().getResourceManager());
        return EquipmentActions.equipmentTraits(level, gear, false).keySet().stream()
                .anyMatch(id -> rules.action(id).filter(action -> action.kind() == TraitAction.Kind.FINS).isPresent());
    }

    private static RangedTraitEffects resolve(MaterialTraits rules, ItemStack gear, List<ForgeboundApi.Part> parts,
                                              Map<ResourceLocation,Integer> levels, double impactSurvival) {
        double charge = 0;
        double spread = 1;
        double zoom = 0;
        double velocity = 0;
        double damage = 0;
        int multishot = 0;
        int pierce = 0;
        int crystalWear = 0;
        List<ResourceLocation> crystalItems = List.of();
        int fuse = 0;
        double shooterDamage = 0;
        boolean fins = false;
        boolean returning = false;
        boolean barebow = false;
        boolean redirected = false;
        boolean sinistral = false;
        int warCapacity = 0;
        double warRate = 0;
        int blockBounces = 0;
        for (var binding : levels.entrySet()) {
            var action = rules.action(binding.getKey()).orElse(null);
            if (action == null) continue;
            double value = action.scope().amountStat().isEmpty() ? action.equippedAmount(binding.getValue())
                    : TriggeredMaterialTraits.fittedAmount(rules, gear, parts, binding.getKey(), action, binding.getValue());
            switch (action.kind()) {
                case QUICK_CHARGE -> charge += value;
                case PRECISE_SHOT -> spread -= value;
                case ERRATIC_SHOT -> spread += value;
                case MULTISHOT -> {
                    if (!action.scope().ammoMultishot()) multishot += (int) value;
                }
                case IMPALING -> pierce += (int)value;
                case SCOPE -> zoom += value;
                case FINS -> fins = true;
                case RETURNING -> returning = true;
                case PROJECTILE_STATS -> {
                    var stats = action.equipped().projectile().orElseThrow();
                    int rank = Math.min(binding.getValue(),action.levelCap());
                    var tuning = projectileAmounts(stats, rank,
                            stat -> EquipmentActions.actionStat(rules, gear, parts, binding.getKey(), stat.model(), stat.stat()));
                    velocity += tuning.velocity();
                    spread += tuning.spread();
                    damage += tuning.damage();
                    if (stats.fuseTicks() > 0 && (fuse == 0 || stats.fuseTicks() < fuse)) fuse = stats.fuseTicks();
                    shooterDamage = Math.max(shooterDamage,stats.shooterDamage()*rank);
                }
                case CRYSTALSHOT -> {
                    if (value > crystalWear || value == crystalWear && crystalItems.isEmpty()) {
                        crystalWear = (int)value;
                        crystalItems = action.equipped().crystalItems();
                    }
                }
                case PROJECTILE_BOUNCE -> blockBounces = Math.max(blockBounces,(int)value);
                case BAREBOW -> barebow = true;
                case REDIRECTED -> redirected = true;
                case SINISTRAL -> sinistral = true;
                case WAR_CHARGE -> {
                    warCapacity = Math.max(warCapacity,action.reserve().capacity());
                    warRate = Math.max(warRate,Math.min(.05,value));
                }
                default -> { }
            }
        }
        var flight = new Flight(Math.clamp(velocity,-.75,2),Math.min(16,damage),fuse,Math.min(8,shooterDamage),impactSurvival);
        return new RangedTraitEffects(Math.min(.75, charge), Math.clamp(spread, .05, 4), Math.min(2, multishot),
                Math.min(5, pierce), Math.min(.75, zoom), fins, returning,flight,crystalWear,barebow,redirected,sinistral,
                warCapacity,warRate,blockBounces,crystalItems);
    }

    record ProjectileAmounts(double velocity, double spread, double damage) {}

    static ProjectileAmounts projectileAmounts(TraitAction.ProjectileTuning tuning, int rank,
                                                Function<TraitAction.ModelStat,OptionalDouble> model) {
        double velocity = tuning.velocityStat().map(model).orElseGet(OptionalDouble::empty).orElse(tuning.velocity());
        double spread = tuning.spreadStat().map(model).orElseGet(OptionalDouble::empty).orElse(tuning.spread());
        double damage = tuning.damageStat().map(model).orElseGet(OptionalDouble::empty).orElse(tuning.damage());
        return new ProjectileAmounts(Math.clamp(velocity, -.75, 2) * rank, Math.clamp(spread, -.95, 3) * rank,
                Math.clamp(damage, 0, 16) * rank);
    }

    int chargeTicks(int original) {
        return original <= 1 || charge == 0 ? original : Math.max(1, (int)Math.ceil(original * (1 - charge)));
    }
}
