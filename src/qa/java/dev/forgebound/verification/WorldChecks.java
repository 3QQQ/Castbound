package dev.forgebound.verification;

import com.mojang.authlib.GameProfile;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.AssemblyMenu;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.ToolKind;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.items.IItemHandler;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static dev.forgebound.verification.ReleaseChecks.check;

/** The seed runs against the pack's own release. Later stages must read actual world inventories. */
final class WorldChecks {
    final ServerLevel level;
    final ServerPlayer player;
    final BlockPos bench, forge, storage, press, furnace;
    final Path dir;
    final Map<String,Object> result;
    Component lastMessage;

    WorldChecks(MinecraftServer server, Path dir, Map<String,Object> result) throws Exception {
        this.dir = dir;
        this.result = result;
        level = server.overworld();
        var origin = level.getSharedSpawnPos();
        bench = new BlockPos((origin.getX() & ~15) + 5, level.getMaxBuildHeight()-18, (origin.getZ() & ~15)+6);
        forge = bench.east();
        storage = bench.south(2);
        press = bench.east(4);
        furnace = press.south(2);
        level.getChunkAt(bench);
        var profile = new GameProfile(UUID.fromString("6c67cf47-b9a0-43e5-b77b-6425c71b1609"),"ForgeQA");
        player = new ServerPlayer(server,level,profile,ClientInformation.createDefault()) {
            @Override public void displayClientMessage(Component component, boolean overlay) {
                lastMessage = component;
                super.displayClientMessage(component, overlay);
            }
        };
        player.connection = new FakePlayer(level,profile).connection;
        var channel = Connection.class.getDeclaredField("channel");
        channel.setAccessible(true);
        channel.set(player.connection.getConnection(),new EmbeddedChannel());
        player.setGameMode(GameType.SURVIVAL);
        move(bench);
    }

    void installation() {
        var installed = ModList.get().getMods().stream()
                .map(mod -> mod.getModId())
                .filter(id -> id.startsWith("forgebound_") && !id.equals("forgebound_qa"))
                .sorted().toList();
        var expected = java.util.Arrays.stream(System.getProperty("forgebound.qa.addons", "").split(","))
                .filter(name -> !name.isBlank()).map(name -> "forgebound_" + name).sorted().toList();
        check(installed.equals(expected), "Unexpected installed add-ons " + installed);
        String version = ModList.get().getModContainerById("forgebound").orElseThrow().getModInfo().getVersion().toString();
        var namespaces = ForgeboundApi.workshopNamespaces();
        if (Boolean.getBoolean("forgebound.qa.merged")) {
            check(namespaces.contains("forgebound") && namespaces.containsAll(installed), "Incomplete workshop registry");
            for (var name : List.of("arsenal", "integration", "engineering", "arcana", "expedition", "agriculture")) {
                String ns = "forgebound_" + name;
                check(!installed.contains(ns) && namespaces.contains(ns), "Expected built-in content for " + ns);
            }
            check(namespaces.size() == 7 + installed.size(), "Unexpected workshop provider " + namespaces);
            result.put("workshop_namespaces", namespaces);
        }
        var addonVersions = new LinkedHashMap<String,String>();
        for (String name : installed) {
            String actual = ModList.get().getModContainerById(name).orElseThrow().getModInfo().getVersion().toString();
            String expectedVersion = System.getProperty("forgebound.qa." + name + ".version",
                    System.getProperty("forgebound.qa.addonVersion"));
            check(expectedVersion == null || expectedVersion.equals(actual), "Unexpected version for " + name + ": " + actual);
            addonVersions.put(name, actual);
        }
        place(bench, "forgebound:assembly_bench");
        var pick = build(ToolKind.PICKAXE, "oak_pickaxe_head", "oak_pickaxe_handle", "wooden_tool_binding");
        var enhanced = modify(pick, Items.REDSTONE.getDefaultInstance());
        check(!ForgeboundApi.modifiers(level, enhanced).isEmpty()
                && EquipmentContent.gearPartIds(enhanced).equals(EquipmentContent.gearPartIds(pick)),
                "Stock assembly or upgrade failed");
        var machines = ForgeboundApi.machineProcesses(level);
        for (String name : List.of("forgebound_engineering", "forgebound_metallurgy")) {
            check(machines.stream().anyMatch(p -> name.equals(p.recipe().getNamespace())) == namespaces.contains(name),
                    "Unexpected machine catalog for " + name);
        }
        result.put("core", version);
        if (!installed.isEmpty()) {
            result.put("addon_versions", addonVersions);
            if (addonVersions.values().stream().distinct().count() == 1)
                result.put("addon_version", addonVersions.values().iterator().next());
        }
        result.put("installed", installed);
        result.put("pickaxe", EquipmentContent.gearPartIds(enhanced).toString());
        result.put("modifiers", ForgeboundApi.modifiers(level, enhanced).toString());
        result.put("machine_processes", machines.size());
    }

