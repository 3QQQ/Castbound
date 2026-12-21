package dev.forgebound.verification;

import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.ToolKind;
import dev.forgebound.processing.MachineWork;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.templates.FluidTank;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.ItemStackHandler;

import java.util.List;
import java.util.Map;
import java.util.Objects;

import static dev.forgebound.verification.ReleaseChecks.check;
import static dev.forgebound.verification.WorldChecks.id;
import static dev.forgebound.verification.WorldChecks.item;
import static net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE;

/** Public interfaces only. The exact same check JAR runs with each optional module absent or present. */
final class ExtensionChecks {
    private final WorldChecks w;
    private final ServerLevel level;
    private final ServerPlayer player;
    private final BlockPos point;

    ExtensionChecks(WorldChecks world) {
        w = world;
        level = w.level;
        player = w.player;
        point = w.bench.south(5);
    }

    void run() throws Exception {
        w.place(w.forge, "forgebound:tool_forge");
        if (!w.result.get("core").equals("0.1.0")) {
            casting(false);
            casting(true);
            w.result.put("cast_output", "table, basin, removal");
        }
        if (loaded("progression")) training();
        if (loaded("arsenal")) discipline();
        if (loaded("metallurgy")) ovens();
        if (loaded("engineering")) automation();
        if (loaded("integration")) cell();
        if (loaded("arcana")) rune();
        if (loaded("expedition")) compass();
        if (loaded("agriculture")) farm();
    }

    /** Use the installed version's normal actions to write all six former component types. */
    List<ItemStack> legacySamples() {
        var trained = discipline();
        var linked = cell();
        return List.of(trained, linked.get(0), linked.get(1), rune(), compass(), farm());
    }

    void integratedTraining() {
        w.place(w.forge, "forgebound:tool_forge");
        discipline();
        farm();
    }

    private static boolean loaded(String name) {
        return ForgeboundApi.workshopNamespaces().contains("forgebound_" + name);
    }

    private void equip(ItemStack main, ItemStack other, boolean sneak) {
        player.getInventory().clearContent();
        player.setShiftKeyDown(sneak);
        player.setItemInHand(InteractionHand.MAIN_HAND, main);
        player.setItemInHand(InteractionHand.OFF_HAND, other);
        w.lastMessage = null;
    }

    private void use() {
        w.lastMessage = null;
        var result = player.getMainHandItem().use(level, player, InteractionHand.MAIN_HAND);
        check(result.getResult().consumesAction(), "Use rejected " + player.getMainHandItem());
    }

    private void on(BlockPos pos) {
        var hit = new BlockHitResult(pos.getCenter().add(0, 0.5, 0), Direction.UP, pos, false);
        var result = player.gameMode.useItemOn(player, level, player.getMainHandItem(), InteractionHand.MAIN_HAND, hit);
        check(result.consumesAction(), "No action at " + pos + " " + player.getMainHandItem());
    }

    private Object[] message(String key) {
        check(w.lastMessage != null && w.lastMessage.getContents() instanceof TranslatableContents translation
                && translation.getKey().equals("forgebound_" + key), "Expected " + key + ", got " + w.lastMessage);
        return ((TranslatableContents) w.lastMessage.getContents()).getArgs();
    }

    private ItemStack pick() {
        player.setShiftKeyDown(false);
        return w.build(ToolKind.PICKAXE, "copper_pickaxe_head", "oak_pickaxe_handle", "wooden_tool_binding");
    }

