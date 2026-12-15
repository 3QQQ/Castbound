package dev.forgebound.integration;

import com.mojang.logging.LogUtils;
import com.mojang.serialization.MapCodec;
import dev.forgebound.api.v1.ForgeboundApi;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.conditions.ICondition;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.lang.reflect.Method;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Adapts native inventory Vis payments to the shared equipment repair scheduler. */
final class ThaumicRepair {
    private static final ResourceLocation PAYMENT = id(Integration.ID, "wand_vis");
    private static final List<String> PRIMALS = List.of("aer", "ignis", "aqua", "terra", "ordo", "perditio");
    private static final DeferredRegister<MapCodec<? extends ICondition>> CONDITIONS =
            DeferredRegister.create(NeoForgeRegistries.Keys.CONDITION_CODECS, Integration.ID);
    private static boolean available;

    private ThaumicRepair() {}

    static void register(IEventBus bus) {
        var sources = new ArrayList<VisSource>(2);
        add(sources, "thaumcraft", ThaumicRepair::thaumcraft);
        add(sources, "thaumaturge", ThaumicRepair::thaumaturge);
        available = !sources.isEmpty();
        CONDITIONS.register("wand_vis", () -> Available.CODEC);
        CONDITIONS.register(bus);

        var nativeSources = List.copyOf(sources);
        ForgeboundApi.registerEquipmentListener(PAYMENT, new ForgeboundApi.EquipmentListener() {
            @Override public boolean tryPayForRepair(ForgeboundApi.RepairPayment payment) {
                return nativeSources.stream().anyMatch(source -> source.pay(payment.player(), payment.cost()));
            }

            @Override public Optional<Component> repairAmountText(ResourceLocation resource,int amount) {
                return Integration.ID.equals(resource.getNamespace()) && PRIMALS.contains(resource.getPath())
                        ? Optional.of(Component.literal(BigDecimal.valueOf(amount,2).stripTrailingZeros().toPlainString()))
                        : Optional.empty();
            }
        });
    }

    private static void add(List<VisSource> sources, String mod, Loader load) {
        if (!ModList.get().isLoaded(mod)) return;
        try {
            sources.add(load.create());
        } catch (ReflectiveOperationException | LinkageError error) {
            LogUtils.getLogger().warn("Forgebound could not link {}'s Vis payment API", mod, error);
        }
    }

    private static VisSource thaumcraft() throws ReflectiveOperationException {
        var payments = Class.forName("dev.tc4port.thaumcraft.api.vis.InventoryVisPayments");
        var key = Class.forName("dev.tc4port.thaumcraft.api.aspect.AspectId").getConstructor(ResourceLocation.class);
        var aspects = new HashMap<ResourceLocation,Object>();
        for (String aspect : PRIMALS) aspects.put(id(Integration.ID, aspect), key.newInstance(id("thaumcraft", aspect)));
        return new VisSource(payments.getMethod("consumeFromInventory", Player.class, Map.class, boolean.class), Map.copyOf(aspects));
    }

    private static VisSource thaumaturge() throws ReflectiveOperationException {
        String root = "com.leclowndu93150.thaumaturge.";
        var payments = Class.forName(root + "content.wands.WandVisHelper");
        var keys = Class.forName(root + "api.aspect.TTAspects");
        var aspects = new HashMap<ResourceLocation,Object>();
        for (String aspect : PRIMALS) {
            aspects.put(id(Integration.ID, aspect), keys.getField(aspect.toUpperCase(java.util.Locale.ROOT)).get(null));
        }
        return new VisSource(payments.getMethod("consumeSpecificFromHotbar", Player.class, Map.class, boolean.class), Map.copyOf(aspects));
    }

    private record VisSource(Method consume, Map<ResourceLocation,Object> aspects) {
        boolean pay(Player player, Map<ResourceLocation,Integer> cost) {
            if (!aspects.keySet().containsAll(cost.keySet())) return false;
            var nativeCost = new HashMap<Object,Integer>(cost.size());
            cost.forEach((key, amount) -> nativeCost.put(aspects.get(key), amount));
            try {
                return (boolean)consume.invoke(null, player, nativeCost, true);
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException("Could not settle the wand Vis payment", error);
            }
        }
    }

    @FunctionalInterface
    private interface Loader {
        VisSource create() throws ReflectiveOperationException;
    }

    private record Available() implements ICondition {
        private static final MapCodec<Available> CODEC = MapCodec.unit(new Available());
        @Override public boolean test(IContext context) { return available; }
        @Override public MapCodec<Available> codec() { return CODEC; }
    }

    private static ResourceLocation id(String namespace, String path) {
        return ResourceLocation.fromNamespaceAndPath(namespace, path);
    }
}
