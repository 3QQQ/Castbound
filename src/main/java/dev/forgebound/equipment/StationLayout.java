package dev.forgebound.equipment;

/**
 * Positions adapted from the upstream tinker_station and pickaxe station_layouts.
 * Copyright (c) 2022 SlimeKnights, MIT. See META-INF/licenses/tinkers-construct.txt.
 */
enum StationLayout {
    ASSEMBLE(new Position(53, 22), new Position(15, 60), new Position(33, 42)),
    SWAP(new Position(53, 41), new Position(11, 41), new Position(31, 30)),
    REPAIR(new Position(53, 41), new Position(11, 41), new Position(31, 30));

    record Position(int x, int y) {}

    private static final Position HIDDEN = new Position(-999, -999);
    // Tinkers' Construct 1 ToolStationGui's two-part layout, inset by the one-pixel slot frame.
    private static final Position SHOVEL_HEAD = new Position(57, 29);
    private static final Position SHOVEL_HANDLE = new Position(57, 47);
    private static final Position SHOVEL_EXTRA = new Position(15, 38);
    private static final Position PLATING = new Position(33, 29);
    private static final Position MAILLE = new Position(33, 53);
    private static final Position[] MATTOCK = positions(38, 28, 47, 46, 56, 28);
    private static final Position[] SHEARS = positions(38, 28, 56, 28);
    private static final Position[] SWORD = positions(56, 19, 56, 55, 56, 37);
    // ToolForgeGui cases 6, 5 and 0, with the one-pixel inset for each item.
    private static final Position[] HAMMER = positions(38, 28, 38, 46, 20, 28, 56, 28);
    private static final Position[] EXCAVATOR = positions(38, 19, 47, 55, 56, 19, 47, 37);
    private static final Position[] SCYTHE = positions(47, 19, 38, 37, 56, 37, 47, 55);
    private static final Position[] CROSSBOW = positions(38, 37, 56, 37, 47, 55, 47, 19);
    private static final Position[] LONG_BOW = positions(56, 19, 56, 55, 56, 37, 14, 37);
    private static final Position[] SHURIKEN = SCYTHE;
    private static final Position[] SHAFT = SWORD;
    private static final Position[] BOLT = positions(56, 19, 56, 55);
    private static final Position[] FORGE_SERVICE = positions(56, 37, 38, 28, 38, 46, 14, 37);

    private final Position base;
    private final Position part;
    private final Position binding;

    StationLayout(Position base, Position part, Position binding) {
        this.base = base;
        this.part = part;
        this.binding = binding;
    }

    static StationLayout byId(int id) {
        return switch (id) {
            case 0 -> ASSEMBLE;
            case 1 -> SWAP;
            case 2 -> REPAIR;
            default -> null;
        };
    }

    void moveInputs(AssemblyMenu menu) {
        var payments = menu.maintenancePayments();
        if (this == REPAIR) {
            move(menu, AssemblyMenu.BASE_SLOT, maintenancePosition(AssemblyMenu.MODIFIER_EQUIPMENT_CELL));
            for (int index = 0; index < payments.size(); index++) {
                move(menu, payments.get(index).index, maintenancePosition(AssemblyMenu.modifierMaterialCell(index)));
            }
            return;
        }
        for (var slot : payments) {
            if (slot.index > AssemblyMenu.RESULT_SLOT) move(menu, slot.index, HIDDEN);
        }
        var kind = menu.assemblyKind();
        if (this == ASSEMBLE) {
            var pattern = assemblyPattern(kind,menu.forge(),menu.hasSelectedKind());
            if (pattern != null) {
                for (int index = 0; index <= AssemblyMenu.EXTRA_SLOT; index++) {
                    move(menu,index,index < pattern.length ? pattern[index] : HIDDEN);
                }
                return;
            }
        }
        if (menu.forge() && kind.requiresForge()) {
            for (int index = 0; index < FORGE_SERVICE.length; index++) {
                move(menu, index, this == SWAP && index == AssemblyMenu.BINDING_SLOT && !menu.getSlot(index).hasItem()
                        ? HIDDEN : FORGE_SERVICE[index]);
            }
            return;
        }
        boolean twoPart = this == ASSEMBLE && twoPart(kind);
        move(menu, AssemblyMenu.BASE_SLOT, twoPart ? SHOVEL_HEAD : base);
        move(menu, AssemblyMenu.PART_SLOT, twoPart ? SHOVEL_HANDLE : part);
        Position extra = twoPart ? SHOVEL_EXTRA : binding;
        move(menu, AssemblyMenu.BINDING_SLOT, showsSecondInput(menu) ? extra : HIDDEN);
        move(menu, AssemblyMenu.EXTRA_SLOT, menu.getSlot(AssemblyMenu.EXTRA_SLOT).hasItem() ? SHOVEL_EXTRA : HIDDEN);
    }