    private void training() throws Exception {
        var pick = pick();
        var manual = item("forgebound_progression:training_manual");
        equip(manual, pick, true);
        var untrained = pick.copy();
        use();
        check(ItemStack.matches(pick, untrained) && ((Number)message("progression.inspect")[0]).intValue() == 0,
                "Inspection changed a fresh tool");
        equip(pick, ItemStack.EMPTY, false);
        var target = w.bench.west(2);
        w.move(target);
        for (int i=0; i<16; i++) {
            w.place(target, "minecraft:stone");
            check(player.gameMode.destroyBlock(target), "Training failed");
        }
        equip(manual, pick, false);
        use();
        check(PathChecks.confirmIfOffered(w,"tunnel"),"Select tunnel");
        var trained = pick.copy();
        player.setShiftKeyDown(true);
        use();
        check(((Number)message("progression.inspect")[0]).intValue() == 1 && ItemStack.matches(pick, trained),
                "Preview switched focus or altered trained gear");
        var progress = ForgeboundApi.progression(pick).values().iterator().next();
        check("miner".equals(progress.focus()) && !manual.isEmpty(), "Lost focus or manual");
        w.result.put("progression", Map.of("level", progress.level(), "xp", progress.experience(), "focus", progress.focus()));
    }

    private ItemStack discipline() {
        player.setShiftKeyDown(false);
        var blade = w.build(ToolKind.BROADSWORD, "copper_sword_blade", "oak_pickaxe_handle", "copper_wide_guard");
        var manual = item("forgebound_arsenal:field_manual");
        equip(manual, blade, true);
        var before = blade.copy();
        use();
        message("arsenal.preview");
        check(ItemStack.matches(before, blade) && manual.getCount() == 1, "Preview consumed the manual");
        player.setShiftKeyDown(false);
        use();
        message("arsenal.specialization");
        check(manual.isEmpty() && !ItemStack.matches(blade, before), "No specialization applied");
        var trained = blade.copy();
        var replacement = item("forgebound_arsenal:field_manual");
        equip(replacement, blade, false);
        use();
        message("arsenal.trained");
        check(!replacement.isEmpty() && ItemStack.matches(blade, trained), "Duplicate training");
        w.result.put("arsenal", "preview, train once, inspect trained weapon");
        return trained;
    }

    private IItemHandler items(BlockPos pos, Direction face) {
        return Objects.requireNonNull(level.getCapability(Capabilities.ItemHandler.BLOCK, pos, face));
    }

    private void signal(BlockPos pos, int expected) {
        var state = level.getBlockState(pos);
        int signal = state.getAnalogOutputSignal(level, pos);
        check(state.hasAnalogOutputSignal() && signal == expected, state + " expected " + expected + ", got " + signal);
    }

    private void casting(boolean basin) {
        var pos = point.west(basin ? 2 : 1);
        w.place(pos, basin ? "forgebound:casting_basin" : "forgebound:casting_table");
        if (!basin) check(items(pos, Direction.UP).insertItem(0, item("forgebound:ingot_cast"), false).isEmpty(), "Cast rejected");
        signal(pos, 0);
        int mb = basin ? 1296 : 144;
        var tank = Objects.requireNonNull(level.getCapability(Capabilities.FluidHandler.BLOCK, pos, Direction.UP));
        var copper = new FluidStack(BuiltInRegistries.FLUID.get(id("molten_copper")), mb);
        check(tank.fill(copper, EXECUTE) == mb, "Incorrect liquid intake");
        var work = (MachineWork.BatchTicks) level.getBlockEntity(pos);
        work.advanceAdditionalTicks(30);
        signal(pos, 0);
        work.advanceAdditionalTicks(200);
        signal(pos, 1);
        var output = items(pos, Direction.DOWN);
        check(!output.extractItem(0, 1, true).isEmpty(), "Nothing to collect");
        signal(pos, 1);
        check(output.extractItem(0, 1, false).is(basin ? Items.COPPER_BLOCK : Items.COPPER_INGOT), "Unexpected copper product");
        signal(pos, 0);
    }

    private void ovens() throws Exception {
        var pos = w.furnace;
        for (String block : List.of("high_oven", "refining_furnace")) {
            w.place(pos, "forgebound_metallurgy:" + block);
            var inv = (Container) level.getBlockEntity(pos);
            inv.setItem(0, new ItemStack(Items.RAW_IRON, 2));
            inv.setItem(1, new ItemStack(Items.COAL_BLOCK));
            signal(pos, 0);
            w.tick(pos, 170);
            signal(pos, 1);
            check(inv.getItem(2).is(item("forgebound_metallurgy:refined_iron").getItem()), "Missing refined iron");
            inv.setItem(2, inv.getItem(2).copyWithCount(32));
            signal(pos, 8);
            inv.setItem(2, inv.getItem(2).copyWithCount(64));
            signal(pos, 15);
            inv.removeItem(2, 64);
            signal(pos, 0);
        }
        w.result.put("metallurgy", "two furnace types · outputs 0/1/8/15/0");
    }

