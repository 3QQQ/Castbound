package dev.forgebound.equipment;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.MaterialTraits;
import dev.forgebound.material.TraitBonuses;
import dev.forgebound.material.TraitAction;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.Unit;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.Unbreakable;

import java.util.Map;
import java.util.UUID;

/** A server-derived component keeps client attributes and the stored durability cap in agreement. */
final class EquipmentTraitStats {
    private record Checked(UUID revision, EquippedToolParts parts, Map<ResourceLocation,ToolPartDefinition> definitions,
                           Map<ResourceLocation,Integer> upgrades, ResourceLocation tool, MaterialEmbossing.Stamp embossing,
                           boolean trimmed, int ammoReinforcement, boolean protectsWear, int deferredWear) {
        Checked applied(boolean protects,int deferred) {
            return new Checked(revision,parts,definitions,upgrades,tool,embossing,trimmed,ammoReinforcement,protects,deferred);
        }
    }
    private static final Cache<ItemStack,Checked> CHECKED = CacheBuilder.newBuilder().weakKeys().maximumSize(8192).build();
    private EquipmentTraitStats() {}

    static TraitBonuses get(ItemStack stack) {
        return stack.getOrDefault(EquipmentContent.TRAIT_BONUSES.get(),TraitBonuses.NONE);
    }

    static void install(MaterialTraits rules, ItemStack stack) {
        var parts = EquipmentContent.traitParts(stack);
        var active = TraitUpgrades.combine(rules, stack, rules.resolve(parts), false);
        var bonuses = rules.bonuses(active);
        write(stack, bonuses);
        updateProtection(stack, bonuses, protectsWear(rules,EquipmentContent.gearKind(stack),active,bonuses));
        FluxUpgrade.refresh(stack,rules,parts);
        MaterialUtilities.refresh(stack,rules,parts);
        RangedTraitEffects.refresh(stack,rules,parts);
        EquipmentTraitSummary.refresh(stack,rules,parts);
    }

    private static final Unbreakable HIDDEN_UNBREAKABLE = new Unbreakable(false);

    private static boolean protectsWear(MaterialTraits rules, ToolKind kind, Map<ResourceLocation,Integer> active, TraitBonuses bonuses) {
        if (kind.hasReserve()) return false;
        return bonuses.equipment().unbreakable() || active.keySet().stream().anyMatch(id -> rules.action(id)
                .map(action -> action.kind() == TraitAction.Kind.DURABILITY_PROTECTION && EquipmentActions.supportsAction(kind,action))
                .orElseGet(() -> id.equals(StockTraits.TRANSCENDENT)));
    }

    private static boolean updateDurabilityFlag(ItemStack stack,boolean enabled) {
        var marker = EquipmentContent.MATERIAL_UNBREAKABLE.get();
        if (!enabled && !stack.has(marker)) return false;
        return applyFlag(stack,DataComponents.UNBREAKABLE,HIDDEN_UNBREAKABLE,marker,enabled);
    }

    private static boolean updateProtection(ItemStack stack, TraitBonuses bonuses, boolean protectsWear) {
        var properties = bonuses.equipment();
        boolean changed = updateDurabilityFlag(stack,protectsWear);
        changed |= applyFlag(stack, DataComponents.FIRE_RESISTANT, Unit.INSTANCE, EquipmentContent.MATERIAL_FIRE_RESISTANCE.get(),
                properties.protectedDrop());
        changed |= applyFlag(stack, DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true, EquipmentContent.MATERIAL_GLINT.get(),
                properties.glint());
        return changed;
    }

    static void clearMaterialProtection(ItemStack stack) {
        updateProtection(stack,TraitBonuses.NONE,false);
    }

    /** Only withdraw state owned by the trait engine when data is reloaded. */
    private static <T> boolean applyFlag(ItemStack stack, DataComponentType<T> type, T value,
                                         DataComponentType<Boolean> marker, boolean enabled) {
        var current = stack.get(type);
        if (enabled) {
            if (current == null) {
                stack.set(type, value);
                stack.set(marker, true);
                return true;
            }
            if (current.equals(value)) return false;
        }
        if (stack.remove(marker) == null) return false;
        if (value.equals(current)) stack.remove(type);
        return true;
    }

