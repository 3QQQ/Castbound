package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import dev.forgebound.material.MaterialCatalog;
import dev.forgebound.material.MaterialReload;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.cauldron.CauldronInteraction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemAttributeModifiers;

import java.util.List;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.NeoForgeMod;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;

import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;
import java.util.function.Function;
import java.util.function.BiFunction;

final class DefenseContent {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Forgebound.MOD_ID);
    private static final DeferredRegister<ArmorMaterial> MATERIALS = DeferredRegister.create(Registries.ARMOR_MATERIAL, Forgebound.MOD_ID);
    private static final Map<ToolKind, Supplier<ModularArmorItem>> PLATE_ARMOR = new EnumMap<>(ToolKind.class);

    static final ArmorMaterial.Layer PLATING = new ArmorMaterial.Layer(EquipmentContent.id("plate_plating"));
    static final ArmorMaterial.Layer MAILLE = new ArmorMaterial.Layer(EquipmentContent.id("plate_maille"),"",true);
    private static final Holder<ArmorMaterial> PLATE = MATERIALS.register("plate", () -> new ArmorMaterial(
            Map.of(), 0, SoundEvents.ARMOR_EQUIP_IRON, () -> Ingredient.EMPTY, List.of(MAILLE, PLATING), 0, 0));
    private static final Holder<ArmorMaterial> TRAVEL = MATERIALS.register("travelers", () -> travelMaterial("travel"));
    private static final Holder<ArmorMaterial> TRAVEL_WINGS = MATERIALS.register("travelers_wings",
            () -> travelMaterial("travel_wings"));

    private DefenseContent() {}

    private static ArmorMaterial travelMaterial(String texture) {
        return new ArmorMaterial(Map.of(ArmorItem.Type.HELMET, 0, ArmorItem.Type.CHESTPLATE, 4,
                ArmorItem.Type.LEGGINGS, 2, ArmorItem.Type.BOOTS, 2), 0, SoundEvents.ARMOR_EQUIP_LEATHER,
                () -> Ingredient.of(Items.LEATHER), List.of(new ArmorMaterial.Layer(EquipmentContent.id(texture))), 0, 0);
    }

    static void register(IEventBus bus) {
        for (var kind : ToolKind.values()) {
            if (!kind.isPlateArmor()) continue;
            var type = armorType(kind);
            PLATE_ARMOR.put(kind, ITEMS.register("data_" + kind.name().toLowerCase(Locale.ROOT),
                    () -> new ModularArmorItem(kind, PLATE, type)));
        }
        ITEMS.register("travel_goggles", () -> travelArmor(ToolKind.PLATE_HELMET, TRAVEL, 0));
        ITEMS.register("travel_vest", () -> travelArmor(ToolKind.PLATE_CHESTPLATE, TRAVEL, 4));
        ITEMS.register("travel_wings", () -> travelArmor(ToolKind.PLATE_LEGGINGS, TRAVEL_WINGS, 2));
        ITEMS.register("travel_boots", () -> travelArmor(ToolKind.PLATE_BOOTS, TRAVEL, 2));
        MATERIALS.register(bus);
        ITEMS.register(bus);
        bus.addListener(DefenseContent::dyeCauldrons);
    }

    private static void dyeCauldrons(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            var actions = CauldronInteraction.WATER.map();
            for (var kind : ToolKind.values()) {
                if (kind.isPlateArmor() || kind.isShield()) {
                    var item = EquipmentContent.createTool(kind.typeId(),kind).getItem();
                    actions.putIfAbsent(item,CauldronInteraction.DYED_ITEM);
                }
            }
        });
    }

    private static TravelerArmorItem travelArmor(ToolKind kind, Holder<ArmorMaterial> material, int defense) {
        var type = armorType(kind);
        var modifiers = armorModifiers(type, defense, 0);
        if (type == ArmorItem.Type.CHESTPLATE) {
            modifiers.add(NeoForgeMod.SWIM_SPEED, new AttributeModifier(EquipmentContent.id("travel_vest"),
                    0.2, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL), EquipmentSlotGroup.CHEST);
        } else if (type == ArmorItem.Type.BOOTS) {
            modifiers.add(Attributes.STEP_HEIGHT, new AttributeModifier(EquipmentContent.id("travel_boots"),
                    0.5, AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.FEET);
        }
        return new TravelerArmorItem(kind, material, new Item.Properties().durability(1035).attributes(modifiers.build()));
    }

    static Item plateArmor(ToolKind kind) {
        return PLATE_ARMOR.get(kind).get();
    }

    static ItemStack castShield(Level level, ItemStack mold, ItemStack template) {
        if (!(level instanceof ServerLevel serverLevel)) return ItemStack.EMPTY;
        var resources = serverLevel.getServer().getResourceManager();
        return castShield(mold, template, MaterialReload.get(resources), id -> MaterialReload.part(resources, id),
                id -> MaterialReload.tools(resources).get(id), (core, plate) -> MaterialReload.toolForPair(resources, core, plate),
                level.registryAccess().registryOrThrow(Registries.BLOCK),MaterialReload.traitRules(resources));
    }

    static ItemStack castShield(ItemStack mold, ItemStack template, MaterialCatalog catalog,
                                Function<ResourceLocation, ToolPartDefinition> parts, Function<ResourceLocation, ToolDefinition> tools,
                                BiFunction<ResourceLocation, ResourceLocation, ResourceLocation> pair, Registry<Block> blocks,
                                dev.forgebound.material.MaterialTraits traits) {
        var pattern = EquippedToolParts.get(template);
        if (pattern == null) return ItemStack.EMPTY;
        var installed = InstalledParts.read(mold);
        if (installed != null && (EquipmentContent.gearKind(mold) != ToolKind.PLATE_SHIELD
                || installed.slots().size() != 2
                || installed.slots().get(1).id().equals(pattern.handle()))) return ItemStack.EMPTY;
        var core = installed == null ? ToolPart.fromInput(mold, parts)
                : installed.part(0);
        var plateDefinition = parts.apply(pattern.handle());
        if (core == null || plateDefinition == null) return ItemStack.EMPTY;
        var plate = new ToolPart(pattern.handle(), plateDefinition, true);
        var id = pair.apply(core.id(), plate.id());
        if (id == null) return ItemStack.EMPTY;
        var definition = tools.apply(id);
        if (definition == null || definition.kind() != ToolKind.PLATE_SHIELD) return ItemStack.EMPTY;
        try {
            if (catalog.blocker(core.material(), core.model(), ignored -> false).isPresent()
                    || catalog.blocker(plate.material(), plate.model(), ignored -> false).isPresent()) return ItemStack.EMPTY;
            var stats = ToolAssemblyStats.calculate(ToolKind.PLATE_SHIELD,
                    List.of(catalog.calculate(core.material(), core.model()), catalog.calculate(plate.material(), plate.model())));
            if (stats == null) return ItemStack.EMPTY;
            var output = installed == null ? template.copy() : mold.copyWithCount(1);
            int wear = output.getDamageValue();
            if (!MaterialSlots.update(traits,output,ToolKind.PLATE_SHIELD,List.of(core,plate))) return ItemStack.EMPTY;
            output.set(EquipmentContent.TOOL_DEFINITION.get(), id);
            new EquippedToolParts(core.id(), plate.id(), List.of()).write(output);
            ToolPart.remember(output, core, plate);
            if (traits != null) EquipmentTraitStats.install(traits,output);
            long durability = ClassicExtras.maximumDurability(output, stats.durability());
            if (durability > Integer.MAX_VALUE || wear >= durability) return ItemStack.EMPTY;
            output.set(EquipmentContent.BASE_DURABILITY.get(), stats.durability());
            output.set(DataComponents.MAX_DAMAGE, (int) durability);
            output.setDamageValue(wear);
            definition.applyStats(output, stats, blocks);
            return output;
        } catch (IllegalArgumentException | ArithmeticException exception) {
            return ItemStack.EMPTY;
        }
    }

    static ArmorItem.Type armorType(ToolKind kind) {
        return switch (kind) {
            case PLATE_HELMET -> ArmorItem.Type.HELMET;
            case PLATE_CHESTPLATE -> ArmorItem.Type.CHESTPLATE;
            case PLATE_LEGGINGS -> ArmorItem.Type.LEGGINGS;
            case PLATE_BOOTS -> ArmorItem.Type.BOOTS;
            default -> throw new IllegalArgumentException("Expected plate armor");
        };
    }

    static void applyArmor(ItemStack stack, ToolKind kind, Map<String, MaterialCatalog.Calculation> plate,
                           Map<String, MaterialCatalog.Calculation> maille) {
        stack.set(DataComponents.ATTRIBUTE_MODIFIERS, protection(plate, maille).attributes(armorType(kind)));
    }

    record Protection(double armor, double toughness, double knockback) {
        ItemAttributeModifiers attributes(ArmorItem.Type type) {
            var result = armorModifiers(type, armor, toughness);
            var slot = type.getSlot();
            if (knockback > 0) result.add(Attributes.KNOCKBACK_RESISTANCE,
                    new AttributeModifier(EquipmentContent.id("defense/" + slot.getName()), knockback,
                            AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.bySlot(slot));
            return result.build();
        }
    }

    static Protection protection(Map<String, MaterialCatalog.Calculation> plate, Map<String, MaterialCatalog.Calculation> maille) {
        double armor = Math.max(0, ToolAssemblyStats.value(plate, "armor", 0) + ToolAssemblyStats.value(maille, "armor_add", 0));
        double toughness = Math.max(0, ToolAssemblyStats.value(plate, "armor_toughness", 0)
                + ToolAssemblyStats.value(maille, "armor_toughness_add", 0));
        double knockback = Math.clamp(ToolAssemblyStats.value(plate, "knockback_resistance", 0)
                + ToolAssemblyStats.value(maille, "knockback_resistance", 0), 0, 1);
        return new Protection(armor, toughness, knockback);
    }

    static boolean refreshProtection(ItemStack stack, ToolKind kind, Protection protection) {
        var current = stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        var type = armorType(kind);
        var slot = type.getSlot();
        var id = EquipmentContent.id("defense/" + slot.getName());
        var combined = new java.util.ArrayList<>(current.modifiers());
        combined.removeIf(entry -> entry.slot() == EquipmentSlotGroup.bySlot(slot) && entry.modifier().id().equals(id)
                && (entry.attribute().equals(Attributes.ARMOR) || entry.attribute().equals(Attributes.ARMOR_TOUGHNESS)
                || entry.attribute().equals(Attributes.KNOCKBACK_RESISTANCE)));
        combined.addAll(protection.attributes(type).modifiers());
        if (combined.equals(current.modifiers())) return false;
        stack.set(DataComponents.ATTRIBUTE_MODIFIERS,new ItemAttributeModifiers(combined,current.showInTooltip()));
        return true;
    }

    static void materialAttributes(net.neoforged.neoforge.event.ItemAttributeModifierEvent event, ItemStack stack,
                                   ToolKind kind, dev.forgebound.material.TraitBonuses bonuses) {
        var slot = armorType(kind).getSlot();
        var group = EquipmentSlotGroup.bySlot(slot);
        var id = EquipmentContent.id("material_armor/" + slot.getName());
        int luck = MaterialUtilities.lootLuck(stack);
        if (luck > 0) event.addModifier(Attributes.LUCK, new AttributeModifier(
                EquipmentContent.id("trait_loot_luck/" + slot.getName()), luck, AttributeModifier.Operation.ADD_VALUE), group);
        if (bonuses.wornArmor() != 0) event.addModifier(Attributes.ARMOR, new AttributeModifier(
                EquipmentContent.id("material_armor_points/"+slot.getName()), bonuses.wornArmor(), AttributeModifier.Operation.ADD_VALUE), group);
        var equipment = bonuses.equipment();
        if (equipment.armorToughness() != 0) event.addModifier(Attributes.ARMOR_TOUGHNESS, new AttributeModifier(
                EquipmentContent.id("material_toughness/" + slot.getName()), equipment.armorToughness(), AttributeModifier.Operation.ADD_VALUE), group);
        if (equipment.knockbackResistance() != 0) event.addModifier(Attributes.KNOCKBACK_RESISTANCE, new AttributeModifier(
                EquipmentContent.id("material_knockback/" + slot.getName()), equipment.knockbackResistance(), AttributeModifier.Operation.ADD_VALUE), group);
        if (bonuses.wornHealth() != 0) event.addModifier(Attributes.MAX_HEALTH, new AttributeModifier(id, bonuses.wornHealth(), AttributeModifier.Operation.ADD_VALUE), group);
        if (bonuses.wornOxygen() != 0) event.addModifier(Attributes.OXYGEN_BONUS, new AttributeModifier(id, bonuses.wornOxygen(), AttributeModifier.Operation.ADD_VALUE), group);
        if (equipment.stepHeight() != 0) event.addModifier(Attributes.STEP_HEIGHT,
                new AttributeModifier(id,equipment.stepHeight(),AttributeModifier.Operation.ADD_VALUE),group);
        if (equipment.safeFallDistance() != 0) event.addModifier(Attributes.SAFE_FALL_DISTANCE,
                new AttributeModifier(id,equipment.safeFallDistance(),AttributeModifier.Operation.ADD_VALUE),group);
        if (bonuses.wornJump() != 0) event.addModifier(Attributes.JUMP_STRENGTH,
                new AttributeModifier(id, bonuses.wornJump(), AttributeModifier.Operation.ADD_MULTIPLIED_BASE), group);
        if (bonuses.performance() == 0) return;
        var owned = EquipmentContent.id("defense/" + slot.getName());
        for (var entry : stack.getOrDefault(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY).modifiers()) {
            if (entry.slot() == group && entry.modifier().id().equals(owned) && entry.modifier().amount() != 0) {
                event.addModifier(entry.attribute(),
                        new AttributeModifier(id, entry.modifier().amount() * bonuses.performance(), AttributeModifier.Operation.ADD_VALUE), group);
            }
        }
    }

    private static ItemAttributeModifiers.Builder armorModifiers(ArmorItem.Type type, double armor, double toughness) {
        var slot = type.getSlot();
        var group = EquipmentSlotGroup.bySlot(slot);
        var id = EquipmentContent.id("defense/" + slot.getName());
        return ItemAttributeModifiers.builder()
                .add(Attributes.ARMOR, new AttributeModifier(id, armor, AttributeModifier.Operation.ADD_VALUE), group)
                .add(Attributes.ARMOR_TOUGHNESS, new AttributeModifier(id, toughness, AttributeModifier.Operation.ADD_VALUE), group);
    }

}