    private void automation() throws Exception {
        w.place(w.press, "forgebound_engineering:mechanical_press");
        var port = w.machine();
        check(port.insertItem(0, new ItemStack(Items.COPPER_INGOT), false).isEmpty(), "Stock");
        check(port.insertItem(2, item("forgebound:knife_blade_cast"), false).isEmpty(), "Die");
        signal(w.press, 0);
        w.power(true);
        w.tick(w.press, 40);
        w.power(false);
        check(port.getStackInSlot(1).getCount() == 2, "Press did not finish");
        signal(w.press, 1 + 14 * 2 / port.getStackInSlot(1).getMaxStackSize());
        port.extractItem(1, 64, false);
        signal(w.press, 0);
        check(!port.getStackInSlot(2).isEmpty(), "Die lost");
        for (String kind : List.of("continuous_casting", "casting_collector")) {
            w.place(point, "forgebound_engineering:" + kind);
            var store = new ItemStackHandler(2);
            store.setStackInSlot(1, new ItemStack(Items.COPPER_INGOT, 32));
            var tag = w.saved(point);
            tag.put("inventory", store.serializeNBT(level.registryAccess()));
            level.getBlockEntity(point).loadWithComponents(tag, level.registryAccess());
            signal(point, 8);
            check(items(point, Direction.DOWN).extractItem(1, 32, false).getCount() == 32, "Stock readback");
            signal(point, 0);
        }
        w.place(point, "forgebound_engineering:metering_pump");
        signal(point, 0);
        var buffer = new FluidTank(144);
        buffer.fill(new FluidStack(BuiltInRegistries.FLUID.get(id("molten_copper")), 72), EXECUTE);
        var tag = w.saved(point);
        tag.put("buffer", buffer.writeToNBT(level.registryAccess(), new CompoundTag()));
        level.getBlockEntity(point).loadWithComponents(tag, level.registryAccess());
        signal(point, 7);
        w.result.put("engineering", "press, collector, caster, pump");
    }

    private List<ItemStack> cell() {
        var battery = item("forgebound_integration:flux_cell");
        var redstone = new ItemStack(Items.REDSTONE, 12);
        equip(battery, redstone, false);
        var fe = Objects.requireNonNull(battery.getCapability(Capabilities.EnergyStorage.ITEM));
        use();
        check(fe.getEnergyStored() == 250 && redstone.getCount() == 11, "Single dose");
        player.setShiftKeyDown(true);
        use();
        check(fe.getEnergyStored() == 1250 && redstone.getCount() == 7, "Batch rate");
        while (fe.getEnergyStored() < 99700)
            check(fe.receiveEnergy(99700-fe.getEnergyStored(), false) > 0, "Cannot set charge");
        use();
        check(fe.getEnergyStored() == 99950 && redstone.getCount() == 6, "Near-full charge");
        battery.use(level, player, InteractionHand.MAIN_HAND);
        check(fe.getEnergyStored() == 99950 && redstone.getCount() == 6, "Wasted redstone");
        message("integration.no_room");
        var gear = pick();
        var analyzer = item("forgebound_integration:material_analyzer");
        equip(analyzer, gear, true);
        var before = gear.copy();
        use();
        message("integration.trait_preview");
        check(ItemStack.matches(before, gear), "Analyzer preview stamped gear");
        player.setShiftKeyDown(false);
        use();
        check(!ItemStack.matches(before, gear), "No trait applied");
        w.result.put("integration", "250 / 1000 FE, capacity guard, trait preview");
        return List.of(battery.copy(), gear.copy());
    }

