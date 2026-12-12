package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.material.MaterialTraits;
import io.netty.buffer.ByteBuf;
import io.netty.handler.codec.DecoderException;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ArrowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.item.component.ItemContainerContents;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;

/** Equipment-owned inventories with stable addresses across reloads and part replacement. */
final class GearStorage {
    enum Section {
        BULK(0,9), TRICK(9,9), POCKETS(18,36), SLEEVES(54,9), BELT(63,9), STRAP(72,4), TOOL_POUCH(76,9),
        HELMET_MAP(85,3), HELMET_DISPLAY(88,3), SMELTING_INPUT(91,1), SMELTING_OUTPUT(92,1), SLIME(93,3);
        final int start;
        final int maximum;
        Section(int start,int maximum) { this.start = start; this.maximum = maximum; }
    }

    record Limits(int bulk,int trick,int pockets,int sleeves,int belt,int strap,int toolPouch,int crafting,int maps,int display,int smeltingUses,int slime) {
        static final Limits NONE = new Limits(0,0,0,0,0,0,0,0,0,0,0,0);
        static final Codec<Limits> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.intRange(0,9).fieldOf("bulk").forGetter(Limits::bulk),
                Codec.intRange(0,9).fieldOf("trick").forGetter(Limits::trick),
                Codec.intRange(0,36).fieldOf("pockets").forGetter(Limits::pockets),
                Codec.intRange(0,9).optionalFieldOf("sleeves",0).forGetter(Limits::sleeves),
                Codec.intRange(0,9).optionalFieldOf("belt",0).forGetter(Limits::belt),
                Codec.intRange(0,4).optionalFieldOf("strap",0).forGetter(Limits::strap),
                Codec.intRange(0,9).optionalFieldOf("tool_pouch",0).forGetter(Limits::toolPouch),
                Codec.intRange(0,3).optionalFieldOf("crafting",0).forGetter(Limits::crafting),
                Codec.intRange(0,3).optionalFieldOf("maps",0).forGetter(Limits::maps),
                Codec.intRange(0,3).optionalFieldOf("display",0).forGetter(Limits::display),
                Codec.intRange(0,64).optionalFieldOf("smelting_uses",0).forGetter(Limits::smeltingUses),
                Codec.intRange(0,3).optionalFieldOf("slime",0).forGetter(Limits::slime)
        ).apply(fields,Limits::new));

        int capacity(Section section) {
            return switch (section) {
                case BULK -> bulk;
                case TRICK -> trick;
                case POCKETS -> pockets;
                case SLEEVES -> sleeves;
                case BELT -> belt;
                case STRAP -> strap;
                case TOOL_POUCH -> toolPouch;
                case HELMET_MAP -> maps;
                case HELMET_DISPLAY -> display;
                case SMELTING_INPUT, SMELTING_OUTPUT -> smeltingUses > 0 ? 1 : 0;
                case SLIME -> slime;
            };
        }

        boolean hasStorage() { return bulk + trick + pockets + sleeves + belt + strap + toolPouch + maps + display + smeltingUses + slime > 0; }
    }

    record Cell(Section section,int index,boolean enabled) {
        int address() { return section.start + index; }

        int maxStack(ItemStack stack) {
            return switch (section) {
                case TRICK, SLIME -> Math.min(32,stack.getMaxStackSize());
                case SLEEVES -> Math.min(16,stack.getMaxStackSize());
                default -> stack.getMaxStackSize();
            };
        }

        boolean accepts(ItemStack stack) {
            if (!enabled) return false;
            return switch (section) {
                case BULK -> stack.getItem() instanceof ArrowItem || EquipmentContent.gearKind(stack) == ToolKind.ARROW;
                case TRICK -> stack.is(Items.TIPPED_ARROW);
                case SLEEVES -> stack.is(THROWABLES);
                case HELMET_MAP -> stack.getItem() instanceof MapItem && stack.has(DataComponents.MAP_ID);
                case SMELTING_OUTPUT -> false;
                case POCKETS, BELT, STRAP, TOOL_POUCH, HELMET_DISPLAY, SMELTING_INPUT, SLIME -> allowsLooseItem(stack);
            };
        }
    }

    record StoredRound(int address,ItemStack stack) {}
    private static final TagKey<net.minecraft.world.item.Item> THROWABLES =
            TagKey.create(Registries.ITEM,EquipmentContent.id("sleeve_throwables"));

    private static boolean allowsLooseItem(ItemStack stack) {
        return stack.getItem().canFitInsideContainerItems() && !active(stack)
                && !stack.has(DataComponents.CONTAINER) && !stack.has(DataComponents.BUNDLE_CONTENTS)
                && !stack.has(DataComponents.BLOCK_ENTITY_DATA);
    }

    private GearStorage() {}

    static boolean refresh(ItemStack tool, MaterialTraits rules,Map<ResourceLocation,Integer> active) {
        int[] capacities = new int[Section.values().length];
        int crafting = 0;
        int smelting = 0;
        for (var entry : active.entrySet()) {
            var action = rules.action(entry.getKey()).orElse(null);
            if (action == null) continue;
            Section section = switch (action.kind()) {
                case BULK_QUIVER -> Section.BULK;
                case TRICK_QUIVER -> Section.TRICK;
                case EQUIPMENT_POCKETS -> Section.POCKETS;
                case SLEEVES -> Section.SLEEVES;
                case TOOL_BELT -> Section.BELT;
                case SHIELD_STRAP -> Section.STRAP;
                case TOOL_POUCH -> Section.TOOL_POUCH;
                case HELMET_MAP -> Section.HELMET_MAP;
                case HELMET_DISPLAY -> Section.HELMET_DISPLAY;
                case SLIME_MAGAZINE -> Section.SLIME;
                default -> null;
            };
            if (section != null) capacities[section.ordinal()] = Math.min(section.maximum,
                    capacities[section.ordinal()] + (int)action.equippedAmount(entry.getValue()));
            if (action.kind() == dev.forgebound.material.TraitAction.Kind.PORTABLE_CRAFTING)
                crafting = Math.max(crafting,(int)action.amount());
            if (action.kind() == dev.forgebound.material.TraitAction.Kind.GEAR_SMELTING) {
                int uses = (int)action.amount();
                smelting = smelting == 0 ? uses : Math.min(smelting,uses);
            }
        }
        var next = new Limits(capacities[Section.BULK.ordinal()],capacities[Section.TRICK.ordinal()],capacities[Section.POCKETS.ordinal()],
                capacities[Section.SLEEVES.ordinal()],capacities[Section.BELT.ordinal()],capacities[Section.STRAP.ordinal()],
                capacities[Section.TOOL_POUCH.ordinal()],crafting,
                capacities[Section.HELMET_MAP.ordinal()],capacities[Section.HELMET_DISPLAY.ordinal()],smelting,capacities[Section.SLIME.ordinal()]);
        if (next.equals(limits(tool))) return false;
        if (next.equals(Limits.NONE)) tool.remove(EquipmentContent.STORAGE_LIMITS.get());
        else tool.set(EquipmentContent.STORAGE_LIMITS.get(),next);
        return true;
    }

    static Limits limits(ItemStack tool) { return tool.getOrDefault(EquipmentContent.STORAGE_LIMITS.get(),Limits.NONE); }

    static boolean active(ItemStack tool) { return limits(tool).hasStorage() || tool.has(EquipmentContent.STORED_ITEMS.get()); }

    static boolean hasHeldStorage(ItemStack tool) {
        return limits(tool).toolPouch() > 0 || limits(tool).smeltingUses() > 0 || limits(tool).slime() > 0
                || contents(tool).getSlots() > 0;
    }

    static ItemContainerContents contents(ItemStack tool) {
        return tool.getOrDefault(EquipmentContent.STORED_ITEMS.get(),ItemContainerContents.EMPTY);
    }

    static ItemStack get(ItemStack tool,int address) {
        var current = contents(tool);
        return address >= 0 && address < current.getSlots() ? current.getStackInSlot(address) : ItemStack.EMPTY;
    }

    static void store(ItemStack tool,List<Cell> cells,List<ItemStack> stacks) {
        var current = contents(tool);
        var next = new ArrayList<ItemStack>();
        int size = Math.max(Section.SLIME.start + Section.SLIME.maximum,current.getSlots());
        for (int index = 0; index < size; index++)
            next.add(index < current.getSlots() ? current.getStackInSlot(index) : ItemStack.EMPTY);
        for (int index = 0; index < cells.size(); index++) next.set(cells.get(index).address(),stacks.get(index).copy());
        write(tool,ItemContainerContents.fromItems(next));
    }

    private static void write(ItemStack tool,ItemContainerContents next) {
        if (next.getSlots() == 0) tool.remove(EquipmentContent.STORED_ITEMS.get());
        else if (!next.equals(contents(tool))) tool.set(EquipmentContent.STORED_ITEMS.get(),next);
    }

    static boolean replace(ItemStack tool,int address,ItemStack expected,ItemStack replacement) {
        if (!ItemStack.matches(get(tool,address),expected)) return false;
        for (var section : Section.values()) {
            if (address >= section.start && address < section.start + section.maximum) {
                store(tool,List.of(new Cell(section,address - section.start,false)),List.of(replacement));
                return true;
            }
        }
        return false;
    }

    static List<Cell> displayCells(ItemStack tool) {
        var limits = limits(tool);
        var cells = new ArrayList<Cell>();
        for (var section : Section.values()) {
            int active = limits.capacity(section);
            int visible = active;
            for (int slot = active; slot < section.maximum; slot++) {
                if (!get(tool,section.start+slot).isEmpty()) visible = slot + 1;
            }
            for (int slot = 0; slot < visible; slot++) cells.add(new Cell(section,slot,slot < active));
        }
        if (cells.size() <= 54) return List.copyOf(cells);
        // Old inventories can span more sections than a vanilla chest can show at once.
        var occupied = new ArrayList<Cell>();
        var empty = new ArrayList<Cell>();
        for (var cell : cells) {
            (get(tool,cell.address()).isEmpty() ? empty : occupied).add(cell);
        }
        occupied.addAll(empty);
        return List.copyOf(occupied.subList(0,54));
    }

    @Nullable
    static StoredRound trickArrow(ItemStack tool) {
        int selected = tool.getOrDefault(EquipmentContent.QUIVER_SELECTION.get(),0);
        if (selected >= limits(tool).trick()) return null;
        int address = Section.TRICK.start + selected;
        var stack = get(tool,address);
        return !stack.isEmpty() && stack.is(Items.TIPPED_ARROW) ? new StoredRound(address,stack) : null;
    }

    @Nullable
    static StoredRound bulkArrow(ItemStack tool,Predicate<ItemStack> filter) {
        int capacity = limits(tool).bulk();
        for (int slot = 0; slot < capacity; slot++) {
            int address = Section.BULK.start + slot;
            var stack = get(tool,address);
            if (!stack.isEmpty() && filter.test(stack)) return new StoredRound(address,stack);
        }
        return null;
    }

    static boolean triesUse(Player player,InteractionHand hand) {
        var tool = player.getItemInHand(hand);
        if (!player.isShiftKeyDown() || !active(tool)) return false;
        if (player instanceof ServerPlayer server) open(server,weapon -> weapon.getItemInHand(hand));
        return true;
    }

    static boolean open(ServerPlayer player,Function<Player,ItemStack> anchor) {
        if (!canInteract(player)) return false;
        var tool = anchor.apply(player);
        EquipmentTraitStats.refresh(player.serverLevel(),tool);
        var cells = displayCells(tool);
        if (cells.isEmpty()) return false;
        player.stopUsingItem();
        return player.openMenu(new SimpleMenuProvider((id,inventory,user) -> new GearStorageMenu(id,inventory,anchor,tool,cells),
                Component.translatable("container.forgebound.gear_storage",tool.getHoverName()))).isPresent();
    }

    static boolean canInteract(Player player) {
        return player.isAlive() && !player.isSpectator() && player.containerMenu == player.inventoryMenu
                && player.inventoryMenu.getCarried().isEmpty();
    }

    enum Action { ACCESS, CYCLE, OPEN_LEGS, OPEN_CHEST, SWAP_BELT, SWAP_STRAP, THROW_SLEEVE, TOGGLE_GOGGLES, FIRE_CROSSBOW,
        DRINK_HELMET, HELD_ACCESS, OPEN_HEAD, CYCLE_HEAD_MAP, OFFHAND_STRIKE, THROW_HELD, CYCLE_SLIME }

    record Input(Action action) implements CustomPacketPayload {
        static final Type<Input> TYPE = new Type<>(EquipmentContent.id("quiver_input"));
        static final StreamCodec<ByteBuf,Input> CODEC = ByteBufCodecs.VAR_INT.map(Input::decode,payload -> payload.action.ordinal());
        private static Input decode(int id) {
            var actions = Action.values();
            if (id < 0 || id >= actions.length) throw new DecoderException("Invalid equipment storage action");
            return new Input(actions[id]);
        }
        @Override public Type<Input> type() { return TYPE; }
    }

    static void registerPackets(RegisterPayloadHandlersEvent event) {
        event.registrar("1").playToServer(Input.TYPE,Input.CODEC,(input,context) -> {
            if (context.player() instanceof ServerPlayer player) handleInput(player,input.action());
        });
        OffhandCooldown.register(event);
    }

    static boolean handleInput(ServerPlayer player,Action action) {
        return switch (action) {
            case ACCESS, CYCLE -> handleAttack(player,action);
            case TOGGLE_GOGGLES -> EquipmentStatusEffects.toggleGoggles(player);
            case FIRE_CROSSBOW -> RangedUse.leftFire(player);
            case DRINK_HELMET -> EquipmentFluidEffects.helmetInteraction(player);
            case HELD_ACCESS -> heldAccess(player);
            case OPEN_HEAD -> EquipmentContent.gearKind(player.getItemBySlot(EquipmentSlot.HEAD)) == ToolKind.PLATE_HELMET
                    && open(player,wearer -> wearer.getItemBySlot(EquipmentSlot.HEAD));
            case CYCLE_HEAD_MAP -> HelmetFeatures.cycleMap(player);
            case OFFHAND_STRIKE -> {
                boolean accepted = HandheldCombat.strikeOffhand(player);
                OffhandCooldown.publish(player);
                yield accepted;
            }
            case THROW_HELD -> HandheldCombat.throwHeld(player);
            case CYCLE_SLIME -> SlimeShots.cycle(player);
            default -> ArmorStorageActions.handle(player,action);
        };
    }

    private static boolean heldAccess(ServerPlayer player) {
        if (!canInteract(player)) return false;
        var held = player.getMainHandItem();
        EquipmentTraitStats.refresh(player.serverLevel(),held);
        int width = limits(held).crafting();
        if (width >= 2 && (!player.isShiftKeyDown() || !hasHeldStorage(held)) && PortableCrafting.open(player,held,width))
            return true;
        return hasHeldStorage(held) && open(player,Player::getMainHandItem);
    }

    static boolean handleAttack(ServerPlayer player,Action action) {
        if (!canInteract(player)) return false;
        var tool = player.getMainHandItem();
        var kind = EquipmentContent.gearKind(tool);
        if (kind != ToolKind.SHORTBOW && kind != ToolKind.LONGBOW) return false;
        EquipmentTraitStats.refresh(player.serverLevel(),tool);
        if (action == Action.ACCESS) return open(player,Player::getMainHandItem);
        int count = limits(tool).trick();
        if (count == 0) return false;
        int current = tool.getOrDefault(EquipmentContent.QUIVER_SELECTION.get(),0);
        for (int offset = 1; offset <= count; offset++) {
            int next = Math.floorMod(current+offset,count);
            var stack = get(tool,Section.TRICK.start + next);
            if (!stack.is(Items.TIPPED_ARROW)) continue;
            tool.set(EquipmentContent.QUIVER_SELECTION.get(),next);
            player.getInventory().setChanged();
            player.displayClientMessage(Component.translatable("tooltip.forgebound.quiver_selected",next+1,stack.getHoverName()),true);
            return true;
        }
        player.displayClientMessage(Component.translatable("tooltip.forgebound.quiver_empty"),true);
        return true;
    }
}