    void seed() throws Exception {
        place(bench,"forgebound:assembly_bench");
        place(forge,"forgebound:tool_forge");
        place(storage,"minecraft:barrel");
        place(press,"forgebound_engineering:mechanical_press");
        place(furnace,"forgebound_metallurgy:refining_furnace");
        var archive = (Container)level.getBlockEntity(storage);
        var pick = modify(build(ToolKind.PICKAXE,"copper_pickaxe_head","oak_pickaxe_handle","wooden_tool_binding"), Items.REDSTONE.getDefaultInstance());
        player.setItemInHand(InteractionHand.MAIN_HAND,pick);
        var target = bench.west(2);
        place(target,"minecraft:stone");
        check(player.gameMode.destroyBlock(target), "Unable to train the legacy pickaxe");
        check(ForgeboundApi.progression(pick).values().stream().anyMatch(value -> value.experience()>0), "Expected earned XP");
        if (ModList.get().isLoaded("apotheosis")) pick = AffixChecks.socket(this,pick);
        pick.enchant(level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.UNBREAKING),1);
        pick.set(DataComponents.CUSTOM_NAME,Component.literal("QA copper"));
        store(archive,0,pick,17);
        var hammer = build(ToolKind.HAMMER,"copper_hammer_head","copper_tough_rod","oak_large_plate","copper_large_plate");
        store(archive,1,modify(hammer,Items.REDSTONE.getDefaultInstance()),23);
        var cleaver = build(ToolKind.CLEAVER,"copper_large_blade","oak_tough_rod","copper_large_plate","copper_tough_rod");
        store(archive,2,modify(cleaver,Items.QUARTZ.getDefaultInstance()),31);
        store(archive,3,build(ToolKind.PLATE_CHESTPLATE,"copper_chestplate_plating","leather_maille"),12);
        store(archive,4,build(ToolKind.BOLT,"copper_oak_bolt_core","feather_fletching"),1);
        var machine = machine();
        check(machine.insertItem(0,new ItemStack(Items.COPPER_INGOT),false).isEmpty(),"Press input");
        check(machine.insertItem(2,item("forgebound:knife_blade_cast"),false).isEmpty(),"Press die");
        power(true);
        tick(press,13);
        power(false);
        check(saved(press).getInt("progress")==13,"Missing press batch");
        var oven = (Container)level.getBlockEntity(furnace);
        oven.setItem(0,new ItemStack(Items.RAW_IRON,2));
        oven.setItem(1,new ItemStack(Items.COAL_BLOCK));
        for (int n=0; n<150 && saved(furnace).getInt("work")<11; n++) tick(furnace,1);
        check(saved(furnace).getInt("work")==11 && oven.getItem(2).isEmpty(), "Missing heating batch");
        if (Boolean.getBoolean("forgebound.qa.mergeMigration")) {
            var samples = new ExtensionChecks(this).legacySamples();
            for (int i = 0; i < samples.size(); i++) {
                archive.setItem(8 + i, samples.get(i));
                NbtIo.writeCompressed((CompoundTag) samples.get(i).save(level.registryAccess()), dir.resolve("merged-" + i + ".nbt"));
            }
            verifyMerged(archive);
        }
        result.put("press_progress",13);
        result.put("furnace_work",11);
        result.put("apotheosis",ModList.get().isLoaded("apotheosis"));
    }

    private void verifyMerged(Container archive) throws Exception {
        if (!Boolean.getBoolean("forgebound.qa.mergeMigration")) return;
        var keys = List.of("forgebound_arsenal:discipline", "forgebound_integration:charge",
                "forgebound_integration:material_trait", "forgebound_arcana:rune_mana",
                "forgebound_expedition:waypoint", "forgebound_agriculture:crop_practice");
        for (int i = 0; i < keys.size(); i++) {
            var key = keys.get(i);
            var original = NbtIo.readCompressed(dir.resolve("merged-" + i + ".nbt"), NbtAccounter.unlimitedHeap());
            var actual = archive.getItem(8 + i);
            check(!actual.isEmpty(), "Missing legacy stack for " + key);
            var restored = (CompoundTag) actual.save(level.registryAccess());
            check(original.getCompound("components").contains(key)
                    && original.getCompound("components").get(key).equals(restored.getCompound("components").get(key)),
                    "Lost legacy component " + key);
            // Opening the barrel stamps older tools with the current stat schema.
            // Compare every persisted field and permit only this newly added marker.
            String revision = "forgebound:attack_speed_revision";
            if (!original.getCompound("components").contains(revision)
                    && restored.getCompound("components").getInt(revision) > 0) {
                restored.getCompound("components").remove(revision);
                result.put("stat_revision_added", key);
            }
            check(original.equals(restored), "Changed persisted stack for " + key + " " + original + " -> " + restored);
        }
        result.put("legacy_components", keys);
    }

    private void store(Container archive,int slot,ItemStack gear,int wear) throws Exception {
        gear.setDamageValue(wear);
        archive.setItem(slot,gear.copy());
        NbtIo.writeCompressed((CompoundTag)gear.save(level.registryAccess()),dir.resolve("initial-"+slot+".nbt"));
        result.put("item_"+slot,EquipmentContent.gearPartIds(gear).stream().map(Object::toString).toList());
    }

    private ItemStack read(String name,int slot) throws Exception {
        var nbt=NbtIo.readCompressed(dir.resolve(name+"-"+slot+".nbt"),NbtAccounter.unlimitedHeap());
        return ItemStack.parse(level.registryAccess(),nbt).orElseThrow();
    }

    private void compare(ItemStack expected,ItemStack actual,boolean sameParts) {
        check(!actual.isEmpty() && EquipmentContent.gearKind(expected)==EquipmentContent.gearKind(actual),"Equipment kind");
        if(sameParts) check(EquipmentContent.gearPartIds(expected).equals(EquipmentContent.gearPartIds(actual)),"Installed part changed");
        check(expected.getDamageValue()==actual.getDamageValue(),"Wear changed");
        check(ForgeboundApi.modifiers(level,expected).equals(ForgeboundApi.modifiers(level,actual)),"Modifiers changed");
        check(ForgeboundApi.progression(expected).equals(ForgeboundApi.progression(actual)),"Progression changed");
        var original=((CompoundTag)expected.save(level.registryAccess())).getCompound("components");
        var restored=((CompoundTag)actual.save(level.registryAccess())).getCompound("components");
        for(String key:original.getAllKeys()) {
            if(key.startsWith("apotheosis:") || key.startsWith("apothic_enchanting:") ||
                    key.equals("minecraft:custom_name") || key.equals("minecraft:enchantments") ||
                    key.equals("forgebound:classic_modifiers") || key.equals("forgebound:trait_upgrades"))
                check(Objects.equals(original.get(key),restored.get(key)),"Saved value changed: "+key);
        }
    }

    private Container openArchive() {
        var menu=menu(storage);
        player.containerMenu=menu;
        NeoForge.EVENT_BUS.post(new PlayerContainerEvent.Open(player,menu));
        return (Container)Objects.requireNonNull(level.getBlockEntity(storage));
    }

    void restore() throws Exception {
        var archive=openArchive();
        verifyMerged(archive);
        var preserved=new LinkedHashMap<String,Object>();
        for(int i=0;i<5;i++) {
            var stack=archive.getItem(i);
            compare(read("initial",i),stack,true);
            preserved.put(EquipmentContent.gearKind(stack).name(),Map.of("wear",stack.getDamageValue(),
                    "part_count",EquipmentContent.gearPartIds(stack).size(),"modifiers",ForgeboundApi.modifiers(level,stack).toString()));
        }
        result.put("migrated",preserved);
        var pick=archive.getItem(0);
        check(ForgeboundApi.progression(pick).values().stream().anyMatch(value -> value.experience()>0),"No legacy experience");
        if (ModList.get().isLoaded("apotheosis")) AffixChecks.verify(pick);
        var replacement=ForgeboundApi.catalog(level).partStack(id("iron_pickaxe_head")).orElseThrow();
        var station=menu(bench);
        check(station.clickMenuButton(player,1),"Select replacement");
        station.getSlot(0).set(pick.copy());
        check(station.clickMenuButton(player,4),"Select head");
        station.getSlot(1).set(replacement);
        var converted=station.quickMoveStack(player,AssemblyMenu.RESULT_SLOT);
        compare(pick,converted,false);
        check(EquipmentContent.gearPartIds(converted).equals(List.of(id("iron_pickaxe_head"),id("oak_pickaxe_handle"),
                id("wooden_tool_binding"))),"Unexpected fitted parts");
        check(station.getSlot(0).getItem().is(item("forgebound:copper_pickaxe_head").getItem())
                && !station.getSlot(1).hasItem(),"Return the previous head once");
        var repaired=modify(converted,Items.IRON_INGOT.getDefaultInstance());
        var reference=converted.copy();
        reference.setDamageValue(0);
        compare(reference,repaired,true);
        var upgraded=modify(repaired,Items.REDSTONE.getDefaultInstance());
        if (ModList.get().isLoaded("apotheosis")) AffixChecks.verify(upgraded);
        var updatedData=((CompoundTag)upgraded.save(level.registryAccess())).getCompound("components");
        check(updatedData.getCompound("forgebound:classic_modifiers").getInt("redstone")==2,"Missing paid modifier unit");
        check(upgraded.getDamageValue()==0 && upgraded.getTagEnchantments().equals(pick.getTagEnchantments())
                && ForgeboundApi.progression(pick).equals(ForgeboundApi.progression(upgraded)),"Post-service state changed");
        archive.setItem(0,upgraded.copy());
        result.put("modified_pick",Map.of("upgrades",2,"wear",upgraded.getDamageValue(),
                "progress",ForgeboundApi.progression(upgraded).toString(),"apotheosis",ModList.get().isLoaded("apotheosis")));
        finishMachines(archive);
        for(int i=0;i<5;i++) NbtIo.writeCompressed((CompoundTag)archive.getItem(i).save(level.registryAccess()),dir.resolve("after-"+i+".nbt"));
    }

    private void finishMachines(Container archive) throws Exception {
        var port=machine();
        check(saved(press).getInt("progress")==13 && port.getStackInSlot(0).is(Items.COPPER_INGOT)
                && port.getStackInSlot(2).is(item("forgebound:knife_blade_cast").getItem()),"Press checkpoint changed");
        power(true);
        tick(press,26);
        check(port.getStackInSlot(1).isEmpty() && port.getStackInSlot(0).getCount()==1,"Press paid early");
        tick(press,3);
        power(false);
        var product=port.getStackInSlot(1);
        check(port.getStackInSlot(0).isEmpty() && product.getCount()==2
                && id("copper_knife_blade").equals(EquipmentContent.partId(product)) && port.getStackInSlot(2).getCount()==1,
                "Expected two blades and a retained die");
        var oven=(Container)level.getBlockEntity(furnace);
        int progress=saved(furnace).getInt("work");
        check(progress>=11 && progress<100 && oven.getItem(0).getCount()==2,"Lost refiner work "+progress);
        oven.setItem(2,new ItemStack(Items.STONE,64));
        tick(furnace,10);
        check(saved(furnace).getInt("work")==progress && oven.getItem(0).getCount()==2
                && oven.getItem(2).getCount()==64,"Full output lost heating time or inputs");
        oven.setItem(2,ItemStack.EMPTY);
        tick(furnace,100-progress);
        check(oven.getItem(0).getCount()==1 && oven.getItem(2).getCount()==1
                && oven.getItem(2).is(item("forgebound_metallurgy:refined_iron").getItem()),"Refiner did not settle once");
        archive.setItem(6,oven.removeItem(0,1));
        result.put("resumed",Map.of("press_progress",13,"refinery_progress",progress,"blocked_ticks",10,
                "retained_dies",port.getStackInSlot(2).getCount(),"blades",product.getCount(),"refined_iron",1,"remaining_ore",1));
    }

    void confirm() throws Exception {
        var archive=openArchive();
        verifyMerged(archive);
        for(int i=0;i<5;i++) compare(read("after",i),archive.getItem(i),true);
        if (ModList.get().isLoaded("apotheosis")) AffixChecks.verify(archive.getItem(0));
        var port=machine();
        var oven=(Container)level.getBlockEntity(furnace);
        check(port.getStackInSlot(0).isEmpty() && port.getStackInSlot(1).getCount()==2 && port.getStackInSlot(2).getCount()==1,
                "Press duplicated output on second restart");
        check(oven.getItem(0).isEmpty() && oven.getItem(2).getCount()==1 && archive.getItem(6).is(Items.RAW_IRON)
                && archive.getItem(6).getCount()==1,"Refinery settlement changed on second restart");
        result.put("equipment_after_restart",5);
        result.put("machine_settlement_once",true);
    }

    void move(BlockPos p) { player.setPos(p.getX()+0.5,p.getY()+1,p.getZ()+0.5); }
    static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath("forgebound",path); }
    static ItemStack item(String name) {
        var result = BuiltInRegistries.ITEM.get(ResourceLocation.parse(name)).getDefaultInstance();
        check(!result.isEmpty(),"No item "+name);
        return result;
    }

    void place(BlockPos pos,String name) {
        var block = BuiltInRegistries.BLOCK.get(ResourceLocation.parse(name));
        check(block != Blocks.AIR,"Missing block "+name);
        level.setBlockAndUpdate(pos,block.defaultBlockState());
    }

    AbstractContainerMenu menu(BlockPos pos) {
        move(pos);
        return Objects.requireNonNull(level.getBlockState(pos).getMenuProvider(level,pos)).createMenu(155,player.getInventory(),player);
    }

    ItemStack build(ToolKind kind,String... names) {
        var catalog = ForgeboundApi.catalog(level);
        var parts = java.util.Arrays.stream(names).map(name -> catalog.partStack(id(name))
                .orElseGet(() -> item("forgebound:"+name))).toList();
        return assemble(kind,parts);
    }

    ItemStack assemble(ToolKind kind,List<ItemStack> parts) {
        player.getInventory().clearContent();
        var station = menu(kind.requiresForge()?forge:bench);
        check(station.clickMenuButton(player,16+kind.ordinal()),"Select "+kind);
        for (int i=0; i<parts.size(); i++) {
            var part = parts.get(i).copy();
            check(station.getSlot(i).mayPlace(part),"Rejected input "+part);
            station.getSlot(i).set(part);
        }
        var output = station.quickMoveStack(player,AssemblyMenu.RESULT_SLOT);
        check(EquipmentContent.gearKind(output)==kind,"Assembly failed "+kind);
        return output;
    }

    ItemStack modify(ItemStack stack,ItemStack... materials) {
        player.getInventory().clearContent();
        var station = menu(EquipmentContent.gearKind(stack).requiresForge()?forge:bench);
        check(station.clickMenuButton(player,2),"Select service");
        station.getSlot(0).set(stack.copy());
        for(int i=0; i<materials.length; i++) station.getSlot(i+1).set(materials[i].copy());
        var output = station.quickMoveStack(player,AssemblyMenu.RESULT_SLOT);
        check(!output.isEmpty(),"Service rejected "+stack+" with "+List.of(materials));
        return output;
    }

    CompoundTag saved(BlockPos p) { return level.getBlockEntity(p).saveWithoutMetadata(level.registryAccess()); }
    IItemHandler machine() { return Objects.requireNonNull(level.getCapability(Capabilities.ItemHandler.BLOCK,press,Direction.UP)); }
    void power(boolean on) { level.setBlockAndUpdate(press.above(),(on?Blocks.REDSTONE_BLOCK:Blocks.AIR).defaultBlockState()); }
    void tick(BlockPos pos,int count) throws Exception {
        var entity = Objects.requireNonNull(level.getBlockEntity(pos));
        var step = entity.getClass().getDeclaredMethod("tick", Level.class, BlockPos.class, BlockState.class,entity.getClass());
        step.setAccessible(true);
        for (int i=0; i<count; i++) step.invoke(null,level,pos,level.getBlockState(pos),entity);
    }
}
