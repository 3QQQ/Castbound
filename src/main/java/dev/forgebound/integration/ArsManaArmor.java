package dev.forgebound.integration;

import com.mojang.logging.LogUtils;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.EquipmentContent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.AddPackFindersEvent;

import java.lang.reflect.Method;
import java.util.Map;

/** Uses the apparatus' own reagent checks and prices with Forgebound's paid upgrade state. */
public final class ArsManaArmor {
    private static final ResourceLocation MAGEBLOOM = id("magebloom_mana");
    private static final ResourceLocation MANA = ResourceLocation.fromNamespaceAndPath("ars_nouveau","mana");
    private static final ResourceLocation MANA_REGEN = ResourceLocation.fromNamespaceAndPath("ars_nouveau","mana_regen");
    private static final ResourceLocation SPELL_DAMAGE = ResourceLocation.fromNamespaceAndPath("ars_nouveau","spell_damage");
    private static final Map<ResourceLocation,ResourceLocation> UPGRADES = Map.of(
            ResourceLocation.fromNamespaceAndPath("ars_nouveau","mana_boost"),id("ars_mana_boost"),
            ResourceLocation.fromNamespaceAndPath("ars_nouveau","mana_regen"),id("ars_mana_regen"));

    private ArsManaArmor() {}

    static void register(IEventBus bus) {
        ForgeboundApi.registerTrait(MAGEBLOOM,new ForgeboundApi.Trait() {});
        UPGRADES.values().forEach(trait -> ForgeboundApi.registerTrait(trait,new ForgeboundApi.Trait() {}));
        if (!ModList.get().isLoaded("ars_nouveau")) return;
        try {
            var registry = Class.forName("com.hollingsworth.arsnouveau.setup.registry.CapabilityRegistry");
            var getMana = registry.getMethod("getMana",LivingEntity.class);
            var bridge = new ManaPayment(getMana,getMana.getReturnType().getMethod("getCurrentMana"),
                    getMana.getReturnType().getMethod("removeMana",double.class));
            ForgeboundApi.registerEquipmentListener(id("ars_mana"),new ForgeboundApi.EquipmentListener() {
                @Override public boolean tryPayForRepair(ForgeboundApi.RepairPayment payment) { return bridge.pay(payment); }
            });
            bus.addListener(ArsManaArmor::addShields);
        } catch (ReflectiveOperationException | LinkageError error) {
            LogUtils.getLogger().warn("Castbound could not link the Ars Nouveau equipment mana API",error);
        }
    }

    private static void addShields(AddPackFindersEvent event) {
        if (event.getPackType() == PackType.SERVER_DATA && BuiltInRegistries.MOB_EFFECT.containsKey(MANA_REGEN)
                && BuiltInRegistries.MOB_EFFECT.containsKey(SPELL_DAMAGE)) {
            event.addPackFinders(dev.forgebound.Forgebound.id("compat/ars_enchanter_shield"),PackType.SERVER_DATA,
                    Component.literal("Castbound Enchanter's Shield"),PackSource.BUILT_IN,true,Pack.Position.BOTTOM);
        }
    }

    private record ManaPayment(Method capability, Method current, Method remove) {
        boolean pay(ForgeboundApi.RepairPayment payment) {
            var cost = payment.cost();
            if (cost.size() != 1 || !cost.containsKey(MANA) || payment.player().getUseItem() == payment.gear()) return false;
            try {
                var mana = capability.invoke(null,payment.player());
                int amount = cost.get(MANA);
                if (mana == null || ((Number)current.invoke(mana)).doubleValue() < amount) return false;
                remove.invoke(mana,(double)amount);
                return true;
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException("Could not settle equipment repair with native mana",error);
            }
        }
    }

    public static boolean managed(ItemStack stack,ResourceKey<Enchantment> enchantment) {
        var kind = EquipmentContent.gearKind(stack);
        return kind != null && kind.isPlateArmor() && UPGRADES.containsKey(enchantment.location())
                && EnchantmentHelper.getEnchantmentsForCrafting(stack).entrySet().stream()
                .noneMatch(entry -> entry.getKey().is(enchantment));
    }

    public static int level(ItemStack stack,ResourceKey<Enchantment> enchantment) {
        return EquipmentContent.installedTraitUpgrade(stack,UPGRADES.get(enchantment.location()));
    }

    public static boolean accepts(Level world,ItemStack stack,ResourceKey<Enchantment> enchantment,int level) {
        return level == level(stack,enchantment)+1 && EquipmentContent.isWorkingGear(stack)
                && (!(world instanceof ServerLevel server)
                || EquipmentContent.canApplyExternalUpgrade(server,stack,UPGRADES.get(enchantment.location())));
    }

    public static ItemStack apply(ItemStack stack,ItemStack preview,ResourceKey<Enchantment> enchantment,int level) {
        var world = Integration.nativeCraftingLevel();
        if (world == null) return preview;
        if (!accepts(world,stack,enchantment,level)) return stack.copyWithCount(1);
        var result = EquipmentContent.externalUpgradeResult(world,stack,UPGRADES.get(enchantment.location()));
        return result.isEmpty() ? stack.copyWithCount(1) : result;
    }

    private static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(Integration.ID,path);
    }
}
