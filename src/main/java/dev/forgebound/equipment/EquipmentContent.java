package dev.forgebound.equipment;

import dev.forgebound.material.MaterialReload;

import dev.forgebound.Forgebound;
import net.minecraft.core.Holder;
import com.mojang.serialization.Codec;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.common.ItemAbility;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.HashMap;
import java.util.List;
import java.util.EnumMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

public final class EquipmentContent {
    static final java.util.List<Supplier<? extends DataComponentType<?>>> AMMO_USAGE_COMPONENTS =
            new java.util.concurrent.CopyOnWriteArrayList<>();
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Forgebound.MOD_ID);
    static final Supplier<CreativeSlotItem> CREATIVE_SLOT = ITEMS.register("creative_slot",CreativeSlotItem::new);
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Forgebound.MOD_ID);
    private static final DeferredRegister.DataComponents COMPONENTS =
            DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, Forgebound.MOD_ID);
    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, Forgebound.MOD_ID);
    private static final DeferredRegister<MobEffect> EFFECTS = DeferredRegister.create(Registries.MOB_EFFECT, Forgebound.MOD_ID);
    private static final DeferredRegister<EntityType<?>> ENTITIES = DeferredRegister.create(Registries.ENTITY_TYPE, Forgebound.MOD_ID);
    static final Supplier<EntityType<ModularProjectile>> PROJECTILE = registerProjectile("modular_projectile");
    static final Supplier<EntityType<ModularProjectile>> ARROW_PROJECTILE = registerProjectile("modular_arrow_projectile");

    private static Supplier<EntityType<ModularProjectile>> registerProjectile(String name) {
        return ENTITIES.register(name, () -> EntityType.Builder.<ModularProjectile>of(ModularProjectile::new, MobCategory.MISC)
                .sized(0.45F, 0.45F).clientTrackingRange(6).updateInterval(2).build(id(name).toString()));
    }

    static final Supplier<EntityType<SlimeProjectile>> SLIME_PROJECTILE = ENTITIES.register("slime_projectile",
            () -> EntityType.Builder.<SlimeProjectile>of(SlimeProjectile::new,MobCategory.MISC)
                    .sized(.25f,.25f).clientTrackingRange(6).updateInterval(2).build("forgebound:slime_projectile"));
    static final Holder<MobEffect> MAGNETIC = EFFECTS.register("magnetic", MagneticEffect::new);
    static {
        EFFECTS.register("hardened", () -> new MaterialAttributeEffect("hardened",net.minecraft.world.effect.MobEffectCategory.BENEFICIAL,0x948975,
                net.minecraft.world.entity.ai.attributes.Attributes.ARMOR,2,net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE));
        EFFECTS.register("corroded", () -> new MaterialAttributeEffect("corroded",net.minecraft.world.effect.MobEffectCategory.HARMFUL,0xA56B3C,
                net.minecraft.world.entity.ai.attributes.Attributes.ARMOR,-2,net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_VALUE));
        EFFECTS.register("rooted", () -> new MaterialAttributeEffect("rooted",net.minecraft.world.effect.MobEffectCategory.HARMFUL,0xE3A542,
                net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED,-1,net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
    }
    static final Holder<MobEffect> RADIATION = EFFECTS.register("radiation",
            () -> new LingeringMaterialEffect(0x85963C, LingeringMaterialEffect.RADIATION_DAMAGE, true));
    static final Holder<MobEffect> DRAGON_BURN = EFFECTS.register("dragon_burn",
            () -> new LingeringMaterialEffect(0xB555D5, net.minecraft.world.damagesource.DamageTypes.DRAGON_BREATH, false));
    static final Supplier<HeldMaterialLight> HELD_LIGHT = BLOCKS.register("held_material_light", HeldMaterialLight::new);

    public static final Supplier<DataComponentType<PickaxeParts>> PICKAXE_PARTS =
            COMPONENTS.registerComponentType("pickaxe_parts",
                    builder -> builder.persistent(PickaxeParts.CODEC).networkSynchronized(PickaxeParts.STREAM_CODEC));
    static final Supplier<DataComponentType<TwoPartToolParts>> TWO_PART_TOOL_PARTS =
            COMPONENTS.registerComponentType("two_part_tool_parts",
                    builder -> builder.persistent(TwoPartToolParts.CODEC).networkSynchronized(TwoPartToolParts.STREAM_CODEC));
    static final Supplier<DataComponentType<DoubleHeadParts>> DOUBLE_HEAD_PARTS =
            COMPONENTS.registerComponentType("double_head_parts",
                    builder -> builder.persistent(DoubleHeadParts.CODEC).networkSynchronized(DoubleHeadParts.STREAM_CODEC));
    static final Supplier<DataComponentType<GuardedToolParts>> GUARDED_TOOL_PARTS =
            COMPONENTS.registerComponentType("guarded_tool_parts",
                    builder -> builder.persistent(GuardedToolParts.CODEC).networkSynchronized(GuardedToolParts.STREAM_CODEC));
    static final Supplier<DataComponentType<FourPartToolParts>> FOUR_PART_TOOL_PARTS =
            COMPONENTS.registerComponentType("four_part_tool_parts",
                    builder -> builder.persistent(FourPartToolParts.CODEC).networkSynchronized(FourPartToolParts.STREAM_CODEC));
    static final Supplier<DataComponentType<RangedStats>> RANGED_STATS =
            COMPONENTS.registerComponentType("ranged_stats",
                    builder -> builder.persistent(RangedStats.CODEC).networkSynchronized(RangedStats.STREAM_CODEC));
    static final Supplier<DataComponentType<Integer>> RANGED_WINDUP =
            COMPONENTS.registerComponentType("ranged_windup",
                    builder -> builder.persistent(Codec.intRange(1, 72000)).networkSynchronized(ByteBufCodecs.VAR_INT));
    static final Supplier<DataComponentType<Integer>> RANGED_WINDUP_TOTAL =
            COMPONENTS.registerComponentType("ranged_windup_total", builder -> builder.networkSynchronized(ByteBufCodecs.VAR_INT));
    static final Supplier<DataComponentType<Integer>> WAR_CHARGE_POINTS = COMPONENTS.registerComponentType("war_charge_points",
            builder -> builder.persistent(Codec.intRange(1,100)).networkSynchronized(ByteBufCodecs.VAR_INT));
    static final Supplier<DataComponentType<Integer>> CAUGHT_ARROWS = COMPONENTS.registerComponentType("caught_arrows",
            builder -> builder.persistent(Codec.intRange(1, GuardMaterialTraits.ARROW_CAPACITY)).networkSynchronized(ByteBufCodecs.VAR_INT));
    static final Supplier<DataComponentType<PickaxeCondition>> PICKAXE_CONDITION =
            COMPONENTS.registerComponentType("pickaxe_condition",
                    builder -> builder.persistent(PickaxeCondition.CODEC).networkSynchronized(PickaxeCondition.STREAM_CODEC));
    static final Supplier<DataComponentType<Integer>> BASE_DURABILITY =
            COMPONENTS.registerComponentType("base_durability",
                    builder -> builder.persistent(Codec.intRange(1, Integer.MAX_VALUE)).networkSynchronized(ByteBufCodecs.VAR_INT));
    static final Supplier<DataComponentType<Integer>> ATTACK_SPEED_REVISION =
            COMPONENTS.registerComponentType("attack_speed_revision",
                    builder -> builder.persistent(Codec.intRange(1, Integer.MAX_VALUE)).networkSynchronized(ByteBufCodecs.VAR_INT));
    static final Supplier<DataComponentType<Long>> AMMO_BASE_DURABILITY = COMPONENTS.registerComponentType("ammo_base_durability",
            builder -> builder.persistent(Codec.LONG.validate(points -> points >= 0 && points <= 10L * Integer.MAX_VALUE
                    ? com.mojang.serialization.DataResult.success(points) : com.mojang.serialization.DataResult.error(() -> "Invalid ammunition base durability")))
                    .networkSynchronized(ByteBufCodecs.VAR_LONG));
    static final Supplier<DataComponentType<dev.forgebound.material.TraitBonuses>> TRAIT_BONUSES = COMPONENTS.registerComponentType(
            "trait_bonuses",builder -> builder.persistent(dev.forgebound.material.TraitBonuses.CODEC)
                    .networkSynchronized(ByteBufCodecs.fromCodec(dev.forgebound.material.TraitBonuses.CODEC)));
    static final Supplier<DataComponentType<MaterialUtilities.State>> MATERIAL_UTILITIES = COMPONENTS.registerComponentType("material_utilities",
            builder -> builder.persistent(MaterialUtilities.State.CODEC).networkSynchronized(ByteBufCodecs.fromCodec(MaterialUtilities.State.CODEC)));
    static final Supplier<DataComponentType<EquipmentTraitSummary>> EQUIPMENT_TRAITS = COMPONENTS.registerComponentType("equipment_traits",
            builder -> builder.networkSynchronized(ByteBufCodecs.fromCodec(EquipmentTraitSummary.CODEC)));
    static final Supplier<DataComponentType<Boolean>> BRUSHING = COMPONENTS.registerComponentType("brushing",
            builder -> builder.networkSynchronized(ByteBufCodecs.BOOL));
    static final Supplier<DataComponentType<Boolean>> EATING_STOCK = COMPONENTS.registerComponentType("eating_stock",
            builder -> builder.networkSynchronized(ByteBufCodecs.BOOL));
    static final Supplier<DataComponentType<Boolean>> ACTIVE_CHARGE = COMPONENTS.registerComponentType("active_charge",
            builder -> builder.networkSynchronized(ByteBufCodecs.BOOL));
    static final Supplier<DataComponentType<Boolean>> PRECISION_MINING = COMPONENTS.registerComponentType("precision_mining",
            builder -> builder.persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL));
    static final Supplier<DataComponentType<RangedTraitEffects>> RANGED_TRAIT_EFFECTS = COMPONENTS.registerComponentType(
            "ranged_trait_effects", builder -> builder.networkSynchronized(ByteBufCodecs.fromCodec(RangedTraitEffects.CODEC)));
    static final Supplier<DataComponentType<java.util.Map<ResourceLocation,java.util.List<Integer>>>> UPGRADE_PAYMENTS =
            COMPONENTS.registerComponentType("upgrade_payments",
                    builder -> builder.persistent(UpgradePayments.CODEC).networkSynchronized(ByteBufCodecs.fromCodec(UpgradePayments.CODEC)));
    private static final Codec<java.util.Map<ResourceLocation,ExternalUpgradeState>> EXTERNAL_UPGRADE_CODEC =
            Codec.unboundedMap(ResourceLocation.CODEC,ExternalUpgradeState.CODEC);
    private static final Supplier<DataComponentType<java.util.Map<ResourceLocation,ExternalUpgradeState>>> EXTERNAL_UPGRADES =
            COMPONENTS.registerComponentType("external_upgrades", builder -> builder.persistent(EXTERNAL_UPGRADE_CODEC)
                    .networkSynchronized(ByteBufCodecs.fromCodec(EXTERNAL_UPGRADE_CODEC)));
    static final Supplier<DataComponentType<java.util.Map<String,Integer>>> CLASSIC_UPGRADE_PAYMENTS =
            COMPONENTS.registerComponentType("classic_upgrade_payments",
                    builder -> builder.persistent(UpgradePayments.CLASSIC_CODEC).networkSynchronized(ByteBufCodecs.fromCodec(UpgradePayments.CLASSIC_CODEC)));
    static final Supplier<DataComponentType<java.util.Map<ResourceLocation,java.util.List<FocusedUpgradeSlots.Grant>>>> FOCUSED_UPGRADE_SLOTS =
            COMPONENTS.registerComponentType("focused_upgrade_slots",
                    builder -> builder.persistent(FocusedUpgradeSlots.CODEC).networkSynchronized(ByteBufCodecs.fromCodec(FocusedUpgradeSlots.CODEC)));
    static final Supplier<DataComponentType<CreativeSlotItem.Kind>> CREATIVE_SLOT_KIND = COMPONENTS.registerComponentType(
            "creative_slot_kind",builder -> builder.persistent(CreativeSlotItem.Kind.CODEC)
                    .networkSynchronized(ByteBufCodecs.fromCodec(CreativeSlotItem.Kind.CODEC)));
    static final Supplier<DataComponentType<java.util.Map<ResourceLocation,Integer>>> TRAIT_UPGRADES = COMPONENTS.registerComponentType(
            "trait_upgrades", builder -> builder.persistent(TraitUpgrades.INSTALLED)
                    .networkSynchronized(ByteBufCodecs.fromCodec(TraitUpgrades.INSTALLED)));
    static final Supplier<DataComponentType<ResourceLocation>> SHIELD_FINISH = COMPONENTS.registerComponentType(
            "shield_finish",builder -> builder.persistent(ResourceLocation.CODEC).networkSynchronized(ResourceLocation.STREAM_CODEC));
    static final Supplier<DataComponentType<ResourceLocation>> ARMOR_FINISH = COMPONENTS.registerComponentType(
            "armor_finish",builder -> builder.persistent(ResourceLocation.CODEC).networkSynchronized(ResourceLocation.STREAM_CODEC));
    static final Supplier<DataComponentType<Map<EquipmentOverrides.Stat,EquipmentOverrides.Adjustment>>> STAT_OVERRIDES =
            COMPONENTS.registerComponentType("stat_overrides",
                    builder -> builder.persistent(EquipmentOverrides.CODEC).networkSynchronized(ByteBufCodecs.fromCodec(EquipmentOverrides.CODEC)));
    static final Supplier<DataComponentType<MaterialEmbossing.Stamp>> EMBOSSING = COMPONENTS.registerComponentType("embossing",
            builder -> builder.persistent(MaterialEmbossing.Stamp.CODEC).networkSynchronized(ByteBufCodecs.fromCodec(MaterialEmbossing.Stamp.CODEC)));
    static final Supplier<DataComponentType<Boolean>> MATERIAL_UNBREAKABLE = COMPONENTS.registerComponentType("material_unbreakable",
            builder -> builder.persistent(Codec.BOOL).networkSynchronized(ByteBufCodecs.BOOL));
    static final Supplier<DataComponentType<Boolean>> MATERIAL_FIRE_RESISTANCE = COMPONENTS.registerComponentType("material_fire_resistance",
            builder -> builder.persistent(Codec.BOOL));
    static final Supplier<DataComponentType<Boolean>> MATERIAL_GLINT = COMPONENTS.registerComponentType("material_glint",
            builder -> builder.persistent(Codec.BOOL));
    static final Supplier<DataComponentType<GearStorage.Limits>> STORAGE_LIMITS = COMPONENTS.registerComponentType("gear_storage_limits",
            builder -> builder.networkSynchronized(ByteBufCodecs.fromCodec(GearStorage.Limits.CODEC)));
    static final Supplier<DataComponentType<GearProcessing.Progress>> GEAR_SMELTING =
            COMPONENTS.registerComponentType("gear_smelting",builder -> builder.persistent(GearProcessing.Progress.CODEC));
    static final Supplier<DataComponentType<Integer>> SLIME_SELECTION = COMPONENTS.registerComponentType("slime_selection",
            builder -> builder.persistent(Codec.intRange(0,2)).networkSynchronized(ByteBufCodecs.VAR_INT));
    static final Supplier<DataComponentType<HelmetFeatures.Optics>> HELMET_OPTICS = COMPONENTS.registerComponentType("helmet_optics",
            builder -> builder.networkSynchronized(ByteBufCodecs.fromCodec(HelmetFeatures.Optics.CODEC)));
    static final Supplier<DataComponentType<Integer>> HELMET_MAP_SELECTION = COMPONENTS.registerComponentType("helmet_map_selection",
            builder -> builder.persistent(Codec.intRange(0,2)).networkSynchronized(ByteBufCodecs.VAR_INT));
    static final Supplier<DataComponentType<GearMobility.Properties>> MOBILITY = COMPONENTS.registerComponentType("gear_mobility",
            builder -> builder.networkSynchronized(ByteBufCodecs.fromCodec(GearMobility.Properties.CODEC)));
    static final Supplier<DataComponentType<EquipmentTank.Profile>> TANK_PROFILE = COMPONENTS.registerComponentType("gear_tank_profile",
            builder -> builder.persistent(EquipmentTank.Profile.CODEC).networkSynchronized(ByteBufCodecs.fromCodec(EquipmentTank.Profile.CODEC)));
    static final Supplier<DataComponentType<net.neoforged.neoforge.fluids.SimpleFluidContent>> TANK_FLUID =
            COMPONENTS.registerComponentType("gear_tank_fluid",builder -> builder
                    .persistent(net.neoforged.neoforge.fluids.SimpleFluidContent.CODEC)
                    .networkSynchronized(net.neoforged.neoforge.fluids.SimpleFluidContent.STREAM_CODEC));
    static final Supplier<DataComponentType<FluidDose>> PROJECTILE_DOSE =
            COMPONENTS.registerComponentType("projectile_dose",builder -> builder.persistent(FluidDose.CODEC));
    static final Supplier<DataComponentType<net.minecraft.world.item.component.ItemContainerContents>> STORED_ITEMS =
            COMPONENTS.registerComponentType("gear_storage", builder -> builder
                    .persistent(net.minecraft.world.item.component.ItemContainerContents.CODEC)
                    .networkSynchronized(net.minecraft.world.item.component.ItemContainerContents.STREAM_CODEC));
    static final Supplier<DataComponentType<Map<ResourceLocation,net.minecraft.nbt.CompoundTag>>> UPGRADE_ITEMS =
            COMPONENTS.registerComponentType("upgrade_items", builder -> builder.persistent(AttachedUpgradeItems.CODEC)
                    .networkSynchronized(ByteBufCodecs.fromCodec(AttachedUpgradeItems.CODEC)));
    static final Supplier<DataComponentType<Integer>> QUIVER_SELECTION = COMPONENTS.registerComponentType("quiver_selection",
            builder -> builder.persistent(Codec.intRange(0,8)).networkSynchronized(ByteBufCodecs.VAR_INT));
    static final Supplier<DataComponentType<HarvestTiers.DualHead>> DUAL_HARVEST_TIERS = COMPONENTS.registerComponentType("dual_harvest_tiers",
            builder -> builder.persistent(HarvestTiers.DualHead.CODEC).networkSynchronized(ByteBufCodecs.fromCodec(HarvestTiers.DualHead.CODEC)));
    static final Supplier<DataComponentType<Integer>> APPLIED_HARVEST_FLOOR = COMPONENTS.registerComponentType("applied_harvest_floor",
            builder -> builder.persistent(Codec.intRange(1,4)).networkSynchronized(ByteBufCodecs.VAR_INT));
    static final Supplier<DataComponentType<HarvestFortification.Source>> HARVEST_FORTIFICATION = COMPONENTS.registerComponentType("harvest_fortification",
            builder -> builder.persistent(HarvestFortification.Source.CODEC)
                    .networkSynchronized(ByteBufCodecs.fromCodec(HarvestFortification.Source.CODEC)));
    static final Supplier<DataComponentType<java.util.List<ResourceLocation>>> LOW_WEAR_TRAITS = COMPONENTS.registerComponentType("low_wear_traits",
            builder -> builder.persistent(ResourceLocation.CODEC.listOf()).networkSynchronized(ByteBufCodecs.fromCodec(ResourceLocation.CODEC.listOf())));
    static final Supplier<DataComponentType<Integer>> MATERIAL_SOULS = COMPONENTS.registerComponentType("material_souls",
            builder -> builder.persistent(Codec.intRange(1,1024)).networkSynchronized(ByteBufCodecs.VAR_INT));
    static final Supplier<DataComponentType<GearCoatings.Points>> COATING_POINTS = COMPONENTS.registerComponentType("coating_points",
            builder -> builder.persistent(GearCoatings.Points.CODEC).networkSynchronized(ByteBufCodecs.fromCodec(GearCoatings.Points.CODEC)));
    static final Supplier<DataComponentType<GearCoatings.Points>> COATING_LIMITS = COMPONENTS.registerComponentType("coating_limits",
            builder -> builder.networkSynchronized(ByteBufCodecs.fromCodec(GearCoatings.Points.CODEC)));
    static final Supplier<DataComponentType<MiningStreak>> MINING_STREAK = COMPONENTS.registerComponentType("mining_streak",
            builder -> builder.persistent(MiningStreak.CODEC).networkSynchronized(ByteBufCodecs.fromCodec(MiningStreak.CODEC)));
    static final Supplier<DataComponentType<Integer>> MOSS_XP = COMPONENTS.registerComponentType("moss_xp",
            builder -> builder.persistent(Codec.intRange(1,4096)).networkSynchronized(ByteBufCodecs.VAR_INT));
    static final Supplier<DataComponentType<RepairTiming>> REPAIR_TIMING = COMPONENTS.registerComponentType("repair_timing",
            builder -> builder.persistent(RepairTiming.CODEC));
    static final Supplier<DataComponentType<Long>> MATERIAL_COOLING = COMPONENTS.registerComponentType("material_cooling",
            builder -> builder.persistent(Codec.LONG).networkSynchronized(ByteBufCodecs.VAR_LONG));
    static final Supplier<DataComponentType<MaterialStrikeTraits.Progress>> MATERIAL_STRIKES = COMPONENTS.registerComponentType("material_strikes",
            builder -> builder.persistent(MaterialStrikeTraits.Progress.CODEC).networkSynchronized(ByteBufCodecs.fromCodec(MaterialStrikeTraits.Progress.CODEC)));
    static final Supplier<DataComponentType<ClassicAttack>> CLASSIC_ATTACK =
            COMPONENTS.registerComponentType("classic_attack", builder -> builder.persistent(ClassicAttack.CODEC)
                    .networkSynchronized(ByteBufCodecs.fromCodec(ClassicAttack.CODEC)));
    static final Supplier<DataComponentType<Float>> CLASSIC_WEAR_COEFFICIENT =
            COMPONENTS.registerComponentType("classic_wear_coefficient", builder -> builder
                    .persistent(Codec.floatRange(-64F, 64F)).networkSynchronized(ByteBufCodecs.FLOAT));
    static final Supplier<DataComponentType<DiamondUpgrade>> DIAMOND_UPGRADE =
            COMPONENTS.registerComponentType("diamond_upgrade",
                    builder -> builder.persistent(DiamondUpgrade.CODEC).networkSynchronized(DiamondUpgrade.STREAM_CODEC));
    static final Supplier<DataComponentType<ClassicModifiers>> CLASSIC_MODIFIERS =
            COMPONENTS.registerComponentType("classic_modifiers",
                    builder -> builder.persistent(ClassicModifiers.CODEC).networkSynchronized(ClassicModifiers.STREAM_CODEC));
    static final Supplier<DataComponentType<Integer>> MATERIAL_SLOTS = COMPONENTS.registerComponentType("material_slots",
            builder -> builder.persistent(Codec.intRange(0,MaterialSlots.MAX)).networkSynchronized(ByteBufCodecs.VAR_INT));
    static final Supplier<DataComponentType<ClassicCombatModifiers>> COMBAT_MODIFIERS =
            COMPONENTS.registerComponentType("combat_modifiers",
                    builder -> builder.persistent(ClassicCombatModifiers.CODEC).networkSynchronized(ClassicCombatModifiers.STREAM_CODEC));
    static final Supplier<Item> NECROTIC_BONE = ITEMS.registerSimpleItem("necrotic_bone");
    static final Supplier<Item> NETHER_STAR_FRAGMENT = ITEMS.registerSimpleItem("nether_star_fragment");
    static final Supplier<DataComponentType<ClassicExtras>> CLASSIC_EXTRAS =
            COMPONENTS.registerComponentType("classic_extras",
                    builder -> builder.persistent(ClassicExtras.CODEC).networkSynchronized(ClassicExtras.STREAM_CODEC));
    static final Supplier<DataComponentType<FluxUpgrade>> FLUX_UPGRADE =
            COMPONENTS.registerComponentType("flux_upgrade",
                    builder -> builder.persistent(FluxUpgrade.CODEC).networkSynchronized(FluxUpgrade.STREAM_CODEC));
    static final Supplier<DataComponentType<net.minecraft.nbt.CompoundTag>> FLUX_CELL =
            COMPONENTS.registerComponentType("flux_cell",builder -> builder.persistent(net.minecraft.nbt.CompoundTag.CODEC));
    static final Supplier<DataComponentType<Integer>> STOCK_CHARGE =
            COMPONENTS.registerComponentType("stock_charge", builder -> builder
                    .persistent(com.mojang.serialization.Codec.intRange(0, StockTraits.FULL_CHARGE))
                    .networkSynchronized(ByteBufCodecs.VAR_INT));
    static final Supplier<DataComponentType<ResourceLocation>> PART_DEFINITION =
            COMPONENTS.registerComponentType("part_definition",
                    builder -> builder.persistent(ResourceLocation.CODEC).networkSynchronized(ResourceLocation.STREAM_CODEC));
    static final Supplier<DataComponentType<ResourceLocation>> TOOL_DEFINITION =
            COMPONENTS.registerComponentType("tool_definition",
                    builder -> builder.persistent(ResourceLocation.CODEC).networkSynchronized(ResourceLocation.STREAM_CODEC));
    static final Supplier<DataComponentType<Map<ResourceLocation, ToolPartDefinition>>> INSTALLED_PARTS =
            COMPONENTS.registerComponentType("installed_parts", builder -> builder.persistent(ToolPartDefinition.INSTALLED)
                    .networkSynchronized(ByteBufCodecs.fromCodec(ToolPartDefinition.INSTALLED)));
    static final Supplier<DataComponentType<CastCharge>> CAST_CHARGE = COMPONENTS.registerComponentType("cast_charge",
            builder -> builder.persistent(CastCharge.CODEC).networkSynchronized(ByteBufCodecs.fromCodec(CastCharge.CODEC)));
    static final Supplier<DataComponentType<Map<String, CastCharge>>> FITTED_CAST_CHARGES =
            COMPONENTS.registerComponentType("fitted_cast_charges", builder -> builder.persistent(CastCharge.FITTED)
                    .networkSynchronized(ByteBufCodecs.fromCodec(CastCharge.FITTED)));

    static final Supplier<AssemblyBenchBlock> BENCH = BLOCKS.register("assembly_bench",
            () -> new AssemblyBenchBlock(BlockBehaviour.Properties.of().strength(2.5F).sound(SoundType.WOOD).noOcclusion()));
    static final Supplier<AssemblyBenchBlock> FORGE = BLOCKS.register("tool_forge",
            () -> new AssemblyBenchBlock(BlockBehaviour.Properties.of().strength(2.0F).sound(SoundType.METAL).noOcclusion()));
    public static final Supplier<MenuType<AssemblyMenu>> ASSEMBLY_MENU =
            MENUS.register("assembly_bench", () -> new MenuType<>(AssemblyMenu::new, FeatureFlags.DEFAULT_FLAGS));
    static final Supplier<MenuType<ProcessLoadingMenu>> PROCESS_LOADING_MENU = MENUS.register("process_loading",
            () -> net.neoforged.neoforge.common.extensions.IMenuTypeExtension.create(ProcessLoadingMenu::new));
    static final Supplier<MenuType<PortableWorkbenchMenu>> PORTABLE_WORKBENCH = MENUS.register("portable_workbench",
            () -> new MenuType<>(PortableWorkbenchMenu::new,FeatureFlags.DEFAULT_FLAGS));
    private static final Map<ResourceLocation, Supplier<ModularToolItem>> TOOLS = new HashMap<>();
    static final Supplier<ModularToolItem> MODULAR_PICKAXE = registerTool("modular_pickaxe", ItemAbilities.DEFAULT_PICKAXE_ACTIONS, 2);
    static final Supplier<ModularToolItem> DATA_PICKAXE =
            ITEMS.register("data_pickaxe", () -> new ModularToolItem(ToolKind.PICKAXE, ItemAbilities.DEFAULT_PICKAXE_ACTIONS, 2));
    static final Supplier<ModularToolItem> DATA_SHOVEL =
            ITEMS.register("data_shovel", () -> new ModularToolItem(ToolKind.SHOVEL, ItemAbilities.DEFAULT_SHOVEL_ACTIONS, 1));
    static final Supplier<ModularToolItem> DATA_HAMMER =
            ITEMS.register("data_hammer", () -> new ModularToolItem(ToolKind.HAMMER, Set.of(ItemAbilities.PICKAXE_DIG), 1));
    static final Supplier<ModularToolItem> DATA_EXCAVATOR =
            ITEMS.register("data_excavator", () -> new ModularToolItem(ToolKind.EXCAVATOR, ItemAbilities.DEFAULT_SHOVEL_ACTIONS, 1));
    static final Supplier<ModularToolItem> DATA_LUMBER_AXE =
            ITEMS.register("data_lumberaxe", () -> new ModularToolItem(ToolKind.LUMBER_AXE, ItemAbilities.DEFAULT_AXE_ACTIONS, 1));
    static final Supplier<ModularToolItem> DATA_SCYTHE =
            ITEMS.register("data_scythe", () -> new ModularToolItem(ToolKind.SCYTHE, Set.of(), 1));
    static final Supplier<ModularToolItem> DATA_HATCHET =
            ITEMS.register("data_hatchet", () -> new ModularToolItem(ToolKind.HATCHET, ItemAbilities.DEFAULT_AXE_ACTIONS, 1));
    static final Supplier<ModularToolItem> DATA_HOE =
            ITEMS.register("data_hoe", () -> new ModularToolItem(ToolKind.HOE, ItemAbilities.DEFAULT_HOE_ACTIONS, 1));
    static final Supplier<ModularToolItem> DATA_MATTOCK =
            ITEMS.register("data_mattock", () -> new ModularToolItem(ToolKind.MATTOCK,
                    java.util.stream.Stream.of(ItemAbilities.DEFAULT_AXE_ACTIONS, ItemAbilities.DEFAULT_SHOVEL_ACTIONS,
                            Set.of(ItemAbilities.HOE_TILL)).flatMap(Set::stream)
                            .collect(java.util.stream.Collectors.toUnmodifiableSet()), 1));
    static final Supplier<ModularToolItem> DATA_SHEARS =
            ITEMS.register("data_shears", () -> new ModularToolItem(ToolKind.SHEARS, ItemAbilities.DEFAULT_SHEARS_ACTIONS, 0));
    private static final Map<ToolKind, Supplier<ModularToolItem>> WEAPONS = registerWeapons();
    static final Supplier<Item> BALL_OF_MOSS = ITEMS.registerSimpleItem("ball_of_moss", new Item.Properties());
    static final Supplier<Item> MENDING_MOSS = ITEMS.registerSimpleItem("mending_moss", new Item.Properties());
    static final Supplier<Item> LAVA_CRYSTAL = ITEMS.registerSimpleItem("lava_crystal", new Item.Properties());
    static final Supplier<Item> SILKY_CLOTH = ITEMS.registerSimpleItem("silky_cloth", new Item.Properties());
    static final Supplier<Item> SILKY_JEWEL = ITEMS.registerSimpleItem("silky_jewel", new Item.Properties());
    private static final Map<ToolPartDefinition.Role, Supplier<DataToolPartItem>> PART_CARRIERS =
            java.util.Arrays.stream(ToolPartDefinition.Role.values()).collect(java.util.stream.Collectors.toUnmodifiableMap(
                    role -> role, role -> ITEMS.register(role.carrierPath(), () -> new DataToolPartItem(role))));

    private EquipmentContent() {}

    public static ItemStack castingResult(net.minecraft.world.level.Level level, ItemStack mold, ItemStack template) {
        if (template.getItem() instanceof ModularToolItem item && item.kind() == ToolKind.PLATE_SHIELD) {
            return DefenseContent.castShield(level, mold, template);
        }
        return template.copy();
    }

    public static ItemStack preparedShieldCasting(ItemStack mold, ItemStack template, dev.forgebound.material.MaterialCatalog catalog,
                                                 Map<ResourceLocation, ToolPartDefinition> parts, Map<ResourceLocation, ToolDefinition> tools,
                                                 java.util.function.BiFunction<ResourceLocation, ResourceLocation, ResourceLocation> pair) {
        return preparedShieldCasting(mold,template,catalog,parts,tools,pair,null);
    }

    public static ItemStack preparedShieldCasting(ItemStack mold, ItemStack template, dev.forgebound.material.MaterialCatalog catalog,
                                                 Map<ResourceLocation, ToolPartDefinition> parts, Map<ResourceLocation, ToolDefinition> tools,
                                                 java.util.function.BiFunction<ResourceLocation, ResourceLocation, ResourceLocation> pair,
                                                 dev.forgebound.material.MaterialTraits traits) {
        return DefenseContent.castShield(mold, template, catalog, parts::get, tools::get, pair, BuiltInRegistries.BLOCK, traits);
    }

    public static void register(IEventBus modBus) {
        SlimeShots.register();
        SeveringDrops.register();
        ignoreAmmoUsageComponent(EQUIPMENT_TRAITS);
        ignoreAmmoUsageComponent(RANGED_TRAIT_EFFECTS);
        ignoreAmmoUsageComponent(STOCK_CHARGE);
        modBus.addListener(ModifierAvailability::register);
        modBus.addListener(GearStorage::registerPackets);
        modBus.addListener(GearMobility::registerPackets);
        modBus.addListener(CreativeSlotNetwork::register);
        modBus.addListener(MountedFluxCell::register);
        DefenseContent.register(modBus);
        PlacedFryingPan.register(modBus);
        PlacedBattleSign.register(modBus);
        ClassicMaterials.register(modBus, ENTITIES, ITEMS);
        ENTITIES.register(modBus);
        PartStationContent.register(modBus);
        WorkshopStations.register(modBus);
        ITEMS.registerSimpleItem("material_sample", new Item.Properties());
        ITEMS.registerSimpleItem("slimy_mud", new Item.Properties());
        ITEMS.registerSimpleItem("slime_crystal", new Item.Properties());
        ITEMS.register("assembly_bench", () -> new BlockItem(BENCH.get(), new Item.Properties()));
        ITEMS.register("tool_forge", () -> new BlockItem(FORGE.get(), new Item.Properties()));
        for (var soil : java.util.List.of("graveyard_soil", "consecrated_soil")) {
            var block = BLOCKS.register(soil, () -> new Block(BlockBehaviour.Properties.ofFullCopy(Blocks.DIRT)));
            ITEMS.register(soil, () -> new BlockItem(block.get(), new Item.Properties()));
        }
        registerPart("copper_pickaxe_head", ToolPartDefinition.Role.HEAD, "c11000_annealed", "pickaxe_head");
        registerPart("hardened_copper_pickaxe_head", ToolPartDefinition.Role.HEAD, "c11000_half_hard", "pickaxe_head");
        registerPart("oak_pickaxe_handle", ToolPartDefinition.Role.HANDLE, "oak_white_12pct", "wooden_handle");
        registerPart("resin_pickaxe_handle", ToolPartDefinition.Role.HANDLE, "sample_resin", "handle");
        registerPart("wooden_tool_binding", ToolPartDefinition.Role.BINDING, "oak_white_12pct", "binding");
        registerPart("paper_tool_binding", ToolPartDefinition.Role.BINDING, "paper", "binding");

        COMPONENTS.register(modBus);
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        MENUS.register(modBus);
        EFFECTS.register(modBus);
        modBus.addListener(EquipmentContent::registerCapabilities);
    }

    private static void registerCapabilities(RegisterCapabilitiesEvent event) {
        event.registerItem(Capabilities.EnergyStorage.ITEM, (stack, context) -> FluxUpgrade.storage(stack),
                MODULAR_PICKAXE.get(), DATA_PICKAXE.get(), DATA_SHOVEL.get(), DATA_HAMMER.get(), DATA_EXCAVATOR.get(),
                DATA_LUMBER_AXE.get(), DATA_SCYTHE.get(), DATA_HATCHET.get(), DATA_HOE.get(), DATA_MATTOCK.get(), DATA_SHEARS.get());
        WEAPONS.values().forEach(weapon -> event.registerItem(Capabilities.EnergyStorage.ITEM,
                (stack, context) -> FluxUpgrade.storage(stack), weapon.get()));
        event.registerItem(Capabilities.FluidHandler.ITEM,(stack,context) -> EquipmentTank.handler(stack),
                BuiltInRegistries.ITEM.stream().filter(item -> item instanceof ModularEquipment).toArray(Item[]::new));
    }

    private static Map<ToolKind, Supplier<ModularToolItem>> registerWeapons() {
        var weapons = new EnumMap<ToolKind, Supplier<ModularToolItem>>(ToolKind.class);
        for (var kind : ToolKind.values()) {
            if (!kind.isMeleeWeapon() && !kind.isRanged() && !kind.isShield() && kind != ToolKind.CHISEL) continue;
            Set<ItemAbility> abilities = switch (kind) {
                case BROADSWORD, CUTLASS -> Set.of(ItemAbilities.SWORD_DIG, ItemAbilities.SWORD_SWEEP, ItemAbilities.SHIELD_BLOCK);
                case LONGSWORD, RAPIER, CLEAVER -> ItemAbilities.DEFAULT_SWORD_ACTIONS;
                case CHISEL -> Set.of();
                case BATTLESIGN, TRAVELERS_SHIELD, PLATE_SHIELD -> Set.of(ItemAbilities.SHIELD_BLOCK);
                case BATTLEAXE -> ItemAbilities.DEFAULT_AXE_ACTIONS;
                default -> kind.isRanged() ? Set.of() : Set.of(ItemAbilities.SWORD_DIG);
            };
            weapons.put(kind, ITEMS.register("data_" + kind.name().toLowerCase(Locale.ROOT),
                    () -> new ModularToolItem(kind, abilities, kind.isRanged() && kind != ToolKind.JAVELIN ? 0 : 1)));
        }
        return weapons;
    }

    private static void registerPart(String name, ToolPartDefinition.Role role, String material, String partModel) {
        ITEMS.register(name, () -> new PickaxePartItem(role, id(material), id(partModel)));
    }

    private static Supplier<ModularToolItem> registerTool(String name, Set<ItemAbility> abilities, int wearPerHit) {
        var item = ITEMS.register(name, () -> new ModularToolItem(ToolKind.PICKAXE, abilities, wearPerHit));
        TOOLS.put(id(name), item);
        return item;
    }

    public static Set<ResourceLocation> toolIds() {
        return Set.copyOf(TOOLS.keySet());
    }

    static ItemStack createTool(ResourceLocation id, ToolKind kind) {
        var nativeItem = TOOLS.get(id);
        if (nativeItem != null) {
            return new ItemStack(nativeItem.get());
        }
        var stack = new ItemStack(switch (kind) {
            case PICKAXE -> DATA_PICKAXE.get();
            case SHOVEL -> DATA_SHOVEL.get();
            case HAMMER -> DATA_HAMMER.get();
            case EXCAVATOR -> DATA_EXCAVATOR.get();
            case LUMBER_AXE -> DATA_LUMBER_AXE.get();
            case SCYTHE -> DATA_SCYTHE.get();
            case HATCHET -> DATA_HATCHET.get();
            case HOE -> DATA_HOE.get();
            case MATTOCK -> DATA_MATTOCK.get();
            case SHEARS -> DATA_SHEARS.get();
            case BROADSWORD, LONGSWORD, RAPIER, CLEAVER, BATTLEAXE, DAGGER, SPEAR, WARHAMMER,
                 SHORTBOW, LONGBOW, CROSSBOW, SHURIKEN, JAVELIN, ARROW, BOLT, TRAVELERS_SHIELD, PLATE_SHIELD,
                 BATTLESIGN, CUTLASS, FRYING_PAN, CHISEL, THROWING_KNIFE -> WEAPONS.get(kind).get();
            case PLATE_HELMET, PLATE_CHESTPLATE, PLATE_LEGGINGS, PLATE_BOOTS -> DefenseContent.plateArmor(kind);
        });
        stack.set(TOOL_DEFINITION.get(), id);
        return stack;
    }

    static ResourceLocation definitionOf(ItemStack stack) {
        var definition = stack.get(TOOL_DEFINITION.get());
        return definition != null || isDataTool(stack) ? definition : BuiltInRegistries.ITEM.getKey(stack.getItem());
    }

    static boolean isDataTool(ItemStack stack) {
        return stack.is(DATA_PICKAXE.get()) || stack.is(DATA_SHOVEL.get())
                || stack.is(DATA_HAMMER.get()) || stack.is(DATA_EXCAVATOR.get())
                || stack.is(DATA_LUMBER_AXE.get()) || stack.is(DATA_SCYTHE.get())
                || stack.is(DATA_HATCHET.get()) || stack.is(DATA_HOE.get())
                || stack.is(DATA_MATTOCK.get()) || stack.is(DATA_SHEARS.get())
                || stack.getItem() instanceof ModularEquipment tool && (tool.kind().isMeleeWeapon()
                    || tool.kind().isRanged() || tool.kind().isShield() || tool.kind().isPlateArmor() || tool.kind() == ToolKind.CHISEL);
    }

    static DataToolPartItem partCarrier(ToolPartDefinition.Role role) {
        return PART_CARRIERS.get(role).get();
    }

    static ResourceLocation id(String path) {
        return Forgebound.id(path);
    }

    public static Map<ResourceLocation, ToolPartDefinition> nativeParts() {
        var parts = new HashMap<ResourceLocation, ToolPartDefinition>();
        BuiltInRegistries.ITEM.entrySet().forEach(entry -> {
            if (entry.getValue() instanceof PickaxePartItem part) parts.put(entry.getKey().location(), part.definition());
        });
        return Map.copyOf(parts);
    }

    public static ResourceLocation partId(ItemStack stack) {
        return stack.get(PART_DEFINITION.get());
    }

    public static ToolPartDefinition.Role partRole(ItemStack stack) {
        return ToolPart.roleOf(stack);
    }

    public static ResourceLocation castPartId(ItemStack stack) {
        return stack.getItem() instanceof PickaxePartItem ? BuiltInRegistries.ITEM.getKey(stack.getItem()) : partId(stack);
    }

    public static CastCharge castCharge(ItemStack stack) {
        return stack.get(CAST_CHARGE.get());
    }

    public static CastCharge fittedCastCharge(ItemStack stack, int slot) {
        return stack.getOrDefault(FITTED_CAST_CHARGES.get(), Map.<String, CastCharge>of()).get(Integer.toString(slot));
    }

    public static void recordCastCharge(net.minecraft.server.level.ServerLevel level, ItemStack mold, ItemStack result,
                                        net.neoforged.neoforge.fluids.FluidStack paid) {
        if (result.isEmpty() || paid.isEmpty()) return;
        int amount = CastCharge.amountPerItem(paid.getAmount(), result.getCount());
        if (amount <= 0) return;
        var fluid = BuiltInRegistries.FLUID.getKey(paid.getFluid());
        if (recordShieldCastCharge(result, fluid, amount)) return;
        var resources = level.getServer().getResourceManager();
        var part = ToolPart.fromInput(resources, result);
        if (part != null && part.definition().core().isPresent()) {
            var rod = ToolPart.fromInput(resources, mold);
            var coreMaterial = part.definition().core().orElseThrow().material();
            var core = rod != null && rod.role() == ToolPartDefinition.Role.HANDLE && rod.material().equals(coreMaterial)
                    && rod.charge() != null
                    ? java.util.Optional.of(new CastCharge.Core(rod.charge().fluid(), rod.charge().amount()))
                    : java.util.Optional.<CastCharge.Core>empty();
            result.set(CAST_CHARGE.get(), new CastCharge(fluid, amount, core));
            return;
        }
        recordCastCharge(level, result, paid);
    }

    public static void recordShieldCastCharge(ItemStack result, net.neoforged.neoforge.fluids.FluidStack paid) {
        if (result.isEmpty() || paid.isEmpty()) return;
        int amount = CastCharge.amountPerItem(paid.getAmount(), result.getCount());
        if (amount > 0) recordShieldCastCharge(result, BuiltInRegistries.FLUID.getKey(paid.getFluid()), amount);
    }

    private static boolean recordShieldCastCharge(ItemStack result, ResourceLocation fluid, int amount) {
        if (gearKind(result) != ToolKind.PLATE_SHIELD || EquippedToolParts.get(result) == null) return false;
        var charges = new HashMap<>(result.getOrDefault(FITTED_CAST_CHARGES.get(), Map.<String, CastCharge>of()));
        charges.put("1", new CastCharge(fluid, amount));
        result.set(FITTED_CAST_CHARGES.get(), Map.copyOf(charges));
        return true;
    }

    static void appendCastTooltip(ItemStack stack, List<net.minecraft.network.chat.Component> lines) {
        var charge = castCharge(stack);
        if (charge == null) return;
        lines.add(castTooltip("tooltip.forgebound.cast_charge_source", charge.fluid(), charge.amount()));
        charge.core().ifPresent(core -> lines.add(castTooltip("tooltip.forgebound.cast_charge_core", core.fluid(), core.amount())));
    }

    private static net.minecraft.network.chat.Component castTooltip(String key, ResourceLocation fluid, int amount) {
        var name = BuiltInRegistries.FLUID.getOptional(fluid)
                .map(value -> new net.neoforged.neoforge.fluids.FluidStack(value, 1).getHoverName())
                .orElseGet(() -> net.minecraft.network.chat.Component.literal(fluid.getPath()));
        return net.minecraft.network.chat.Component.translatable(key, name, amount, fluid.getNamespace());
    }

    public static void recordCastCharge(net.minecraft.server.level.ServerLevel level, ItemStack part,
                                       net.neoforged.neoforge.fluids.FluidStack paid) {
        var id = castPartId(part);
        if (id == null) return;
        part.remove(CAST_CHARGE.get());
        var fluid = BuiltInRegistries.FLUID.getKey(paid.getFluid());
        var entry = dev.forgebound.material.MaterialReload.chargedPartMelts(level.getServer().getResourceManager())
                .get(new PartCastingDefaults.RecyclingInput(id, fluid));
        if (entry == null || !entry.value().ingredient().test(part)
                || !net.neoforged.neoforge.fluids.FluidStack.isSameFluidSameComponents(entry.value().fluid(), paid)) return;
        int perPart = Math.min(entry.value().fluid().getAmount(), paid.getAmount() / part.getCount());
        if (perPart > 0) part.set(CAST_CHARGE.get(), new CastCharge(fluid, perPart));
    }

    public static net.minecraft.network.chat.Component partDisplayName(ResourceLocation id) {
        return ToolPart.dataName(id);
    }

    static net.minecraft.network.chat.Component defaultGearName(ItemStack stack) {
        var definition = definitionOf(stack);
        if (definition == null || !definition.getNamespace().equals(dev.forgebound.Forgebound.MOD_ID)) return null;
        var fitted = InstalledParts.read(stack);
        if (fitted == null) return null;
        var primary = fitted.part(primaryPartSlot(fitted.kind()));
        if (primary == null) return null;
        var material = primary.material();
        var prefix = net.minecraft.network.chat.Component.translatableWithFallback(
                net.minecraft.Util.makeDescriptionId("material", material) + ".prefix", "%s", ToolPart.materialName(material));
        return net.minecraft.network.chat.Component.translatable("tool.forgebound.workshop", prefix, fitted.kind().displayName());
    }

    static int primaryPartSlot(ToolKind kind) { return kind == ToolKind.PLATE_SHIELD ? 1 : 0; }

    public static java.util.List<ResourceLocation> gearPartIds(ItemStack stack) {
        var equipped = EquippedToolParts.get(stack);
        return equipped == null ? java.util.List.of() : java.util.List.copyOf(equipped.ids());
    }

    public static java.util.List<dev.forgebound.api.v1.ForgeboundApi.Part> traitParts(ItemStack stack) {
        var equipment = apiEquipment(stack);
        if (equipment.isEmpty()) return java.util.List.of();
        var installed = equipment.orElseThrow().installedParts();
        if (gearKind(stack) != ToolKind.BOLT) return installed;
        var fitted = InstalledParts.read(stack);
        var outer = fitted == null ? null : fitted.part(0);
        if (outer == null || outer.definition().core().isEmpty()) return installed;
        var core = outer.definition().core().orElseThrow();
        var result = new java.util.ArrayList<>(installed);
        result.add(new dev.forgebound.api.v1.ForgeboundApi.Part(outer.id(), "bolt_core", core.material(), core.model()));
        return java.util.List.copyOf(result);
    }

    public static ItemStack apiPartStack(ResourceLocation id, ToolPartDefinition definition) {
        return new ToolPart(id, definition, !(BuiltInRegistries.ITEM.get(id) instanceof PickaxePartItem)).asItem();
    }

    /** The financial record is carried separately when fungible part stock is quoted. */
    public static boolean isStockPart(ItemStack stack, ResourceLocation id, ToolPartDefinition definition) {
        var standard = apiPartStack(id, definition);
        var paid = castCharge(stack);
        if (paid != null) standard.set(CAST_CHARGE.get(), paid);
        return ItemStack.isSameItemSameComponents(standard, stack);
    }

    public static java.util.List<Item> dataPartItems() {
        return PART_CARRIERS.values().stream().<Item>map(Supplier::get).toList();
    }

    /** Re-evaluates the base assembly formula for the physical parts in a saved stack. */
    public static Map<String, Number> assemblyValues(ItemStack stack, dev.forgebound.material.MaterialCatalog catalog) {
        return assemblyValues(stack, catalog, null);
    }

    public static Map<String, Number> assemblyValues(ItemStack stack, dev.forgebound.material.MaterialCatalog catalog,
                                                     ToolDefinition definition) {
        var parts = traitParts(stack);
        if (parts.isEmpty()) return Map.of();
        var values = parts.stream().map(part -> catalog.calculate(part.material(), part.model())).toList();
        var kind = gearKind(stack);
        var result = ToolAssemblyStats.calculate(kind, values, slot -> {
            var part = parts.get(slot);
            return ToolAssemblyStats.materialGrip(catalog, part.material(), part.model());
        });
        if (result == null) return Map.of();
        var out = new java.util.LinkedHashMap<String, Number>();
        out.put("base_durability", result.durability());
        if (kind.isPlateArmor()) {
            var protection = DefenseContent.protection(values.getFirst(), values.get(1));
            out.put("armor", protection.armor());
            out.put("armor_toughness", protection.toughness());
            out.put("knockback_resistance", protection.knockback());
        }
        out.put("mining_speed", result.speed());
        if (result.secondarySpeed() > 0) out.put("secondary_mining_speed", result.secondarySpeed());
        result.headAttack().ifPresent(value -> out.put("head_attack", value));
        result.primaryHarvest().ifPresent(value -> out.put("harvest_level", value));
        result.secondaryHarvest().ifPresent(value -> out.put("secondary_harvest_level", value));
        if (definition != null && definition.kind() == kind && hasMeleeAttackSpeed(kind)) {
            var speed = definition.attackSpeed();
            out.put("attack_speed_multiplier", speed.usesHandles() ? result.attackSpeedMultiplier() : 1);
            out.put("attack_speed", 4 + speed.modifier(result.attackSpeedMultiplier()));
        }
        return out;
    }

    public static java.util.OptionalDouble savedAttackSpeed(ItemStack stack) {
        return hasMeleeAttackSpeed(gearKind(stack)) && stack.has(net.minecraft.core.component.DataComponents.ATTRIBUTE_MODIFIERS)
                ? java.util.OptionalDouble.of(EquipmentStats.attackSpeed(stack)) : java.util.OptionalDouble.empty();
    }

    public static double baseWeaponDamage(ItemStack stack) { return EquipmentStats.baseMeleeDamage(stack); }

    public static double miningSpeedAddedPerHead(ItemStack stack) {
        var kind = gearKind(stack);
        return kind == null || kind.miningSpeedFactor() <= 0 ? 0 : ClassicModifiers.get(stack).miningBonus(kind) / kind.miningSpeedFactor();
    }

    public static java.util.OptionalDouble flightSpeed(ItemStack stack) {
        var stats = stack.get(RANGED_STATS.get());
        return stats == null ? java.util.OptionalDouble.empty() : java.util.OptionalDouble.of(stats.velocity());
    }

    /** Actual draw requirement after material and installed enhancement effects. */
    public static int rangedDrawTicks(ItemStack stack,net.minecraft.world.entity.LivingEntity user) {
        var stats=RangedStats.effective(stack);
        return stats==null?0:stats.drawTicks(stack,user);
    }

    private static boolean hasMeleeAttackSpeed(ToolKind kind) {
        return kind != null && !kind.isRanged() && !kind.isShield() && !kind.isPlateArmor();
    }

    public static java.util.Optional<dev.forgebound.api.v1.ForgeboundApi.Equipment> apiEquipment(ItemStack stack) {
        var id = gearDefinition(stack);
        if (id != null && stack.getItem() instanceof TravelerArmorItem travel) {
            return java.util.Optional.of(new dev.forgebound.api.v1.ForgeboundApi.Equipment(
                    id, travel.kind().typeId().toString(), java.util.List.of(), stack.getDamageValue(),
                    stack.getMaxDamage(), PickaxeCondition.get(stack).broken()));
        }
        var fitted = InstalledParts.read(stack);
        if (fitted == null || id == null) return java.util.Optional.empty();
        var kind = fitted.kind();
        var parts = new java.util.ArrayList<dev.forgebound.api.v1.ForgeboundApi.Part>();
        for (var slot : fitted.slots()) {
            var part = slot.part();
            if (part == null) return java.util.Optional.empty();
            parts.add(new dev.forgebound.api.v1.ForgeboundApi.Part(
                    part.id(), part.role().getSerializedName(), part.material(), part.model()));
        }
        return java.util.Optional.of(new dev.forgebound.api.v1.ForgeboundApi.Equipment(
                id, kind.typeId().toString(), parts, stack.getDamageValue(), stack.getMaxDamage(), PickaxeCondition.get(stack).broken()));
    }

    public static dev.forgebound.api.v1.ForgeboundApi.Modifiers apiModifiers(ItemStack stack, ToolDefinition definition) {
        var existing = ClassicModifiers.get(stack);
        var levels = new java.util.TreeMap<String, Integer>();
        levels.put("redstone", existing.redstone());
        levels.put("quartz", existing.quartz());
        levels.put("moss", existing.moss());
        levels.put("luck", existing.luck().units());
        levels.put("autosmelt", existing.autosmelt() ? 1 : 0);
        levels.put("magnetic", existing.magnetic());
        levels.put("diamond", stack.has(DIAMOND_UPGRADE.get()) ? 1 : 0);
        levels.put("flux", FluxUpgrade.hasBattery(stack) ? 1 : 0);
        var extras = ClassicExtras.get(stack);
        for (var upgrade : ClassicExtras.Upgrade.values()) levels.put(upgrade.id(), extras.level(upgrade));
        ClassicCombatModifiers.get(stack).progress().forEach((kind, units) -> levels.put(kind.id(), units));
        levels.values().removeIf(value -> value == 0);
        return new dev.forgebound.api.v1.ForgeboundApi.Modifiers(
                ClassicModifiers.remainingSlots(stack, definition.initialModifierSlots()), levels);
    }

    /** Registers a per-use counter that does not change ammunition identity. */
    public static void ignoreAmmoUsageComponent(Supplier<? extends DataComponentType<?>> component) {
        AMMO_USAGE_COMPONENTS.add(component);
    }

    public static ToolKind gearKind(ItemStack stack) {
        if (stack.getItem() instanceof TravelerArmorItem travel) return travel.kind();
        return stack.getItem() instanceof ModularEquipment gear ? gear.kind() : null;
    }

    static boolean hasEquipmentBody(ItemStack stack) {
        return stack.getItem() instanceof TravelerArmorItem || EquippedToolParts.get(stack) != null;
    }

    public static boolean isWorkingGear(ItemStack stack) {
        return gearKind(stack) != null && hasEquipmentBody(stack)
                && (stack.getItem() instanceof TravelerArmorItem || stack.has(net.minecraft.core.component.DataComponents.TOOL))
                && !PickaxeCondition.get(stack).broken();
    }

    public static boolean hasSynchronizedTrait(ItemStack stack,ResourceLocation trait) {
        return EquipmentTraitSummary.includes(stack,trait);
    }

    public static boolean hasSynchronizedTraitSummary(ItemStack stack) {
        return stack.has(EQUIPMENT_TRAITS.get());
    }

    public static int installedTraitUpgrade(ItemStack stack,ResourceLocation upgrade) {
        return TraitUpgrades.level(stack,upgrade);
    }

    public static int activeTraitUpgrade(net.minecraft.server.level.ServerLevel level,ItemStack stack,ResourceLocation upgrade) {
        var rules = dev.forgebound.material.MaterialReload.traitRules(level.getServer().getResourceManager());
        return TraitUpgrades.activeLevels(rules,stack).getOrDefault(upgrade,0);
    }

    public static int synchronizedActiveUpgradeLevel(ItemStack stack,ResourceLocation upgrade) {
        return EquipmentTraitSummary.activeUpgradeLevel(stack,upgrade);
    }

    public static java.util.Optional<ExternalUpgradeState> externalUpgradeState(ItemStack stack,ResourceLocation upgrade) {
        var states = stack.get(EXTERNAL_UPGRADES.get());
        return states == null ? java.util.Optional.empty() : java.util.Optional.ofNullable(states.get(upgrade));
    }

    public static void setExternalUpgradeState(ItemStack stack,ResourceLocation upgrade,ExternalUpgradeState state) {
        var values = new java.util.TreeMap<>(stack.getOrDefault(EXTERNAL_UPGRADES.get(),java.util.Map.of()));
        if (state == null) values.remove(upgrade);
        else values.put(upgrade,state);
        if (values.isEmpty()) stack.remove(EXTERNAL_UPGRADES.get());
        else stack.set(EXTERNAL_UPGRADES.get(),java.util.Map.copyOf(values));
    }

    public static boolean canApplyExternalUpgrade(net.minecraft.server.level.ServerLevel level,ItemStack stack,ResourceLocation upgrade) {
        return TraitUpgrades.status(MaterialReload.traitRules(level.getServer().getResourceManager()),stack,
                ToolMaintenance.serviceDefinition(level,stack),upgrade) == WorkshopOperation.Status.READY;
    }

    /** Previews the core slot payment for a recipe whose ingredients are settled by another machine. */
    public static ItemStack externalUpgradeResult(net.minecraft.server.level.ServerLevel level,ItemStack stack,ResourceLocation upgrade) {
        return TraitUpgrades.apply(level,stack,ToolMaintenance.serviceDefinition(level,stack),upgrade,null).output();
    }

    public static ItemStack removeExternalUpgrade(net.minecraft.server.level.ServerLevel level,ItemStack stack,ResourceLocation upgrade) {
        return ModifierRemoval.external(level,stack,upgrade);
    }

    public static java.util.Optional<dev.forgebound.api.v1.ForgeboundApi.Modifiers> apiModifiers(
            net.minecraft.server.level.ServerLevel level, ItemStack stack) {
        if (gearKind(stack) == null) return java.util.Optional.empty();
        var definition = ToolMaintenance.serviceDefinition(level, stack);
        return definition == null ? java.util.Optional.empty() : java.util.Optional.of(apiModifiers(stack, definition));
    }

    public static void spendGearWear(ItemStack stack, net.minecraft.server.level.ServerPlayer player, int amount) {
        EquipmentWear.apply(stack, player, amount);
    }

    public static int classicReinforcement(ItemStack stack) {
        return ClassicExtras.get(stack).reinforced();
    }

    public static ResourceLocation gearDefinition(ItemStack stack) {
        return gearKind(stack) == null ? null : definitionOf(stack);
    }

    public static java.util.List<ResourceLocation> gearMaterials(ItemStack stack) {
        var fitted = InstalledParts.read(stack);
        return fitted == null ? List.of() : fitted.slots().stream().map(InstalledParts.Slot::part)
                .filter(java.util.Objects::nonNull).map(ToolPart::material).toList();
    }

    public static boolean rewardModifierSlot(net.minecraft.server.level.ServerPlayer owner, ItemStack stack) {
        if (!isWorkingGear(stack)) return false;
        var definition = dev.forgebound.material.MaterialReload.tools(owner.server.getResourceManager()).get(definitionOf(stack));
        if (definition == null) return false;
        var existing = ClassicModifiers.get(stack);
        int slots = ClassicModifiers.remainingSlots(stack, definition.initialModifierSlots());
        if (slots == Integer.MAX_VALUE) return false;
        existing.withRemainingSlots(slots + 1).write(stack);
        return true;
    }
}
