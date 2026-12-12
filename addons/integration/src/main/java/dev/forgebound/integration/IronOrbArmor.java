package dev.forgebound.integration;

import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.ExternalUpgradeState;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.server.ServerLifecycleHooks;

import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

/** Lets Iron's own anvil and attribute handler use portable Forgebound orb receipts. */
public final class IronOrbArmor {
    public static final ResourceLocation UPGRADE = ResourceLocation.fromNamespaceAndPath(Integration.ID,"irons_upgrade_orb");
    private static final ResourceKey<Registry<Object>> TYPES = ResourceKey.createRegistryKey(nativeId("upgrade_orb_type"));
    private static final ResourceLocation ORB_TYPE = nativeId("upgrade_orb_type");
    private static final ResourceLocation NATIVE_DATA = nativeId("upgrade_data");

    private IronOrbArmor() {}

    static void register() { ForgeboundApi.registerTrait(UPGRADE,new ForgeboundApi.Trait() {}); }

    public static boolean managed(ItemStack stack) {
        return EquipmentContent.externalUpgradeState(stack,UPGRADE).isPresent();
    }

    public static boolean hasVisibleOrbs(ItemStack stack) {
        return managed(stack) && IronUpgradeViews.attributeRank(stack,UPGRADE) > 0;
    }

    public static Object nativeView(ItemStack stack) {
        if (value(stack,NATIVE_DATA) != null) return null;
        var saved = EquipmentContent.externalUpgradeState(stack,UPGRADE).orElse(null);
        if (saved == null) return null;
        int active = IronUpgradeViews.attributeRank(stack,UPGRADE);
        if (active <= 0) return null;
        var registries = registryAccess();
        if (registries == null) return null;
        var types = registries.registry(TYPES).orElse(null);
        if (types == null) return null;
        var nativeLevels = new HashMap<Holder<Object>,Integer>();
        // Migrated provider ranks can outnumber the ranks paid at the workshop.
        int suspended = Math.max(0,EquipmentContent.installedTraitUpgrade(stack,UPGRADE) - active);
        var ranks = suspended == 0 ? saved.levels() : new TreeMap<>(saved.levels());
        long remaining = suspended == 0 ? Long.MAX_VALUE : ranks.values().stream().mapToLong(Integer::longValue).sum() - suspended;
        for (var entry : ranks.entrySet()) {
            if (remaining <= 0) break;
            var type = types.getHolder(entry.getKey()).orElse(null);
            if (type == null) continue;
            int rank = (int) Math.min(remaining,entry.getValue());
            nativeLevels.put(type,rank);
            remaining -= rank;
        }
        if (nativeLevels.isEmpty()) return null;
        try {
            return Native.DATA.newInstance(Map.copyOf(nativeLevels),saved.slot());
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Could not read Iron's upgrade data",error);
        }
    }

    public static boolean isOrb(ItemStack stack) {
        return value(stack,ORB_TYPE) instanceof ResourceKey<?>;
    }

    public static ItemStack applied(ItemStack base,ItemStack orb,ItemStack preview) {
        var world = Integration.nativeCraftingLevel();
        if (world == null) return preview;
        if (!(value(orb,ORB_TYPE) instanceof ResourceKey<?> key)) return preview;
        var next = state(value(preview,NATIVE_DATA));
        if (next == null) return preview;

        var visible = state(value(base,NATIVE_DATA));
        if (visible == null) visible = state(nativeView(base));
        var expected = new TreeMap<>(visible == null ? Map.<ResourceLocation,Integer>of() : visible.levels());
        expected.merge(key.location(),1,Math::addExact);
        if (!expected.equals(next.levels())) return preview;

        var committed = EquipmentContent.externalUpgradeResult(world,base,UPGRADE);
        if (committed.isEmpty()) return ItemStack.EMPTY;
        var previous = EquipmentContent.externalUpgradeState(base,UPGRADE).orElse(visible);
        var levels = new TreeMap<>(previous == null ? Map.<ResourceLocation,Integer>of() : previous.levels());
        levels.merge(key.location(),1,Math::addExact);
        BuiltInRegistries.DATA_COMPONENT_TYPE.getOptional(NATIVE_DATA).ifPresent(committed::remove);
        EquipmentContent.setExternalUpgradeState(committed,UPGRADE,new ExternalUpgradeState(next.slot(),levels));
        return committed;
    }

    public static ItemStack shriven(ItemStack preview) {
        var world = Integration.nativeCraftingLevel();
        return world == null ? preview : EquipmentContent.removeExternalUpgrade(world,preview,UPGRADE);
    }

    private static ExternalUpgradeState state(Object data) {
        if (data == null) return null;
        try {
            var levels = new TreeMap<ResourceLocation,Integer>();
            var nativeLevels = (Map<?,?>)Native.LEVELS.invoke(data);
            nativeLevels.forEach((key,rank) -> {
                if (key instanceof Holder<?> holder && rank instanceof Integer count && count > 0)
                    holder.unwrapKey().ifPresent(id -> levels.put(id.location(),count));
            });
            return new ExternalUpgradeState((String)Native.SLOT.invoke(data),levels);
        } catch (ReflectiveOperationException error) {
            throw new IllegalStateException("Could not write Iron's upgrade data",error);
        }
    }

    private static Object value(ItemStack stack,ResourceLocation id) {
        return BuiltInRegistries.DATA_COMPONENT_TYPE.getOptional(id).map(stack::get).orElse(null);
    }

    private static RegistryAccess registryAccess() {
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server != null && server.isSameThread()) return server.registryAccess();
        if (FMLEnvironment.dist == Dist.CLIENT) {
            var access = ClientRegistries.current();
            if (access != null) return access;
        }
        return server == null ? null : server.registryAccess();
    }

    private static ResourceLocation nativeId(String path) { return ResourceLocation.fromNamespaceAndPath("irons_spellbooks",path); }

    private static final class Native {
        private static final Constructor<?> DATA;
        private static final Method LEVELS;
        private static final Method SLOT;

        static {
            try {
                var type = Class.forName("io.redspace.ironsspellbooks.api.item.UpgradeData");
                DATA = type.getConstructor(Map.class,String.class);
                LEVELS = type.getMethod("upgrades");
                SLOT = type.getMethod("upgradedSlot");
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException("Could not link Iron's upgrade data",error);
            }
        }
    }

    private static final class ClientRegistries {
        static RegistryAccess current() {
            var clientLevel = net.minecraft.client.Minecraft.getInstance().level;
            return clientLevel == null ? null : clientLevel.registryAccess();
        }
    }
}