    private ItemStack rune() {
        var tool = pick();
        w.place(point, "forgebound_arcana:soul_forge");
        w.move(point);
        equip(tool, item("forgebound_arcana:resonance_rune"), false);
        on(point);
        check(player.getOffhandItem().isEmpty(), "Rune was not applied");
        var powder = item("forgebound_arcana:mana_dust").copyWithCount(7);
        equip(tool, powder, false);
        on(point);
        check(powder.getCount() == 6, "Ordinary loading changed");
        equip(powder, tool, false);
        on(point);
        var msg = message("arcana.recharged");
        check(powder.getCount() == 2 && msg[1].equals(60), "Wrong batch mana");
        var full = tool.copy();
        player.gameMode.useItemOn(player, level, powder, InteractionHand.MAIN_HAND,
                new BlockHitResult(point.getCenter(), Direction.UP, point, false));
        check(powder.getCount() == 2 && ItemStack.matches(full, tool), "Wasted dust or overfilled");
        w.result.put("arcana", "one dust, four dust, no overflow");
        return full;
    }

    private ItemStack compass() {
        var compass = item("forgebound_expedition:survey_compass");
        w.move(point);
        equip(compass, ItemStack.EMPTY, true);
        use();
        player.setShiftKeyDown(false);
        var stored = compass.copy();
        use();
        message("expedition.waypoint.arrived");
        int[][] offsets = {{0,-1},{1,-1},{1,0},{1,1},{0,1},{-1,1},{-1,0},{-1,-1},{0,0}};
        var names = List.of("north","north_east","east","south_east","south","south_west","west","north_west","vertical");
        for (int i = 0; i < names.size(); i++) {
            w.move(point.offset(-4*offsets[i][0],i%2==0 ? -5 : 3,-4*offsets[i][1]));
            use();
            var args = message("expedition.waypoint.route");
            check(args[1].toString().contains("waypoint." + names.get(i)) && args[3].toString().contains(i%2==0 ? "waypoint.up" : "waypoint.down"),
                    "Direction or altitude " + names.get(i));
        }
        check(ItemStack.matches(stored, compass), "Waypoint changed while reading");
        w.result.put("expedition", "eight bearings, vertical alignment, elevation, arrival");
        return stored;
    }

    private ItemStack farm() {
        player.setShiftKeyDown(false);
        var catalog = ForgeboundApi.catalog(level);
        var head = catalog.partStack(ResourceLocation.parse("forgebound_agriculture:field_hoe_head")).orElseThrow();
        var hoe = w.assemble(ToolKind.HOE, List.of(head, catalog.partStack(id("hoe_handle")).orElseThrow()));
        equip(hoe, ItemStack.EMPTY, false);
        w.move(point.above());
        player.setYRot(0);
        player.setXRot(90);
        for (int i=0;i<4;i++) {
            plant(point, 7);
            on(point);
            check(age(point)==0, "Failed to replant");
        }
        message("agriculture.unlocked");
        for (var pos : BlockPos.betweenClosed(point.offset(-1,0,-1),point.offset(1,0,1))) plant(pos, 7);
        player.setShiftKeyDown(true);
        on(point);
        check(((Number)message("agriculture.collected")[0]).intValue()==3 && age(point.north())==0 && age(point.south())==0
                && age(point.east())==7 && age(point.west())==7, "Harvested outside the row");
        player.setYRot(90);
        plant(point, 7);
        plant(point.east(), 2);
        on(point);
        check(((Number)message("agriculture.collected")[0]).intValue()==2 && age(point.east())==2 && age(point.west())==0,
                "Harvested unripe neighbor");
        w.result.put("agriculture", "four harvests, both row directions, immature crop preserved");
        return hoe.copy();
    }

    private void plant(BlockPos p, int age) {
        level.setBlockAndUpdate(p.below(), Blocks.FARMLAND.defaultBlockState().setValue(FarmBlock.MOISTURE, 7));
        level.setBlockAndUpdate(p, Blocks.CARROTS.defaultBlockState().setValue(CropBlock.AGE, age));
    }

    private int age(BlockPos p) { return level.getBlockState(p).getValue(CropBlock.AGE); }
}
