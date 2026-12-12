package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import dev.forgebound.equipment.ToolPartDefinition.Role;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.stream.Stream;

public enum ToolKind {
    PICKAXE("pickaxe", 1, 1, Role.HEAD, Role.HANDLE, Role.BINDING),
    SHOVEL("shovel", 1, 1, Role.HEAD, Role.HANDLE),
    HAMMER("hammer", 4.5, 4.5, Role.HEAD, Role.TOUGH_HANDLE, Role.PLATE, Role.PLATE),
    EXCAVATOR("excavator", 2.75, 4, Role.HEAD, Role.TOUGH_HANDLE, Role.PLATE, Role.TOUGH_BINDING),
    LUMBER_AXE("lumberaxe", 2.5, 4, Role.HEAD, Role.TOUGH_HANDLE, Role.PLATE, Role.TOUGH_BINDING),
    SCYTHE("scythe", 3, 4, Role.HEAD, Role.TOUGH_HANDLE, Role.TOUGH_BINDING, Role.TOUGH_HANDLE),
    HATCHET("hatchet", 1, 1, Role.HEAD, Role.HANDLE),
    HOE("hoe", 1, 1, Role.HEAD, Role.HANDLE),
    MATTOCK("mattock", 1, 1, Role.HEAD, Role.HANDLE, Role.HEAD),
    SHEARS("shears", 1, 1, Role.HEAD, Role.HEAD),
    BROADSWORD("broadsword", 1.2, 1.2F, Role.HEAD, Role.HANDLE, Role.BINDING),
    LONGSWORD("longsword", 1, 1, Role.HEAD, Role.HANDLE, Role.BINDING),
    RAPIER("rapier", 0.7, 0.7F, Role.HEAD, Role.HANDLE, Role.BINDING),
    CLEAVER("cleaver", 2.5, 4, Role.HEAD, Role.TOUGH_HANDLE, Role.PLATE, Role.TOUGH_HANDLE),
    BATTLEAXE("battleaxe", 2.5, 4, Role.HEAD, Role.TOUGH_HANDLE, Role.HEAD, Role.TOUGH_BINDING),
    DAGGER("dagger", 1, 1, Role.HEAD, Role.HANDLE, Role.BINDING),
    SPEAR("spear", 1, 1, Role.HEAD, Role.HANDLE, Role.LIMB, Role.GRIP),
    WARHAMMER("warhammer", 4, 4, Role.HEAD, Role.TOUGH_HANDLE, Role.PLATE, Role.PLATE),
    SHORTBOW("shortbow", 1, 1, Role.HEAD, Role.STRING, Role.HEAD),
    LONGBOW("longbow", 1, 1, Role.HEAD, Role.STRING, Role.HEAD, Role.PLATE),
    CROSSBOW("crossbow", 1, 1, Role.HEAD, Role.HANDLE, Role.STRING, Role.TOUGH_BINDING),
    SHURIKEN("shuriken", 1, 1, Role.HEAD, Role.HEAD, Role.HEAD, Role.HEAD),
    JAVELIN("javelin", 0.1, 0.1F, Role.HEAD, Role.TOUGH_HANDLE, Role.TOUGH_HANDLE),
    ARROW("arrow", 1, 1, Role.HEAD, Role.HANDLE, Role.FLETCHING),
    BOLT("bolt", 1, 1, Role.HEAD, Role.FLETCHING),
    PLATE_HELMET("plate_helmet", 1, 1, Role.HEAD, Role.HANDLE),
    PLATE_CHESTPLATE("plate_chestplate", 1, 1, Role.HEAD, Role.HANDLE),
    PLATE_LEGGINGS("plate_leggings", 1, 1, Role.HEAD, Role.HANDLE),
    PLATE_BOOTS("plate_boots", 1, 1, Role.HEAD, Role.HANDLE),
    TRAVELERS_SHIELD("travelers_shield", 1, 1, Role.HEAD, Role.HANDLE),
    PLATE_SHIELD("plate_shield", 1, 1, Role.HEAD, Role.HANDLE),
    BATTLESIGN("battlesign", 1, 1, Role.HEAD, Role.HANDLE),
    CUTLASS("cutlass", 1, 1, Role.HEAD, Role.HANDLE, Role.BINDING),
    FRYING_PAN("frying_pan", 1, 1, Role.HEAD, Role.HANDLE),
    CHISEL("chisel", 1, 1, Role.HEAD, Role.HANDLE),
    THROWING_KNIFE("throwing_knife", 1, 1, Role.HEAD, Role.HANDLE);

