package dev.forgebound.equipment;

import dev.forgebound.material.MaterialReload;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.ItemAttributeModifiers;

import java.util.ArrayList;
import java.util.OptionalLong;

final class EquipmentStatMigration {
    private static final int REVISION = 3;

    private record Checked(java.util.UUID revision, net.minecraft.resources.ResourceLocation definition,
                           EquippedToolParts parts, int retryAtAmount,
                           java.util.Map<net.minecraft.resources.ResourceLocation, ToolPartDefinition> recorded) {
        Checked retryAt(int amount) { return new Checked(revision,definition,parts,amount,recorded); }
    }

    private static final com.google.common.cache.Cache<ItemStack, Checked> CHECKED =
            com.google.common.cache.CacheBuilder.newBuilder().weakKeys().maximumSize(8192).build();

    private EquipmentStatMigration() {
    }

    static void markCurrent(ItemStack stack) {
        stack.set(EquipmentContent.ATTACK_SPEED_REVISION.get(), REVISION);
    }

    /**
     * Updates the calculated equipment stats on the saved stack.
     */
    static boolean update(ServerLevel level, ItemStack stack) {
        if (!(stack.getItem() instanceof ModularEquipment tool) || !stack.has(DataComponents.TOOL)) return false;
        int savedRevision = stack.getOrDefault(EquipmentContent.ATTACK_SPEED_REVISION.get(), 0);
        if (savedRevision > REVISION) return false;
        var resources = level.getServer().getResourceManager();
        var revision = MaterialReload.revision(resources);
        var id = EquipmentContent.definitionOf(stack);
        var last = CHECKED.getIfPresent(stack);
        int retryAtAmount = last != null && last.retryAtAmount() >= 0 ? retainedAmount(stack,tool.kind().hasReserve()) : -1;
        var stamp = new Checked(revision,id,EquippedToolParts.get(stack),retryAtAmount,ToolPart.savedParts(stack));
        if (stamp.equals(last)) return false;
        // Removed or incomplete pack definitions can only resolve after a reload or a change of fitted parts.
        CHECKED.put(stack, stamp);
        var parts = InstalledParts.read(stack);
        if (id == null || parts == null) return false;
        var definition = MaterialReload.tools(resources).get(id);
        var kind = tool.kind();
        if (definition == null || definition.kind() != kind) return false;
        var catalog = MaterialReload.get(resources);
        if (kind.isPlateArmor() || kind.isShield()) {
            var first = parts.part(0);
            var second = parts.part(1);
            if (first == null || second == null) return false;
            try {
                var firstStats = catalog.calculate(first.material(),first.model());
                var secondStats = catalog.calculate(second.material(),second.model());
                var stats = ToolAssemblyStats.calculate(kind,java.util.List.of(firstStats,secondStats));
                if (stats == null) return false;
                boolean changed = updateDurability(stack, stats.durability(), stamp);
                if (kind.isPlateArmor()) {
                    changed |= DefenseContent.refreshProtection(stack,kind,DefenseContent.protection(firstStats,secondStats));
                }
                return changed;
            } catch (IllegalArgumentException unavailable) {
                return false;
            }
        }
        if (kind.isRanged()) {
            if (parts.slots().size() != kind.roles().size() || parts.slots().stream().anyMatch(slot -> slot.part() == null)) return false;
            boolean changed = false;
            try {
                var fitted = parts.slots().stream().map(InstalledParts.Slot::part).toList();
                var ballisticParts = EquipmentContent.traitParts(stack);
                var values = ballisticParts.stream().map(part -> catalog.calculate(part.material(),part.model())).toList();
                changed = RangedStats.apply(stack,kind,fitted,values,catalog);
                var assembled = ToolAssemblyStats.calculate(kind,values,slot -> {
                    var part = ballisticParts.get(slot);
                    return ToolAssemblyStats.materialGrip(catalog,part.material(),part.model());
                });
                if (assembled == null) return changed;
                var ammunition = kind.hasReserve() ? OptionalLong.of(ToolAssemblyStats.ammunitionPoints(kind,values)) : OptionalLong.empty();
                changed |= updateDurability(stack,assembled.durability(),ammunition,stamp);
                if (kind.isLauncher() && savedRevision < REVISION) {
                    markCurrent(stack);
                    return true;
                }
                return changed;
            } catch (IllegalArgumentException missingPartModel) {
                return changed;
            }
        }
        boolean migrateDamage = definition.attack().classic().isPresent() || stack.has(EquipmentContent.CLASSIC_ATTACK.get())
                || savedRevision != 0 || definition.attack().materialBase().isPresent();
        boolean migrateMining = definition.harvest().bladeMining() != ToolDefinition.hasBladeMining(stack.get(DataComponents.TOOL));
        boolean reviseHarvestTier = definition.harvest().materialBased().orElse(false)
                || kind == ToolKind.MATTOCK || stack.has(EquipmentContent.DIAMOND_UPGRADE.get()) || ClassicExtras.get(stack).emerald();
        boolean oldSecondHead = savedRevision < REVISION && (kind == ToolKind.MATTOCK || kind == ToolKind.BATTLEAXE)
                && ClassicModifiers.get(stack).redstone() > 0;
        var head = parts.part(0);
        boolean refreshMaterial = head != null && WorkshopDefaults.generated(head.id())
                || parts.slots().stream().anyMatch(slot -> slot.part() != null && catalog.hasIngredientAnchor(slot.part().material()));
        if (!refreshMaterial && !migrateDamage && !migrateMining && !reviseHarvestTier && !oldSecondHead
                && !definition.attackSpeed().materialBased() && definition.attackSpeed().hitInterval().isEmpty()
                && savedRevision == 0) return false;

        boolean balanceChanged = false;
        double multiplier;
        ToolAssemblyStats damageStats = null;
        try {
            if (migrateDamage || migrateMining || reviseHarvestTier || refreshMaterial) {
                if (parts.slots().size() != kind.roles().size() || parts.slots().stream().anyMatch(slot -> slot.part() == null)) return false;
                var values = parts.slots().stream().map(slot -> catalog.calculate(slot.part().material(), slot.part().model())).toList();
                damageStats = ToolAssemblyStats.calculate(kind, values);
                if (damageStats == null) return false;
            }
            multiplier = !definition.attackSpeed().usesHandles() ? 1 : ToolAssemblyStats.attackSpeedMultiplier(kind, slot -> {
                var installed = parts.part(slot);
                if (installed == null) throw new IllegalArgumentException("Unknown installed handle slot " + slot);
                return ToolAssemblyStats.value(catalog.calculate(installed.material(), installed.model()), "attack_speed_multiplier", 1);
            });
        } catch (IllegalArgumentException unresolvedHandle) {
            // Old worlds may be opened without a pack that supplies the installed handle.
            // Leave the old value available and retry when its material data is present.
            return false;
        }

        var attributes = stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        var entries = new ArrayList<>(attributes.modifiers());
        replaceAttribute(entries, Attributes.ATTACK_SPEED, Item.BASE_ATTACK_SPEED_ID, definition.attackSpeed().modifier(multiplier));
        var previousAttack = stack.get(EquipmentContent.CLASSIC_ATTACK.get());
        var resolvedAttack = damageStats == null || definition.attack().classic().isEmpty() ? null
                : definition.attack().classic().get().fitted(damageStats);
        if (refreshMaterial) balanceChanged = updateDurability(stack, damageStats.durability(), stamp);
        if (refreshMaterial || migrateMining || reviseHarvestTier) {
            balanceChanged |= definition.refreshMining(stack, damageStats, level.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.BLOCK));
        } else if (oldSecondHead) ClassicModifiers.addMiningSpeed(stack, ClassicModifiers.get(stack).redstone() * 0.02F * kind.miningSpeedFactor());
        if (migrateDamage) {
            replaceAttribute(entries, Attributes.ATTACK_DAMAGE, Item.BASE_ATTACK_DAMAGE_ID, definition.attack().modifier(damageStats));
            if (resolvedAttack == null) stack.remove(EquipmentContent.CLASSIC_ATTACK.get());
            else if (!resolvedAttack.equals(previousAttack)) stack.set(EquipmentContent.CLASSIC_ATTACK.get(), resolvedAttack);
            var modifiers = ClassicModifiers.get(stack);
            if (modifiers.quartz() > 0) replaceAttribute(entries, Attributes.ATTACK_DAMAGE, EquipmentContent.id("quartz_attack"), modifiers.meleeBonus(stack));
        }
        boolean changed = !entries.equals(attributes.modifiers());
        if (changed) {
            stack.set(DataComponents.ATTRIBUTE_MODIFIERS, new ItemAttributeModifiers(entries, attributes.showInTooltip()));
        }
        if (damageStats != null && ClassicExtras.get(stack).silky()) ClassicExtras.applySilkyAttack(stack, ClassicModifiers.get(stack).meleeBonus(stack));
        if (savedRevision < REVISION && kind == ToolKind.BATTLESIGN && definition.initialModifierSlots() == 4
                && EquipmentStats.hasSavedSlots(stack)) {
            var template = EquipmentContent.id("battlesign");
            var file = net.minecraft.resources.FileToIdConverter.json("forgebound/tool_definitions").idToFile(template);
            if ((template.equals(id) || WorkshopDefaults.shapeId(template).equals(id))
                    && resources.getResource(file).filter(source -> source.sourcePackId().equals("mod/forgebound")).isPresent()) {
                int slots = ClassicModifiers.remainingSlots(stack, 3);
                ClassicModifiers.get(stack).withRemainingSlots(ClassicModifiers.addSlots(slots,1)).write(stack);
            }
        }
        if (savedRevision != REVISION) markCurrent(stack);
        return balanceChanged || migrateMining || oldSecondHead || !java.util.Objects.equals(previousAttack, resolvedAttack) || savedRevision != REVISION
                || !attributes.equals(stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY));
    }

    private static boolean updateDurability(ItemStack stack, int base, Checked stamp) {
        return updateDurability(stack,base,OptionalLong.empty(),stamp);
    }

    private static boolean updateDurability(ItemStack stack,int base,OptionalLong ammunition,Checked stamp) {
        int previous = ClassicExtras.baseDurability(stack);
        long external = stack.getMaxDamage() - ClassicExtras.maximumDurability(stack, previous);
        long maximum = (ammunition.isPresent() ? ClassicExtras.maximumAmmunition(stack,EquipmentContent.gearKind(stack),
                ammunition.getAsLong(),EquipmentTraitStats.get(stack))
                : ClassicExtras.maximumDurability(stack,base)) + external;
        if (maximum < 1 || maximum > Integer.MAX_VALUE) return false;
        int retained = retainedAmount(stack,ammunition.isPresent());
        if (maximum < retained) {
            CHECKED.put(stack,stamp.retryAt(retained));
            return false;
        }
        if (stamp.retryAtAmount() >= 0) CHECKED.put(stack,stamp.retryAt(-1));
        var ammunitionComponent = EquipmentContent.AMMO_BASE_DURABILITY.get();
        if (base == previous && maximum == stack.getMaxDamage() && (ammunition.isEmpty()
                || stack.getOrDefault(ammunitionComponent,-1L) == ammunition.getAsLong())) return false;
        int wear = stack.getDamageValue();
        stack.set(EquipmentContent.BASE_DURABILITY.get(), base);
        ammunition.ifPresent(points -> stack.set(ammunitionComponent,points));
        ClassicExtras.setMaximum(stack,(int)maximum,wear);
        return true;
    }

    private static int retainedAmount(ItemStack stack,boolean reserve) {
        return reserve ? Math.max(0,stack.getMaxDamage()-stack.getDamageValue()) : stack.getDamageValue();
    }

    static int ammunitionRestockLimit(ServerLevel level,ItemStack stack,ToolKind kind) {
        var parts = EquipmentContent.traitParts(stack);
        int savedLimit = stack.getMaxDamage();
        if (parts.size() < kind.roles().size()) return savedLimit;
        var resources = level.getServer().getResourceManager();
        var catalog = MaterialReload.get(resources);
        try {
            var values = parts.stream().map(part -> catalog.calculate(part.material(),part.model())).toList();
            if (ToolAssemblyStats.calculate(kind,values) == null) return savedLimit;
            var rules = MaterialReload.traitRules(resources);
            var active = TraitUpgrades.combine(rules,stack,rules.resolve(parts),false);
            long external = savedLimit - ClassicExtras.maximumDurability(stack,ClassicExtras.baseDurability(stack));
            long currentLimit = ClassicExtras.maximumAmmunition(stack,kind,ToolAssemblyStats.ammunitionPoints(kind,values),
                    rules.bonuses(active)) + external;
            return currentLimit > 0 && currentLimit < savedLimit ? (int)currentLimit : savedLimit;
        } catch (IllegalArgumentException unavailable) {
            return savedLimit;
        }
    }

    private static void replaceAttribute(ArrayList<ItemAttributeModifiers.Entry> entries, Holder<Attribute> attribute, ResourceLocation id, double amount) {
        var next = new ItemAttributeModifiers.Entry(attribute,
                new AttributeModifier(id, amount, AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND);
        for (int slot = 0; slot < entries.size(); slot++) {
            var entry = entries.get(slot);
            if (entry.attribute().equals(next.attribute()) && entry.slot() == next.slot() && entry.modifier().id().equals(id)) {
                entries.set(slot, next);
                return;
            }
        }
        entries.add(next);
    }
}
