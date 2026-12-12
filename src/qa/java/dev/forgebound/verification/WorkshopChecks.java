package dev.forgebound.verification;

import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.compat.recipes.BrowserCatalog;
import dev.forgebound.compat.recipes.BrowserRecipe;
import dev.forgebound.equipment.AssemblyMenu;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.PartRecipe;
import dev.forgebound.equipment.PartStationMenu;
import dev.forgebound.equipment.ToolKind;
import dev.forgebound.processing.MachineWork;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.material.Fluids;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler;
import net.neoforged.neoforge.items.IItemHandler;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import static dev.forgebound.verification.ReleaseChecks.check;
import static dev.forgebound.verification.WorldChecks.id;
import static dev.forgebound.verification.WorldChecks.item;
import static net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.*;

final class WorkshopChecks {
    private final WorldChecks world;
    private final ViewerChecks viewers;
    private final Map<ResourceLocation,BrowserRecipe> rows = new LinkedHashMap<>();
    private final BlockPos builder, stencil, melter, table;

    WorkshopChecks(WorldChecks world) throws Exception {
        this.world = world;
        viewers = new ViewerChecks();
        var load = BrowserCatalog.class.getDeclaredMethod("load", ServerLevel.class);
        load.setAccessible(true);
        for (var raw : (List<?>)load.invoke(null,world.level)) {
            var row=(BrowserRecipe)raw;
            rows.put(row.id(),row);
        }
        builder=world.bench.west();
        stencil=builder.west();
        melter=world.bench.north(3);
        table=melter.east();
    }

    void run() throws Exception {
        world.place(world.bench,"forgebound:assembly_bench");
        world.place(world.forge,"forgebound:tool_forge");
        world.place(builder,"forgebound:part_builder");
        world.place(stencil,"forgebound:stencil_table");
        world.place(stencil.west(),"forgebound:crafting_station");
        var oak=row("part_building/oak_pickaxe_head");
        var locked=(PartStationMenu)open(builder);
        check(locked.partRecipeSlots(oak).isEmpty() && locked.partRecipeWarning(oak).isPresent(),"Locked design accepted");
        var template=open(stencil);
        for (int button:List.of(4,0,1)) {
            check(template.clickMenuButton(world.player,button),"Template selection");
            template.getSlot(0).set(PartRecipe.blankPattern());
            check(!template.quickMoveStack(world.player,1).isEmpty() && !template.getSlot(0).hasItem(),"Template settlement");
        }
        var head=part(oak,Items.OAK_PLANKS.getDefaultInstance(),false);
        var rod=part(row("part_building/oak_rod_from_stick"),Items.STICK.getDefaultInstance(),true);
        var bind=part(row("part_building/oak_binding_from_stick"),Items.STICK.getDefaultInstance(),false);
        var sample=part(oak,Items.OAK_PLANKS.getDefaultInstance(),true);
        var toolRow=rows.values().stream().filter(row->row.station()==BrowserRecipe.Station.BENCH_BUILDING
                && row.outputs().getFirst().items().stream().anyMatch(stack->id("wooden_pickaxe").equals(EquipmentContent.gearDefinition(stack))))
                .findFirst().orElseThrow();
        var station=open(world.bench);
        check(station.clickMenuButton(world.player,16+ToolKind.PICKAXE.ordinal()),"Choose pickaxe");
        viewers.fill(world.player,station,toolRow,List.of(head,rod,bind),false);
        var wooden=take(station);
        check(ItemStack.matches(wooden,toolRow.outputs().getFirst().items().getFirst()),"Recipe example and assembled tool differ");
        world.result.put("wood",Map.of("learned",3,"crafted",4,"durability",wooden.getMaxDamage()));
        var copper=foundry(sample);
        var change=rows.values().stream().filter(row->row.station()==BrowserRecipe.Station.REPLACE && row.replacementSlot()==0
                && row.inputs().getFirst().items().stream().anyMatch(stack->ItemStack.matches(stack,wooden))).findFirst().orElseThrow();
        wooden.setDamageValue(17);
        var swap=open(world.bench);
        check(swap.clickMenuButton(world.player,1),"Open replacement");
        swap.getSlot(0).set(wooden.copy());
        check(swap.clickMenuButton(world.player,4),"Select replacement position");
        viewers.fill(world.player,swap,change,List.of(copper),true);
        var swapped=take(swap);
        check(ItemStack.matches(head,swap.getSlot(0).getItem()) && !swap.getSlot(1).hasItem()
                && swapped.getDamageValue()==17 && EquipmentContent.gearPartIds(swapped).getFirst().equals(id("copper_pickaxe_head")),
                "Old head or wear was lost");
        var repair=rows.values().stream().filter(row->row.station()==BrowserRecipe.Station.REPAIR
                && row.inputs().getFirst().items().stream().anyMatch(stack->id("modular_pickaxe").equals(EquipmentContent.gearDefinition(stack)))
                && row.inputs().getLast().items().stream().anyMatch(stack->stack.is(Items.COPPER_INGOT))).findFirst().orElseThrow();
        var service=service(world.bench,swapped);
        viewers.fill(world.player,service,repair,List.of(Items.COPPER_INGOT.getDefaultInstance()),false);
        var ready=take(service);
        check(ready.getDamageValue()==0 && EquipmentContent.gearPartIds(ready).equals(EquipmentContent.gearPartIds(swapped)),"Repair changed the assembly");
        world.result.put("pickaxe",Map.of("preserved_wear",17,"returned_heads",1,"after_repair",ready.getDamageValue()));
        payments();
    }