    // Keep the relative order of the original tool station and forge registrations.
    private static final List<ToolKind> STATION_KINDS = List.of(
            PICKAXE, SHOVEL, HATCHET, MATTOCK, HOE, SHEARS,
            BROADSWORD, LONGSWORD, RAPIER, DAGGER, CUTLASS, FRYING_PAN, BATTLESIGN, CHISEL,
            SHORTBOW, ARROW, THROWING_KNIFE, JAVELIN,
            PLATE_HELMET, PLATE_CHESTPLATE, PLATE_LEGGINGS, PLATE_BOOTS, TRAVELERS_SHIELD);
    private static final List<ToolKind> FORGE_KINDS = List.of(
            HAMMER, LUMBER_AXE, EXCAVATOR, SCYTHE, CLEAVER, BATTLEAXE, SPEAR, WARHAMMER,
            LONGBOW, CROSSBOW, BOLT, SHURIKEN, PLATE_SHIELD);
    private static final List<ToolKind> STATION_ORDER = Stream.concat(STATION_KINDS.stream(), FORGE_KINDS.stream()).toList();
    private static final List<ToolKind> FORGE_ORDER = Stream.concat(FORGE_KINDS.stream(), STATION_KINDS.stream()).toList();
    private static final java.util.Map<ResourceLocation,ToolKind> BY_ID = Stream.of(values())
            .collect(java.util.stream.Collectors.toUnmodifiableMap(ToolKind::typeId,kind -> kind));

    static List<ToolKind> stationOrder(boolean forge) { return forge ? FORGE_ORDER : STATION_ORDER; }

    private final ResourceLocation id;
    private final double durabilityFactor;
    private final double repairCost;
    private final List<Role> roles;

