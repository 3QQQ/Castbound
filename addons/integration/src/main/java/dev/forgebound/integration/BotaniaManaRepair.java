package dev.forgebound.integration;

import com.mojang.serialization.MapCodec;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.AttachedUpgradeItems;
import dev.forgebound.equipment.EquipmentContent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.ItemCapability;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.conditions.ICondition;
import net.neoforged.neoforge.event.entity.player.ItemTooltipEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.lang.reflect.Method;

/** Pays existing timed repairs through Botania, including an optional attached Mana Tablet. */
final class BotaniaManaRepair {
    private static final ResourceLocation MANA = ResourceLocation.parse("botania:mana");
    private static final ResourceLocation REPAIR = ResourceLocation.fromNamespaceAndPath(Integration.ID,"botania_mana_repair");
    private static final ResourceLocation SOCKET = ResourceLocation.fromNamespaceAndPath(Integration.ID,"botania_mana_socket");
    private static final DeferredRegister<MapCodec<? extends ICondition>> CONDITIONS =
            DeferredRegister.create(NeoForgeRegistries.Keys.CONDITION_CODECS,Integration.ID);

    private BotaniaManaRepair() {}

    static void register(IEventBus bus) {
        CONDITIONS.register("botania_mana_available",() -> Available.CODEC);
        CONDITIONS.register(bus);
        ForgeboundApi.registerTrait(REPAIR,new ForgeboundApi.Trait() {});
        ForgeboundApi.registerEquipmentListener(REPAIR,new ForgeboundApi.EquipmentListener() {
            @Override public boolean tryPayForRepair(ForgeboundApi.RepairPayment payment) { return pay(payment); }
        });
        NeoForge.EVENT_BUS.addListener((ItemTooltipEvent event) -> {
            var api=Native.API;
            if (api!=null) AttachedUpgradeItems.appendNativeTooltip(event,SOCKET,item -> api.tabletType().isInstance(item.getItem()));
        });
    }

    private static boolean pay(ForgeboundApi.RepairPayment payment) {
        var api=Native.API;
        int perWear=payment.cost().getOrDefault(MANA,0);
        long amount=(long)perWear*payment.restoredWear();
        if (api==null || payment.cost().size()!=1 || amount<=0 || amount>Integer.MAX_VALUE) return false;
        var gear=payment.gear();
        var kind=EquipmentContent.gearKind(gear);
        if (kind==null) return false;
        var player=payment.player();
        var registries=player.registryAccess();
        var tablet=AttachedUpgradeItems.getActive(player.serverLevel(),gear,SOCKET);
        try {
            if (api.tabletType().isInstance(tablet.getItem())) {
                var charge=tablet.getCapability(api.capability());
                if (charge!=null && !(boolean)api.noExport().invoke(charge) && (boolean)api.canExport().invoke(charge,gear)) {
                    int remaining=(int)api.getMana().invoke(charge);
                    if (remaining>=amount) {
                        if ((boolean)api.creativeTablet().invoke(null,tablet)) return true;
                        var spent=tablet.copy();
                        var copiedCharge=spent.getCapability(api.capability());
                        if (copiedCharge==null) return false;
                        api.addMana().invoke(copiedCharge,-(int)amount);
                        return (int)api.getMana().invoke(copiedCharge)==remaining-amount
                                && AttachedUpgradeItems.replace(registries,gear,SOCKET,tablet,spent);
                    }
                }
            }
            var handler=api.instance().invoke(null);
            var request=kind.isPlateArmor() ? api.requestMana() : api.requestToolMana();
            return (boolean)request.invoke(handler,gear,player,(int)amount,true);
        } catch (ReflectiveOperationException failure) {
            throw new IllegalStateException("Could not settle a repair through Botania's mana API",failure);
        }
    }

    private record Available() implements ICondition {
        private static final MapCodec<Available> CODEC = MapCodec.unit(new Available());
        @Override public boolean test(IContext context) { return Native.API!=null; }
        @Override public MapCodec<Available> codec() { return CODEC; }
    }

    private record Native(ItemCapability<?,Void> capability,Class<?> tabletType,Method instance,Method requestMana,Method requestToolMana,
                          Method getMana,Method addMana,Method noExport,Method canExport,Method creativeTablet) {
        private static final Native API = link();

        @SuppressWarnings("unchecked")
        private static Native link() {
            if (!ModList.get().isLoaded("botania")) return null;
            try {
                var handler=Class.forName("velrondevs.botania.api.mana.ManaItemHandler");
                var manaItem=Class.forName("velrondevs.botania.api.mana.ManaItem");
                var tablet=Class.forName("velrondevs.botania.common.item.ManaTabletItem");
                var capability=(ItemCapability<?,Void>)Class.forName("velrondevs.botania.api.BotaniaCapabilities").getField("MANA_ITEM").get(null);
                var arguments=new Class<?>[]{ItemStack.class,Player.class,int.class,boolean.class};
                return new Native(capability,tablet,handler.getMethod("instance"),handler.getMethod("requestManaExact",arguments),
                        handler.getMethod("requestManaExactForTool",arguments),manaItem.getMethod("getMana"),
                        manaItem.getMethod("addMana",int.class),manaItem.getMethod("isNoExport"),
                        manaItem.getMethod("canExportManaToItem",ItemStack.class),tablet.getMethod("isStackCreative",ItemStack.class));
            } catch (ReflectiveOperationException | LinkageError unavailable) {
                return null;
            }
        }
    }
}