    void externalContent() throws Exception {
        var machines=ForgeboundApi.machineProcesses(world.level);
        var shared=ResourceLocation.parse("forgebound_metallurgy:refine_iron");
        var anneal=ResourceLocation.parse("forgebound_metallurgy:anneal_steel");
        var press=ResourceLocation.parse("forgebound_engineering:pressing/molded_copper_knife_blade");
        var refining=machines.stream().filter(route->route.recipe().equals(shared)).findFirst().orElseThrow();
        check(refining.stations().size()==2 && refining.ticks()==100 && refining.heat().orElseThrow().minimum()==850,
                "Shared refining conditions");
        var cooling=machines.stream().filter(route->route.recipe().equals(anneal)).findFirst().orElseThrow();
        check(cooling.stations().size()==1 && cooling.ticks()==200
                && cooling.heat().orElseThrow().equals(new ForgeboundApi.HeatRange(820,880,java.util.Optional.of(350))),"Annealing schedule");
        var die=machines.stream().filter(route->route.recipe().equals(press)).findFirst().orElseThrow();
        check(die.ticks()==40 && die.output().count()==2 && die.output().part().orElseThrow().equals(id("copper_knife_blade"))
                && die.retained().getFirst().item().equals(id("knife_blade_cast")) && die.heat().isEmpty(),"Die route");
        for (var route:machines) {
            var row=Objects.requireNonNull(rows.get(route.variant()),"No browser variant "+route.variant());
            check(row.outputs().getFirst().items().getFirst().getCount()==route.output().count()
                    && row.inputs().getFirst().items().size()==route.stock().size()
                    && row.singleBatchTransfer()==route.singleBatchTransfer(),"Inconsistent machine data "+route.variant());
        }
        world.result.put("machine_variants",machines.size());
        world.place(world.bench,"forgebound:assembly_bench");
        world.place(builder,"forgebound:part_builder");
        world.place(stencil,"forgebound:stencil_table");
        var table=open(stencil);
        check(table.clickMenuButton(world.player,5),"Shovel design");
        table.getSlot(0).set(PartRecipe.blankPattern());
        check(!table.quickMoveStack(world.player,1).isEmpty(),"Learn shovel design");

        var nativeRecipe=ResourceLocation.parse("forgebound_sdk_data:ceramic_shovel");
        var scripted=ResourceLocation.parse("kubejs:forgebound_white_ceramic_head");
        var ceramic=ResourceLocation.parse("forgebound_sdk_data:ceramic_shovel_head");
        var routes=ForgeboundApi.forming(world.level).stream().filter(route->route.result().part().filter(ceramic::equals).isPresent())
                .map(ForgeboundApi.PartProcessing::recipe).toList();
        check(routes.containsAll(List.of(nativeRecipe,scripted)),"Missing active ceramic route "+routes);
        var clay=part(rows.get(nativeRecipe),Items.TERRACOTTA.getDefaultInstance(),false);
        var white=part(rows.get(scripted),Items.WHITE_TERRACOTTA.getDefaultInstance(),true);
        check(ItemStack.matches(clay,white) && ceramic.equals(EquipmentContent.partId(clay)),"Different data and scripted outputs");
        var catalog=ForgeboundApi.catalog(world.level);
        var rod=catalog.partStack(id("oak_pickaxe_handle")).orElseThrow();
        var shovel=world.assemble(ToolKind.SHOVEL,List.of(clay,rod));
        check(nativeRecipe.equals(EquipmentContent.gearDefinition(shovel)),"Unrecognized ceramic tool");
        world.result.put("forming",routes.stream().map(Object::toString).sorted().toList());
        world.result.put("shovel_durability",shovel.getMaxDamage());

        var craft=CraftingInput.of(2,1,List.of(item("forgebound:copper_pickaxe_head"),Items.AMETHYST_SHARD.getDefaultInstance()));
        var hold=world.level.getRecipeManager().getRecipeFor(RecipeType.CRAFTING,craft,world.level).orElseThrow();
        var head=hold.value().assemble(craft,world.level.registryAccess());
        var sample=ResourceLocation.parse("forgebound_sdk_sample:survey_pickaxe");
        var survey=ResourceLocation.parse("forgebound_sdk_sample:survey");
        var headId=ResourceLocation.parse("forgebound_sdk_sample:survey_pickaxe_head");
        check(headId.equals(EquipmentContent.partId(head)) && catalog.partTraits(sample,0,headId).orElseThrow().getOrDefault(survey,0)==1,
                "SDK trait preview");
        var pick=world.assemble(ToolKind.PICKAXE,List.of(head,rod,catalog.partStack(id("wooden_tool_binding")).orElseThrow()));
        check(sample.equals(EquipmentContent.gearDefinition(pick)) && ForgeboundApi.traitLevels(world.level,pick).getOrDefault(survey,0)==1,
                "SDK assembled trait");
        var at=world.bench.south(2);
        world.place(at,"minecraft:stone");
        world.player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND,pick);
        check(world.player.gameMode.destroyBlock(at) && world.player.hasEffect(net.minecraft.world.effect.MobEffects.DIG_SPEED),
                "SDK mining callback");
        var server=world.level.getServer();
        check(server.getCommands().getDispatcher().execute("forgebound_sdk_sample",server.createCommandSourceStack())==1,"SDK report command");
        world.result.put("java_addon_trait",survey.toString());
        world.result.put("mining_callback",true);
    }

    private void payments() throws Exception {
        var leggings=world.build(ToolKind.PLATE_LEGGINGS,"copper_leggings_plating","leather_maille");
        leggings.setDamageValue(10);
        var row=row("trait_upgrades/feather_fall");
        var ingredients=row.inputs().stream().map(i->i.items().getFirst().copy()).toList();
        int units=ingredients.stream().mapToInt(ItemStack::getCount).sum();
        check(ingredients.size()==3 && units==8 && row.splitPayment(),"Expected compact feather recipe "+ingredients);
        var service=service(world.bench,leggings);
        var targets=service.modifierRecipeSlots(row);
        check(targets.size()==3,"Expected three compact slots");
        int feathers=-1;
        for (int i=0;i<ingredients.size();i++) {
            var payment=ingredients.get(i).copy();
            if(payment.is(Items.FEATHER)) {payment.shrink(1); feathers=i;}
            targets.get(i).set(payment);
        }
        check(feathers>=0 && !service.getSlot(AssemblyMenu.RESULT_SLOT).hasItem()
                && service.quickMoveStack(world.player,AssemblyMenu.RESULT_SLOT).isEmpty(),"Incomplete payment produced an upgrade");
        check(targets.get(feathers).getItem().getCount()==5 && service.getSlot(0).hasItem(),"Failed operation consumed an input");
        targets.get(feathers).set(ingredients.get(feathers).copy());
        for(int n=0;n<3;n++)service.createResult();
        check(targets.get(feathers).getItem().getCount()==6,"Preview charged materials");
        var enhanced=take(service);
        check(targets.stream().noneMatch(slot->slot.hasItem()) && enhanced.getDamageValue()==10
                && ForgeboundApi.traitLevels(world.level,enhanced).containsKey(id("upgrade_feather_fall")),"Counted payment did not settle");
        var forge=service(world.forge,leggings);
        var paid=viewers.fill(world.player,forge,row,ingredients,true);
        var second=take(forge);
        check(ItemStack.matches(enhanced,second) && paid.stream().noneMatch(slot->slot.hasItem()),"Forge and bench settlement disagree");
        var split=service(world.bench,leggings);
        var all=split.modifierRecipeSlots(8);
        int i=0;
        for(var stack:ingredients)for(int count=0;count<stack.getCount();count++)all.get(i++).set(stack.copyWithCount(1));
        check(ItemStack.matches(enhanced,take(split)) && all.stream().noneMatch(slot->slot.hasItem()),"Eight-slot and compact payments disagree");
        var removal=service(world.bench,enhanced);
        viewers.fill(world.player,removal,row("trait_upgrades/remove_upgrade"),List.of(Items.WET_SPONGE.getDefaultInstance()),false);
        var removed=take(removal);
        check(!ForgeboundApi.traitLevels(world.level,removed).containsKey(id("upgrade_feather_fall"))
                && removed.getDamageValue()==10 && ForgeboundApi.modifiers(world.level,leggings).equals(ForgeboundApi.modifiers(world.level,removed)),
                "Removal did not return the slot and preserve wear");
        check(world.player.getInventory().countItem(Items.SPONGE)==1 || removal.slots.stream().anyMatch(slot->slot.getItem().is(Items.SPONGE)),
                "Missing removal byproduct");
        world.result.put("payments",Map.of("items",units,"compact_slots",ingredients.size(),"separate_slots",i,"short_payment_rejected",true,
                "previews_before_payment",3,"returned_slot",true,"wear",removed.getDamageValue()));
    }

    private BrowserRecipe row(String key) { return Objects.requireNonNull(rows.get(id(key)),key); }

    private AbstractContainerMenu open(BlockPos pos) {
        world.player.getInventory().clearContent();
        return world.player.containerMenu=world.menu(pos);
    }

    private AssemblyMenu service(BlockPos pos,ItemStack stack) {
        var menu=(AssemblyMenu)open(pos);
        check(menu.clickMenuButton(world.player,2),"Service tab");
        menu.getSlot(0).set(stack.copy());
        return menu;
    }

    private ItemStack take(AbstractContainerMenu menu) {
        var result=menu.quickMoveStack(world.player,AssemblyMenu.RESULT_SLOT);
        check(!result.isEmpty() && menu.quickMoveStack(world.player,AssemblyMenu.RESULT_SLOT).isEmpty(),"Missing or duplicated result");
        return result;
    }

    private ItemStack part(BrowserRecipe recipe,ItemStack stock,boolean emi) throws Exception {
        var menu=(PartStationMenu)open(builder);
        var target=menu.partRecipeSlots(recipe).getFirst();
        int button=menu.partRecipeButton(recipe,target);
        if (button>=0) check(menu.clickMenuButton(world.player,button),"Select learned design");
        viewers.fill(world.player,menu,recipe,List.of(stock),emi);
        var part=menu.quickMoveStack(world.player,4+2*(target.index-2));
        check(!part.isEmpty() && !target.hasItem() && !menu.getSlot(0).hasItem() && !menu.getSlot(1).hasItem(),"Unexpected pattern or material use");
        return part;
    }

    private void prepareFoundry() {
        world.place(melter.below(),"forgebound:seared_tank");
        world.place(melter,"forgebound:seared_melter");
        world.place(table,"forgebound:casting_table");
        check(fluid(melter.below()).fill(new FluidStack(Fluids.LAVA,1000),EXECUTE)==1000,"Lava input");
    }

    void testNuggetCasting() throws Exception {
        prepareFoundry();
        row("metallurgy/nugget_cast");
        row("metallurgy/nugget_cast_aluminum_brass");
        var cast = pour(Items.IRON_NUGGET.getDefaultInstance(), melt(new ItemStack(Items.GOLD_INGOT,2),288));
        check(cast.is(item("forgebound:nugget_cast").getItem()), "Nugget mold unavailable on first load");
        for (var metal : List.of("iron", "gold")) {
            var expected = metal.equals("iron") ? Items.IRON_NUGGET : Items.GOLD_NUGGET;
            check(rows.containsKey(BrowserRecipe.syntheticId(id("casting/nugget/forgebound/molten_" + metal)))
                    && rows.containsKey(BrowserRecipe.syntheticId(id("melting/nugget/minecraft/" + metal + "_nugget"))),
                    "Incomplete nugget listing for " + metal);
            collectPattern();
            var output = pour(cast, melt(expected.getDefaultInstance(), 16));
            check(output.is(expected) && ItemStack.matches(cast, items(table, Direction.UP).getStackInSlot(0)),
                    "Nugget cycle did not preserve output or mold for " + metal);
        }
        world.result.put("cold_start", Map.of("recipes", 6, "mold_gold_mb", 288, "gold_mb", 16, "iron_mb", 16));
    }

    private void collectPattern() throws Exception {
        var molding=items(table,Direction.UP);
        if (!molding.getStackInSlot(0).isEmpty()) {
            var be=world.level.getBlockEntity(table);
            var interact=be.getClass().getDeclaredMethod("interact",Player.class,ItemStack.class);
            interact.setAccessible(true);
            check((boolean)interact.invoke(be,world.player,ItemStack.EMPTY),"Collect casting pattern");
        }
    }

    private ItemStack foundry(ItemStack sample) throws Exception {
        prepareFoundry();
        var gold=melt(new ItemStack(Items.GOLD_INGOT,2),288);
        var cast=pour(sample,gold);
        check(cast.is(item("forgebound:pickaxe_head_cast").getItem()),"Gold cast");
        collectPattern();
        var molding=items(table,Direction.UP);
        var copper=melt(Items.COPPER_INGOT.getDefaultInstance(),144);
        var head=pour(cast,copper);
        check(head.is(item("forgebound:copper_pickaxe_head").getItem()) && ItemStack.matches(cast,molding.getStackInSlot(0)),
                "Copper cast was not retained");
        world.result.put("casting",Map.of("gold_mb",gold.getAmount(),"copper_mb",copper.getAmount(),"retained_cast",true));
        return head;
    }

    private FluidStack melt(ItemStack stock,int amount) throws Exception {
        var handler=items(melter,Direction.UP);
        for(int i=0;i<stock.getCount();i++)
            check(handler.insertItem(i,stock.copyWithCount(1),false).isEmpty(),"Rejected melting input");
        var tank=fluid(melter);
        var be=world.level.getBlockEntity(melter);
        var work=be.getClass().getDeclaredMethod("work");
        work.setAccessible(true);
        for (int n=0;n<1500 && tank.getFluidInTank(0).getAmount()<amount;n++) work.invoke(be);
        var liquid=tank.drain(amount,EXECUTE);
        check(liquid.getAmount()==amount && tank.getFluidInTank(0).isEmpty(),"Melt yield "+liquid);
        return liquid;
    }

    private ItemStack pour(ItemStack mold,FluidStack liquid) {
        var top=items(table,Direction.UP);
        var bottom=items(table,Direction.DOWN);
        check(top.insertItem(0,mold.copy(),false).isEmpty(),"Rejected cast");
        var tank=fluid(table);
        check(tank.fill(liquid,SIMULATE)==liquid.getAmount() && tank.getFluidInTank(0).isEmpty(),"Simulation altered tank");
        check(tank.fill(liquid,EXECUTE)==liquid.getAmount() && tank.fill(liquid,EXECUTE)==0,"Incorrect casting volume");
        check(bottom.extractItem(0,1,false).isEmpty(),"Uncooled output");
        ((MachineWork.BatchTicks)world.level.getBlockEntity(table)).advanceAdditionalTicks(1000);
        var output=bottom.extractItem(0,1,false);
        check(!output.isEmpty() && bottom.extractItem(0,1,false).isEmpty(),"Duplicate casting output");
        return output;
    }

    private IFluidHandler fluid(BlockPos pos) {
        return Objects.requireNonNull(world.level.getCapability(Capabilities.FluidHandler.BLOCK,pos,Direction.UP));
    }

    private IItemHandler items(BlockPos pos,Direction side) {
        return Objects.requireNonNull(world.level.getCapability(Capabilities.ItemHandler.BLOCK,pos,side));
    }
}