    private static Position maintenancePosition(int cell) {
        return new Position(16 + cell % 3 * 18, 20 + cell / 3 * 18);
    }

    static Position assemblyPosition(ToolKind kind,int index) {
        var pattern = assemblyPattern(kind,kind.requiresForge(),true);
        if (pattern != null) return pattern[index];
        if (twoPart(kind)) return index == 0 ? SHOVEL_HEAD : SHOVEL_HANDLE;
        return switch (index) {
            case 0 -> ASSEMBLE.base;
            case 1 -> ASSEMBLE.part;
            default -> ASSEMBLE.binding;
        };
    }

    private static Position[] assemblyPattern(ToolKind kind,boolean forge,boolean selected) {
        if (kind.isPlateArmor()) return new Position[]{PLATING,MAILLE};
        if (kind.isShield() || kind == ToolKind.BATTLESIGN) return new Position[]{SHOVEL_HEAD,SHOVEL_HANDLE};
        if (kind.isRanged()) return switch (kind) {
            case SHORTBOW -> forge && !selected ? LONG_BOW : SWORD;
            case LONGBOW -> LONG_BOW;
            case CROSSBOW -> CROSSBOW;
            case SHURIKEN -> SHURIKEN;
            case BOLT, THROWING_KNIFE -> BOLT;
            default -> SHAFT;
        };
        if (forge && kind.requiresForge()) return switch (kind) {
            case HAMMER, WARHAMMER -> HAMMER;
            case EXCAVATOR, LUMBER_AXE, CLEAVER, BATTLEAXE -> EXCAVATOR;
            case SCYTHE, SPEAR -> SCYTHE;
            default -> FORGE_SERVICE;
        };
        if (kind == ToolKind.MATTOCK) return MATTOCK;
        if (kind == ToolKind.SHEARS) return SHEARS;
        return kind.usesGuard() ? SWORD : null;
    }

    private static boolean twoPart(ToolKind kind) {
        return kind == ToolKind.SHOVEL || kind == ToolKind.HATCHET || kind == ToolKind.HOE || kind == ToolKind.CHISEL || kind == ToolKind.FRYING_PAN;
    }

    private static Position[] positions(int... coordinates) {
        var positions = new Position[coordinates.length / 2];
        for (int index = 0; index < positions.length; index++) {
            positions[index] = new Position(coordinates[index * 2] + 1, coordinates[index * 2 + 1] + 1);
        }
        return positions;
    }

    boolean showsSecondInput(AssemblyMenu menu) {
        var kind = menu.assemblyKind();
        return this == REPAIR || this == ASSEMBLE && (kind.requiresBinding()
                || kind == ToolKind.HATCHET && !menu.hasSelectedKind() || kind == ToolKind.MATTOCK)
                || menu.getSlot(AssemblyMenu.BINDING_SLOT).hasItem();
    }

    private static void move(AssemblyMenu menu, int index, Position position) {
        var slot = menu.getSlot(index);
        slot.x = position.x();
        slot.y = position.y();
    }
}
