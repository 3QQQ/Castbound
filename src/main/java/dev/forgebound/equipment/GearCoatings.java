package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.material.MaterialTraits;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.TraitAction;
import dev.forgebound.material.TraitAction.Coating;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;

/** Stores refillable wear buffers independently of an item's base durability. */
final class GearCoatings {
    static final int MAX_POINTS = 4096;

    record Points(int barkskin,int overslime,int frostshield,int sharedBarkskin) {
        static final Points EMPTY = new Points(0,0,0,0);
        static final Codec<Points> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.intRange(0,MAX_POINTS).optionalFieldOf("barkskin",0).forGetter(Points::barkskin),
                Codec.intRange(0,MAX_POINTS).optionalFieldOf("overslime",0).forGetter(Points::overslime),
                Codec.intRange(0,MAX_POINTS).optionalFieldOf("frostshield",0).forGetter(Points::frostshield),
                Codec.intRange(0,MAX_POINTS).optionalFieldOf("shared_barkskin",0).forGetter(Points::sharedBarkskin)
        ).apply(fields,Points::new));

        int get(Coating coating) {
            return switch (coating) {
                case BARKSKIN -> barkskin;
                case OVERSLIME -> overslime;
                case FROSTSHIELD -> frostshield;
            };
        }

        Points with(Coating coating,int value) {
            return switch (coating) {
                case BARKSKIN -> new Points(value,overslime,frostshield,sharedBarkskin);
                case OVERSLIME -> new Points(barkskin,value,frostshield,sharedBarkskin);
                case FROSTSHIELD -> new Points(barkskin,overslime,value,sharedBarkskin);
            };
        }

        Points withSharedBarkskin(int value) {
            return new Points(barkskin,overslime,frostshield,value);
        }

        Points add(Coating coating,int points) {
            return with(coating,Math.min(MAX_POINTS,get(coating) + points));
        }

    }

    private GearCoatings() {}

    static Points points(ItemStack stack) { return stack.getOrDefault(EquipmentContent.COATING_POINTS.get(),Points.EMPTY); }

    static Points limits(ItemStack stack) { return stack.getOrDefault(EquipmentContent.COATING_LIMITS.get(),Points.EMPTY); }

    static Points capacities(MaterialTraits rules,ItemStack stack,List<ForgeboundApi.Part> parts) {
        return capacities(rules,stack,parts,EquipmentActions.equipmentTraits(rules,stack,parts,false));
    }

    static Points capacities(MaterialTraits rules,ItemStack stack,List<ForgeboundApi.Part> parts,Map<ResourceLocation,Integer> active) {
        var kind = EquipmentContent.gearKind(stack);
        if (kind == null || kind.hasReserve()) return Points.EMPTY;
        var limit = Points.EMPTY;
        for (var binding : active.entrySet()) {
            var action = rules.action(binding.getKey()).orElse(null);
            if (action == null || action.kind() != TraitAction.Kind.COATING_CAPACITY) continue;
            var fitted = EquipmentActions.actionStat(rules,stack,parts,binding.getKey(),action.scope().amountStat());
            limit = limit.add(action.equipped().coating().orElseThrow(),action.coatingCapacity(binding.getValue(),fitted));
        }
        return limit;
    }

    static boolean storeLimits(ItemStack stack,Points cap) {
        var type = EquipmentContent.COATING_LIMITS.get();
        if (cap.equals(Points.EMPTY)) return stack.remove(type) != null;
        if (cap.equals(stack.get(type))) return false;
        stack.set(type,cap);
        return true;
    }

    static int absorb(ServerLevel level,ItemStack stack,int wear) {
        if (wear <= 0 || !stack.has(EquipmentContent.COATING_POINTS.get()) || !EquipmentContent.isWorkingGear(stack)) return wear;
        EquipmentTraitStats.refresh(level,stack);
        var stored = points(stack);
        var cap = limits(stack);
        int shared = Math.min(wear,stored.sharedBarkskin());
        wear -= shared;
        var remaining = stored.withSharedBarkskin(stored.sharedBarkskin() - shared);
        for (var material : Coating.values()) {
            int usable = Math.min(remaining.get(material),cap.get(material));
            int used = Math.min(wear,usable);
            if (used == 0) continue;
            remaining = remaining.with(material,remaining.get(material) - used);
            wear -= used;
        }
        if (!remaining.equals(stored)) write(stack,remaining);
        return wear;
    }

    /** Convert actual donor wear into a temporary coating on another usable item. */
    static int shareWear(ServerLevel level, ItemStack donor, LivingEntity holder, int wear) {
        if (holder == null) return 0;
        var rules = MaterialReload.traitRules(level.getServer().getResourceManager());
        int rate = 0;
        for (var trait : ForgeboundApi.traitLevels(level,donor).entrySet()) {
            var action = rules.action(trait.getKey()).orElse(null);
            if (action != null && action.kind() == TraitAction.Kind.SHARE_DURABILITY) {
                int rank = Math.min(trait.getValue(),action.levelCap());
                rate = Math.max(rate,(int)action.amount() + rank - 1);
            }
        }
        if (rate == 0) return 0;
        var barkskin = rules.action(EquipmentContent.id("barkskin")).orElse(null);
        if (barkskin == null || barkskin.kind() != TraitAction.Kind.COATING_CAPACITY
                || barkskin.equipped().coating().orElse(null) != Coating.BARKSKIN) return 0;
        int cap = barkskin.coatingCapacity(1,OptionalDouble.empty());
        int spareWear = donor.getMaxDamage() - donor.getDamageValue() - wear - 1;
        if (spareWear <= 0) return 0;

        var candidates = new ArrayList<ItemStack>();
        if (EquipmentContent.gearKind(donor).isPlateArmor()) {
            holder.getArmorSlots().forEach(candidates::add);
        } else if (holder instanceof Player player) {
            for (int slot = 0; slot < 9; slot++) candidates.add(player.getInventory().getItem(slot));
            candidates.add(player.getOffhandItem());
        } else {
            holder.getHandSlots().forEach(candidates::add);
        }
        candidates.removeIf(item -> item == donor || !EquipmentContent.isWorkingGear(item) || !item.isDamageableItem()
                || EquipmentContent.gearKind(item).hasReserve() || points(item).sharedBarkskin() >= cap);
        if (candidates.isEmpty()) return 0;

        var target = candidates.get(holder.getRandom().nextInt(candidates.size()));
        var points = points(target);
        int free = cap - points.sharedBarkskin();
        int consumed = Math.min(Math.min(wear,spareWear),Math.ceilDiv(free,rate));
        write(target,points.withSharedBarkskin(points.sharedBarkskin() + Math.min(free,consumed * rate)));
        return consumed;
    }

    static boolean canRefill(ItemStack stack,Points cap,Coating material) {
        return cap.get(material) > points(stack).get(material);
    }

    static boolean canRefill(ItemStack stack) {
        var cap = limits(stack);
        for (var coating : Coating.values()) if (canRefill(stack,cap,coating)) return true;
        return false;
    }

    static int refill(ItemStack stack,Points cap,Coating material,int amount) {
        var stored = points(stack);
        int added = Math.min(amount,cap.get(material)-stored.get(material));
        if (added <= 0) return 0;
        write(stack,stored.add(material,added));
        return added;
    }

    static float absorbDamage(ServerPlayer wearer,DamageSource source,float damage) {
        double remaining = damage;
        for (var gear : wearer.getAllSlots()) {
            if (!EquipmentContent.isWorkingGear(gear)) continue;
            for (var active : TriggeredMaterialTraits.select(wearer,gear,TraitAction.Trigger.EQUIPPED)) {
                var equipped = active.rule().equipped();
                var charge = equipped.coatingCharge().orElse(null);
                if (charge == null || !source.is(TagKey.create(Registries.DAMAGE_TYPE,charge.damageTag()))) continue;
                int requested = (int)Math.min(MAX_POINTS,Math.floor(remaining*charge.pointsPerDamage()));
                if (requested <= 0) continue;
                EquipmentTraitStats.refresh(wearer.serverLevel(),gear);
                var kind = equipped.coating().orElseThrow();
                int gained = refill(gear,limits(gear),kind,requested);
                remaining -= gained/charge.pointsPerDamage();
                if (remaining <= 0) return 0;
            }
        }
        return (float)remaining;
    }

    private static void write(ItemStack stack,Points points) {
        var type = EquipmentContent.COATING_POINTS.get();
        if (points.equals(Points.EMPTY)) stack.remove(type);
        else stack.set(type,points);
    }
}