    ToolKind(String name, double durabilityFactor, double repairCost, Role... roles) {
        id = ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, name);
        this.durabilityFactor = durabilityFactor;
        this.repairCost = repairCost;
        this.roles = List.of(roles);
    }

    public boolean requiresBinding() {
        return this == PICKAXE || usesGuard();
    }

    public boolean requiresForge() {
        return roles.size() == 4 || this == BOLT || this == PLATE_SHIELD;
    }

    public List<Role> roles() {
        return roles;
    }

    public ResourceLocation typeId() { return id; }

    public Component displayName() {
        return Component.translatable("tool.forgebound.shape." + id.getPath());
    }

    public int secondaryHeadSlot() {
        return switch (this) {
            case MATTOCK, BATTLEAXE -> 2;
            case SHEARS -> 1;
            default -> -1;
        };
    }

    public boolean usesGuard() {
        return this == BROADSWORD || this == LONGSWORD || this == RAPIER || this == DAGGER || this == CUTLASS;
    }

    public boolean isMeleeWeapon() {
        return usesGuard() || this == CLEAVER || this == BATTLEAXE || this == SPEAR || this == WARHAMMER
                || this == BATTLESIGN || this == FRYING_PAN;
    }

    boolean hasSwordGuard() {
        return switch (this) {
            case BROADSWORD, CUTLASS, CLEAVER, FRYING_PAN, BATTLESIGN, SCYTHE -> true;
            default -> false;
        };
    }

    boolean canAddBlocking() {
        if (isRanged() || isPlateArmor() || isShield() || hasSwordGuard()) return false;
        return switch (this) {
            case LONGSWORD, RAPIER, DAGGER, BATTLEAXE, CHISEL -> false;
            default -> true;
        };
    }

    boolean hasClassicBladeMining() {
        return hasSwordGuard() || this == LONGSWORD || this == RAPIER || this == DAGGER;
    }

    public boolean isPlateArmor() {
        return this == PLATE_HELMET || this == PLATE_CHESTPLATE || this == PLATE_LEGGINGS || this == PLATE_BOOTS;
    }

    public boolean isShield() {
        return this == TRAVELERS_SHIELD || this == PLATE_SHIELD;
    }

    public boolean isRanged() {
        return switch (this) {
            case SHORTBOW, LONGBOW, CROSSBOW, SHURIKEN, JAVELIN, ARROW, BOLT, THROWING_KNIFE -> true;
            default -> false;
        };
    }

    boolean isLauncher() {
        return this == SHORTBOW || this == LONGBOW || this == CROSSBOW;
    }

    public boolean hasReserve() {
        return this == ARROW || this == BOLT || this == SHURIKEN || this == JAVELIN || this == THROWING_KNIFE;
    }

    boolean isThrownReserve() { return this == SHURIKEN || this == JAVELIN || this == THROWING_KNIFE; }

    public boolean usesPotionCoating() {
        return this == ARROW || this == BOLT;
    }

    int durabilityPerRound() { return this == JAVELIN ? 5 : 10; }

    boolean hasAreaMining() {
        return hasPlanarMining() || this == LUMBER_AXE || this == SCYTHE || this == BATTLEAXE;
    }

    boolean hasPlanarMining() { return this == HAMMER || this == EXCAVATOR; }

    boolean isSmallAxe() { return this == HATCHET || this == MATTOCK; }

    boolean hasDedicatedHead() {
        return switch (this) {
            case HATCHET, HOE, MATTOCK, SHEARS, CHISEL -> true;
            default -> isMeleeWeapon() || isRanged() || isPlateArmor() || isShield();
        };
    }

    double durabilityFactor() {
        return durabilityFactor;
    }

    double repairCost() {
        return repairCost;
    }

    float miningSpeedFactor() {
        return switch (this) {
            case HAMMER, EXCAVATOR, LUMBER_AXE, WARHAMMER -> 0.4F;
            default -> 1.0F;
        };
    }

    @Nullable
    static ToolKind byType(ResourceLocation id) {
        return id == null ? null : BY_ID.get(id);
    }

    @Nullable
    static ToolKind byNetworkId(int id) {
        return switch (id) {
            case 0 -> PICKAXE;
            case 1 -> SHOVEL;
            case 2 -> HAMMER;
            case 3 -> EXCAVATOR;
            case 4 -> LUMBER_AXE;
            case 5 -> SCYTHE;
            case 6 -> HATCHET;
            case 7 -> HOE;
            case 8 -> MATTOCK;
            case 9 -> SHEARS;
            case 10 -> BROADSWORD;
            case 11 -> LONGSWORD;
            case 12 -> RAPIER;
            case 13 -> CLEAVER;
            case 14 -> BATTLEAXE;
            case 15 -> DAGGER;
            case 16 -> SPEAR;
            case 17 -> WARHAMMER;
            case 18 -> SHORTBOW;
            case 19 -> LONGBOW;
            case 20 -> CROSSBOW;
            case 21 -> SHURIKEN;
            case 22 -> JAVELIN;
            case 23 -> ARROW;
            case 24 -> BOLT;
            case 25 -> PLATE_HELMET;
            case 26 -> PLATE_CHESTPLATE;
            case 27 -> PLATE_LEGGINGS;
            case 28 -> PLATE_BOOTS;
            case 29 -> TRAVELERS_SHIELD;
            case 30 -> PLATE_SHIELD;
            case 31 -> BATTLESIGN;
            case 32 -> CUTLASS;
            case 33 -> FRYING_PAN;
            case 34 -> CHISEL;
            case 35 -> THROWING_KNIFE;
            default -> null;
        };
    }
}
