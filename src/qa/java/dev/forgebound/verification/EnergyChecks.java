package dev.forgebound.verification;

import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.AssemblyMenu;
import dev.forgebound.equipment.ToolKind;
import dev.forgebound.material.MaterialReload;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.IEnergyStorage;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;

import static dev.forgebound.verification.ReleaseChecks.check;
import static dev.forgebound.verification.WorldChecks.id;

final class EnergyChecks {
    private final WorldChecks world;
    private CompletableFuture<?> query;
    private int ticks;

    EnergyChecks(WorldChecks world){ this.world=world; }

    boolean advance() throws Exception {
        if (ticks++==0) {
            world.place(world.bench,"forgebound:assembly_bench");
            var server=world.level.getServer();
            var catalog=MaterialReload.get(server.getResourceManager());
            long start=System.nanoTime();
            int count=server.getCommands().getDispatcher().execute(
                    "forgebound material forgebound:stock/excessive_magical_wood forgebound:wooden_tool_head",
                    server.createCommandSourceStack());
            check(count>0,"Material command did not return any stats");
            world.result.put("command_ms",(System.nanoTime()-start)/1e6);
            query=catalog.acquisitionQuoteAsync(id("stock/excessive_magical_wood"),unused -> {
                throw new IllegalStateException("The command did not share its calculation");
            });
            return false;
        }
        if(!query.isDone())return false;
        query.join();
        var material=MaterialReload.get(world.level.getServer().getResourceManager());
        var price=material.acquisitionQuote(id("stock/excessive_magical_wood")).orElseThrow();
        check(price.workRecipe().isPresent() && price.unitCost().isPresent(),"Incomplete detailed quote");
        world.result.put("command_work",price.unitCost().get());
        world.result.put("ticks_during_query",ticks-1);
        var plain=world.build(ToolKind.PICKAXE,"iron_pickaxe_head","oak_pickaxe_handle","wooden_tool_binding");
        var advanced=world.build(ToolKind.PICKAXE,"manyullyn_pickaxe_head","oak_pickaxe_handle","wooden_tool_binding");
        for (var source:List.of("forgebound_integration:flux_cell","mekanism:energy_tablet","powah:battery_starter"))
            checkCell(plain,advanced,source);
        return true;
    }

    private IEnergyStorage energy(ItemStack stack){
        return Objects.requireNonNull(stack.getCapability(Capabilities.EnergyStorage.ITEM),"No energy capability on "+stack);
    }

    private void checkCell(ItemStack basic,ItemStack advanced,String name) throws Exception {
        var cell=WorldChecks.item(name);
        cell.set(DataComponents.CUSTOM_NAME,Component.literal("QA "+name));
        var fuel=energy(cell);
        for(int i=0;i<128 && fuel.getEnergyStored()<4000;i++) if(fuel.receiveEnergy(4000-fuel.getEnergyStored(),false)<=0) break;
        int before=fuel.getEnergyStored();
        check(before>500,"Could not charge "+name);
        int capacity=fuel.getMaxEnergyStored();
        var plain=basic;
        if(capacity/1000>basic.getMaxDamage()){
            checkRejection(basic,cell,"flux_durability");
            plain=advanced;
        }
        var installed=world.modify(plain,cell);
        check(energy(installed).getEnergyStored()==before,"Lost charge installing "+name);
        checkRejection(installed,cell,"flux_replacement");
        var player=world.player;
        player.getInventory().clearContent();
        player.setItemInHand(InteractionHand.MAIN_HAND,installed);
        var pos=world.bench.south();
        world.place(pos,"minecraft:stone");
        check(player.gameMode.destroyBlock(pos),"Break failed");
        int after=energy(installed).getEnergyStored();
        check(after>0 && after<before && installed.getDamageValue()==0,"Energy payment or wear mismatch "+name);
        player.getInventory().clearContent();
        var station=(AssemblyMenu)world.menu(world.bench);
        check(station.clickMenuButton(player,2),"Select maintenance");
        station.getSlot(0).set(installed.copy());
        station.getSlot(1).set(new ItemStack(Items.WET_SPONGE));
        if(!station.getSlot(AssemblyMenu.RESULT_SLOT).hasItem()) check(station.clickMenuButton(player,10),"Select flux");
        station.createResult();
        check(energy(station.getSlot(0).getItem()).getEnergyStored()==after,"Preview changed battery");
        var stripped=station.quickMoveStack(player,AssemblyMenu.RESULT_SLOT);
        check(!stripped.isEmpty() && stripped.getCapability(Capabilities.EnergyStorage.ITEM)==null
                && ForgeboundApi.modifiers(world.level,stripped).equals(ForgeboundApi.modifiers(world.level,plain)),"Removal failed "+name);
        var returned=player.getInventory().items.stream().filter(s->s.is(cell.getItem())).toList();
        check(returned.size()==1 && returned.getFirst().getCount()==1 && returned.getFirst().getHoverName().equals(cell.getHoverName())
                && energy(returned.getFirst()).getEnergyStored()==after,"Returned battery changed "+name);
        world.result.put(name,Map.of("initial_fe",before,"cost",before-after,"returned_fe",after,"wear",stripped.getDamageValue(),
                "capacity",capacity,"rejected_on_iron",plain==advanced,"max_damage",plain.getMaxDamage(),"equal_capacity_rejected",true));
    }

    private void checkRejection(ItemStack gear,ItemStack cell,String reason) throws Exception {
        var menu=(AssemblyMenu)world.menu(world.bench);
        check(menu.clickMenuButton(world.player,2),"Select maintenance");
        menu.getSlot(0).set(gear.copy());
        menu.getSlot(1).set(cell.copy());
        var detail=(java.util.Optional<?>)CatalogChecks.get(menu,"servicePreview");
        check(detail.isPresent() && ((Component)detail.get()).getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents text
                && text.getKey().equals("container.forgebound.preview."+reason),"Battery rejection detail "+detail);
        check(menu.quickMoveStack(world.player,AssemblyMenu.RESULT_SLOT).isEmpty()
                && ItemStack.matches(gear,menu.getSlot(0).getItem()) && ItemStack.matches(cell,menu.getSlot(1).getItem()),
                "Rejected battery was consumed");
    }
}