    static boolean allowsDropDamage(ItemStack stack, DamageSource source) {
        return !get(stack).equipment().protectedDrop() || source.is(DamageTypeTags.BYPASSES_INVULNERABILITY);
    }

    private static void write(ItemStack stack,TraitBonuses value) {
        if (value.equals(TraitBonuses.NONE)) stack.remove(EquipmentContent.TRAIT_BONUSES.get());
        else stack.set(EquipmentContent.TRAIT_BONUSES.get(),value);
    }

    static boolean refresh(ServerLevel level, ItemStack stack) {
        var fitted = EquippedToolParts.get(stack);
        var kind = EquipmentContent.gearKind(stack);
        boolean traveler = stack.getItem() instanceof TravelerArmorItem;
        if (fitted == null && !traveler || kind == null || stack.getMaxDamage() <= 0) return false;
        var resources = level.getServer().getResourceManager();
        var previous = CHECKED.getIfPresent(stack);
        int wear = stack.getDamageValue();
        int reinforcement = kind.hasReserve() ? EquipmentContent.classicReinforcement(stack) : 0;
        var stamp = new Checked(MaterialReload.revision(resources), fitted, ToolPart.savedParts(stack),
                TraitUpgrades.installed(stack), EquipmentContent.definitionOf(stack), stack.get(EquipmentContent.EMBOSSING.get()),
                stack.has(DataComponents.TRIM), reinforcement, previous != null && previous.protectsWear(),
                previous != null && previous.deferredWear() >= 0 ? wear : -1);
        if (stamp.equals(previous)) return updateDurabilityFlag(stack,stamp.protectsWear());
        var parts = EquipmentContent.traitParts(stack);
        if (parts.isEmpty() && !traveler) return false;
        var old = get(stack);
        var rules = MaterialReload.traitRules(resources);
        var active = TraitUpgrades.combine(rules,stack,rules.resolve(parts),false);
        var next = rules.bonuses(active);
        boolean protects = protectsWear(rules,kind,active,next);
        boolean protectionChanged = updateProtection(stack,next,protects);
        protectionChanged |= HarvestFortification.refresh(level, stack, rules, next.equipment().minimumHarvestLevel());
        protectionChanged |= FluxUpgrade.refresh(stack,rules,parts);
        protectionChanged |= MaterialUtilities.refresh(stack,rules,parts);
        protectionChanged |= RangedTraitEffects.refresh(stack,rules,parts);
        protectionChanged |= EquipmentTraitSummary.refresh(stack,rules,parts);
        protectionChanged |= MaterialSlots.refresh(rules,stack);
        var checked = stamp.applied(protects,-1);
        if (old.equals(next)) {
            CHECKED.put(stack, checked);
            return protectionChanged;
        }
        int base = ClassicExtras.baseDurability(stack);
        long external = stack.getMaxDamage() - ClassicExtras.maximumDurability(stack, base, old);
        long limit = ClassicExtras.maximumDurability(stack, base, next) + external;
        int minimum = EquipmentContent.gearKind(stack).hasReserve() ? stack.getMaxDamage() - wear : wear;
        if (limit < Math.max(1, minimum) || limit > Integer.MAX_VALUE) {
            // Apply the other live traits now. Revisit a smaller cap when repair or ammo use permits it.
            CHECKED.put(stack,checked.applied(protects,wear));
            var partial = next.withDurability(old.durability());
            if (old.equals(partial)) return protectionChanged;
            write(stack, partial);
            return true;
        }
        CHECKED.put(stack, checked);
        write(stack, next);
        if (!stack.has(EquipmentContent.BASE_DURABILITY.get())) stack.set(EquipmentContent.BASE_DURABILITY.get(), base);
        if (limit != stack.getMaxDamage()) ClassicExtras.setMaximum(stack, (int) limit, wear);
        return true;
    }
}
