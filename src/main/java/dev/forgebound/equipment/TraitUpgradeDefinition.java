package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.material.TraitAction.Coating;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.chat.Component;
import net.minecraft.util.StringRepresentable;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/** A paid equipment upgrade that uses the existing trait rules at runtime. */
public record TraitUpgradeDefinition(Map<ResourceLocation,Integer> traits, List<Target> targets,
                                     int maxLevel, boolean enabled, Requirements requirements, Optional<Refill> refill,
                                     SlotPayment slotPayment,int slotsGranted,boolean embossPart,boolean fortifyPart,
                                     List<ResourceLocation> conflicts,Optional<ResourceLocation> variantGroup,boolean rebalanceSlots,
                                     Optional<SlotKind> grantsFocusedSlot,Optional<SlotKind> usesFocusedSlot,boolean boostPrimaryTrait) {
    public enum SlotKind implements StringRepresentable {
        DEFENSE, ABILITY;

        private static final Codec<SlotKind> CODEC = StringRepresentable.fromEnum(SlotKind::values);

        @Override public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }

        Component displayName() { return Component.translatable("tooltip.forgebound.focused_slot." + getSerializedName()); }
    }
    public record Refill(Coating coating,int amount) {
        private static final Codec<Refill> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Coating.CODEC.fieldOf("coating").forGetter(Refill::coating),
                Codec.intRange(1,GearCoatings.MAX_POINTS).fieldOf("amount").forGetter(Refill::amount)
        ).apply(fields,Refill::new));
    }

    public record SlotPayment(int initial,Optional<Integer> repeat,boolean requiresFocusedSlot) {
        private static final MapCodec<SlotPayment> CODEC = RecordCodecBuilder.mapCodec(fields -> fields.group(
                Codec.intRange(0,32).optionalFieldOf("slot_cost",1).forGetter(SlotPayment::initial),
                Codec.intRange(0,32).optionalFieldOf("repeat_slot_cost").forGetter(SlotPayment::repeat),
                Codec.BOOL.optionalFieldOf("requires_focused_slot",false).forGetter(SlotPayment::requiresFocusedSlot)
        ).apply(fields,SlotPayment::new));

        public SlotPayment(int initial,Optional<Integer> repeat) {
            this(initial,repeat,false);
        }
    }

    public record Requirements(Map<String,Integer> all,List<Map<String,Integer>> any,boolean active,List<ResourceLocation> equipment,
                               List<ResourceLocation> primaryMaterials,List<ResourceLocation> donorMaterials) {
        private static final Codec<Map<String,Integer>> GROUP = Codec.unboundedMap(ClassicModifiers.Configuration.ID,
                Codec.intRange(1,Integer.MAX_VALUE));
        private static final Codec<Map<String,Integer>> ALTERNATIVE = GROUP.validate(group -> group.isEmpty()
                ? DataResult.error(() -> "An alternative prerequisite group must name an upgrade") : DataResult.success(group));
        private static final MapCodec<Requirements> CODEC = RecordCodecBuilder.mapCodec(fields -> fields.group(
                GROUP.optionalFieldOf("requires",Map.of()).forGetter(Requirements::all),
                ALTERNATIVE.listOf(1,16).optionalFieldOf("requires_any",List.of()).forGetter(Requirements::any),
                Codec.BOOL.optionalFieldOf("requires_active",false).forGetter(Requirements::active),
                ResourceLocation.CODEC.listOf(1,32).optionalFieldOf("equipment_definitions",List.of()).forGetter(Requirements::equipment),
                ResourceLocation.CODEC.listOf(1,32).optionalFieldOf("primary_part_materials",List.of()).forGetter(Requirements::primaryMaterials),
                ResourceLocation.CODEC.listOf(1,32).optionalFieldOf("donor_materials",List.of()).forGetter(Requirements::donorMaterials)
        ).apply(fields,Requirements::new));

        public Requirements {
            all = Map.copyOf(all);
            any = any.stream().map(Map::copyOf).toList();
            equipment = List.copyOf(equipment);
            primaryMaterials = List.copyOf(primaryMaterials);
            donorMaterials = List.copyOf(donorMaterials);
        }
    }

    public static final Codec<TraitUpgradeDefinition> CODEC = RecordCodecBuilder.<TraitUpgradeDefinition>create(fields -> fields.group(
            Codec.unboundedMap(ResourceLocation.CODEC, Codec.intRange(1, 16)).optionalFieldOf("traits",Map.of()).forGetter(TraitUpgradeDefinition::traits),
            StringRepresentable.fromEnum(Target::values).listOf().optionalFieldOf("targets", List.of(Target.ANY)).forGetter(TraitUpgradeDefinition::targets),
            Codec.intRange(1, 64).optionalFieldOf("max_level", 1).forGetter(TraitUpgradeDefinition::maxLevel),
            Codec.BOOL.optionalFieldOf("enabled", true).forGetter(TraitUpgradeDefinition::enabled),
            Requirements.CODEC.forGetter(TraitUpgradeDefinition::requirements),
            Refill.CODEC.optionalFieldOf("refill").forGetter(TraitUpgradeDefinition::refill),
            SlotPayment.CODEC.forGetter(TraitUpgradeDefinition::slotPayment),
            Codec.intRange(0,32).optionalFieldOf("slots_granted",0).forGetter(TraitUpgradeDefinition::slotsGranted),
            Codec.BOOL.optionalFieldOf("emboss_part",false).forGetter(TraitUpgradeDefinition::embossPart),
            Codec.BOOL.optionalFieldOf("fortify_part",false).forGetter(TraitUpgradeDefinition::fortifyPart),
            ResourceLocation.CODEC.listOf(0,16).optionalFieldOf("conflicts",List.of()).forGetter(TraitUpgradeDefinition::conflicts),
            ResourceLocation.CODEC.optionalFieldOf("variant_group").forGetter(TraitUpgradeDefinition::variantGroup),
            Codec.BOOL.optionalFieldOf("rebalance_slots",false).forGetter(TraitUpgradeDefinition::rebalanceSlots),
            SlotKind.CODEC.optionalFieldOf("grants_focused_slot").forGetter(TraitUpgradeDefinition::grantsFocusedSlot),
            SlotKind.CODEC.optionalFieldOf("uses_focused_slot").forGetter(TraitUpgradeDefinition::usesFocusedSlot),
            Codec.BOOL.optionalFieldOf("boost_primary_trait",false).forGetter(TraitUpgradeDefinition::boostPrimaryTrait)
    ).apply(fields, TraitUpgradeDefinition::new)).validate(TraitUpgradeDefinition::validate);

    private DataResult<TraitUpgradeDefinition> validate() {
        if (fortifyPart && (embossPart || maxLevel != 1 || slotsGranted != 0))
            return DataResult.error(() -> "A harvest donor replaces the previous donor at level one and cannot grant slots or emboss");
        if (!fortifyPart && !requirements.donorMaterials().isEmpty())
            return DataResult.error(() -> "A donor material restriction requires harvest fortification");
        if (conflicts.stream().distinct().count() != conflicts.size()) return DataResult.error(() -> "Conflicting upgrade IDs must be unique");
        if (variantGroup.isPresent() && (!installs() || maxLevel != 1 || usesDonorPart() || refill.isPresent()))
            return DataResult.error(() -> "A variant must install a single level without a donor or refill");
        if (variantGroup.isPresent() && !rebalanceSlots && (slotsGranted != 0 || grantsFocusedSlot.isPresent()))
            return DataResult.error(() -> "A variant slot grant requires slot rebalancing");
        if (rebalanceSlots && (variantGroup.isEmpty() || usesFocusedSlot.isPresent()))
            return DataResult.error(() -> "Slot rebalancing requires a variant group and pays with common slots");
        if (grantsFocusedSlot.isPresent() && (usesDonorPart() || usesFocusedSlot.isPresent()))
            return DataResult.error(() -> "A focused slot grant cannot consume a donor part or another focused slot");
        if (slotPayment.requiresFocusedSlot() && (usesFocusedSlot.isEmpty() || slotCost() == 0
                || slotPayment.repeat().filter(cost -> cost == 0).isPresent()))
            return DataResult.error(() -> "A required focused slot needs a slot kind and a positive cost at each level");
        boolean exchange = slotPayment.requiresFocusedSlot() && slotsGranted > 0;
        if (usesFocusedSlot.isPresent() && (slotCost() == 0 || usesDonorPart()
                || !exchange && (traits.isEmpty() || slotsGranted != 0)))
            return DataResult.error(() -> "A focused slot can pay for a trait or an exchange into common slots");
        if (requirements.active() && requirements.all().isEmpty() && requirements.any().isEmpty())
            return DataResult.error(() -> "Active prerequisites require at least one upgrade");
        if (!installs() && refill.isEmpty()) return DataResult.error(() -> "A workshop upgrade must provide an effect");
        return DataResult.success(this);
    }

    public TraitUpgradeDefinition(Map<ResourceLocation,Integer> traits,List<Target> targets,int maxLevel,boolean enabled,
                                  Map<String,Integer> requires,Optional<Refill> refill,int slotCost,int slotsGranted,
                                  boolean embossPart,boolean fortifyPart,List<ResourceLocation> conflicts,Optional<ResourceLocation> variantGroup,
                                  boolean rebalanceSlots,Optional<SlotKind> grantsFocusedSlot,Optional<SlotKind> usesFocusedSlot,boolean boostPrimaryTrait) {
        this(traits,targets,maxLevel,enabled,new Requirements(requires,List.of(),false,List.of(),List.of(),List.of()),refill,
                new SlotPayment(slotCost,Optional.empty()),slotsGranted,embossPart,
                fortifyPart,conflicts,variantGroup,rebalanceSlots,grantsFocusedSlot,usesFocusedSlot,boostPrimaryTrait);
    }

    public TraitUpgradeDefinition(Map<ResourceLocation,Integer> traits,List<Target> targets,int maxLevel,boolean enabled,
                                  Map<String,Integer> requires,Optional<Refill> refill,int slotCost,int slotsGranted,
                                  boolean embossPart,boolean fortifyPart,List<ResourceLocation> conflicts,Optional<ResourceLocation> variantGroup) {
        this(traits,targets,maxLevel,enabled,requires,refill,slotCost,slotsGranted,embossPart,fortifyPart,conflicts,variantGroup,
                false,Optional.empty(),Optional.empty(),false);
    }

    public TraitUpgradeDefinition(Map<ResourceLocation,Integer> traits,List<Target> targets,int maxLevel,boolean enabled,
                                  Map<String,Integer> requires,Optional<Refill> refill,int slotCost,int slotsGranted,
                                  boolean embossPart,boolean fortifyPart,List<ResourceLocation> conflicts) {
        this(traits,targets,maxLevel,enabled,requires,refill,slotCost,slotsGranted,embossPart,fortifyPart,conflicts,Optional.empty());
    }

    public TraitUpgradeDefinition(Map<ResourceLocation,Integer> traits,List<Target> targets,int maxLevel,boolean enabled,
                                  Map<String,Integer> requires,Optional<Refill> refill,int slotCost,int slotsGranted,
                                  boolean embossPart,boolean fortifyPart) {
        this(traits,targets,maxLevel,enabled,requires,refill,slotCost,slotsGranted,embossPart,fortifyPart,List.of());
    }

    public TraitUpgradeDefinition(Map<ResourceLocation,Integer> traits, List<Target> targets, int maxLevel, boolean enabled,
                                  Map<String,Integer> requires, Optional<Refill> refill, int slotCost, int slotsGranted, boolean embossPart) {
        this(traits,targets,maxLevel,enabled,requires,refill,slotCost,slotsGranted,embossPart,false);
    }

    public TraitUpgradeDefinition(Map<ResourceLocation,Integer> traits,List<Target> targets,int maxLevel,boolean enabled,Map<String,Integer> requires) {
        this(traits,targets,maxLevel,enabled,requires,Optional.empty(),1,0,false);
    }

    public TraitUpgradeDefinition(Map<ResourceLocation,Integer> traits,List<Target> targets,int maxLevel,boolean enabled,
                                  Map<String,Integer> requires,Optional<Refill> refill) {
        this(traits,targets,maxLevel,enabled,requires,refill,1,0,false);
    }

    public TraitUpgradeDefinition {
        traits = Map.copyOf(traits);
        targets = List.copyOf(targets);
        conflicts = List.copyOf(conflicts);
    }

    public Map<String,Integer> requires() { return requirements.all(); }

    public int slotCost() { return slotPayment.initial(); }

    int slotCost(int installedLevel) {
        return installedLevel > 0 ? slotPayment.repeat().orElse(slotPayment.initial()) : slotPayment.initial();
    }

    public boolean supports(ToolKind kind) {
        return enabled && targets.stream().anyMatch(target -> target.supports(kind));
    }

    boolean needsGuardTrait(ToolKind kind) {
        return !kind.isShield() && !kind.hasSwordGuard() && targets.contains(Target.GUARD)
                && targets.stream().noneMatch(target -> target != Target.GUARD && target.supports(kind));
    }

    boolean acceptsEquipment(ResourceLocation definition) {
        return requirements.equipment().isEmpty() || definition != null && requirements.equipment().contains(definition);
    }

    public boolean usesDonorPart() { return embossPart || fortifyPart; }

    public boolean installs() {
        return !traits.isEmpty() || slotsGranted > 0 || usesDonorPart() || grantsFocusedSlot.isPresent() || boostPrimaryTrait;
    }

    public enum Target implements StringRepresentable {
        ANY, HANDHELD, HARVEST, MELEE, RANGED, LAUNCHER, BOW, LONGBOW, CROSSBOW, PROJECTILE, ARMOR, DEFENSE,
        HELMET, CHESTPLATE, LEGGINGS, BOOTS, SWEEPING_BLADE, AREA_TOOL, AREA_PLANE, SMALL_AXE, SHEARS, GUARD, SHIELD, BLOCKING_TOOL, COATABLE, TOOL;

        boolean supports(ToolKind kind) {
            boolean handheld = !kind.isPlateArmor() && !kind.isShield() && !kind.isRanged();
            return switch (this) {
                case ANY -> true;
                case TOOL -> !kind.isPlateArmor();
                case HANDHELD -> handheld;
                case HARVEST -> handheld && !kind.isMeleeWeapon();
                case MELEE -> kind.isMeleeWeapon();
                case RANGED -> kind.isRanged();
                case LAUNCHER -> kind.isLauncher();
                case BOW -> kind == ToolKind.SHORTBOW || kind == ToolKind.LONGBOW;
                case LONGBOW -> kind == ToolKind.LONGBOW;
                case CROSSBOW -> kind == ToolKind.CROSSBOW;
                case PROJECTILE -> kind.hasReserve() || kind == ToolKind.DAGGER;
                case ARMOR -> kind.isPlateArmor();
                case DEFENSE -> kind.isPlateArmor() || kind.isShield();
                case HELMET -> kind == ToolKind.PLATE_HELMET;
                case CHESTPLATE -> kind == ToolKind.PLATE_CHESTPLATE;
                case LEGGINGS -> kind == ToolKind.PLATE_LEGGINGS;
                case BOOTS -> kind == ToolKind.PLATE_BOOTS;
                case SWEEPING_BLADE -> kind == ToolKind.BROADSWORD || kind == ToolKind.CUTLASS;
                case AREA_TOOL -> kind.hasAreaMining();
                case AREA_PLANE -> kind.hasPlanarMining();
                case SMALL_AXE -> kind.isSmallAxe();
                case SHEARS -> kind == ToolKind.SHEARS;
                case GUARD -> kind.isShield() || kind.hasSwordGuard() || kind.canAddBlocking() || kind.isMeleeWeapon();
                case SHIELD -> kind.isShield();
                case BLOCKING_TOOL -> kind.canAddBlocking();
                case COATABLE -> !kind.hasReserve();
            };
        }

        @Override public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }
    }
}

