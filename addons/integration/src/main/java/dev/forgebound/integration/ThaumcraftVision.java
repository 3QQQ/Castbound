package dev.forgebound.integration;

import com.mojang.serialization.MapCodec;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.EquipmentActions;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.MaterialTraits;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.conditions.ICondition;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.util.Map;
import java.util.Optional;

/** Applies thaumic armor effects through the providers' synchronized player attributes. */
final class ThaumcraftVision {
    private static final ResourceLocation SENSES = id(Integration.ID, "thaumic_senses");
    private static final ResourceLocation VISION = id(Integration.ID, "thaumic_vision");
    private static final ResourceLocation EMBROIDERY = id(Integration.ID, "vis_embroidery");
    private static final ResourceLocation OVERLAY = id("thaumcraft", "goggles_overlay");
    private static final ResourceLocation REVEALING = id("thaumcraft", "aura_revealing");
    private static final ResourceLocation THAUMCRAFT_COST = id("thaumcraft", "wand_vis_cost_multiplier");
    private static final ResourceLocation THAUMATURGE_DISCOUNT = id("thaumaturge", "vis_discount");
    private static final DeferredRegister<MapCodec<? extends ICondition>> CONDITIONS =
            DeferredRegister.create(NeoForgeRegistries.Keys.CONDITION_CODECS, Integration.ID);

    private ThaumcraftVision() {}

    static void register(IEventBus bus) {
        ForgeboundApi.registerTrait(SENSES, new ForgeboundApi.Trait() {});
        ForgeboundApi.registerTrait(VISION, new ForgeboundApi.Trait() {});
        ForgeboundApi.registerTrait(EMBROIDERY, new ForgeboundApi.Trait() {});
        RunicArmor.register();
        MaterialReload.<MaterialTraits.TraitDetails>registerData(id(Integration.ID,"thaumic_armor_details"),
                (packs,catalog) -> ThaumcraftVision::describe);
        CONDITIONS.register("thaumcraft_vision", () -> Available.CODEC);
        CONDITIONS.register("thaumic_revealing", () -> RevealingAvailable.CODEC);
        CONDITIONS.register("vis_embroidery", () -> EmbroideryAvailable.CODEC);
        CONDITIONS.register(bus);
        if (ModList.get().isLoaded("thaumcraft") || ModList.get().isLoaded("thaumaturge"))
            NeoForge.EVENT_BUS.addListener(EventPriority.HIGH,ThaumcraftVision::tick);
    }

    private record Available() implements ICondition {
        private static final MapCodec<Available> CODEC = MapCodec.unit(new Available());

        @Override public boolean test(IContext context) {
            return BuiltInRegistries.ATTRIBUTE.containsKey(OVERLAY) && BuiltInRegistries.ATTRIBUTE.containsKey(REVEALING);
        }

        @Override public MapCodec<Available> codec() { return CODEC; }
    }

    private record RevealingAvailable() implements ICondition {
        private static final MapCodec<RevealingAvailable> CODEC = MapCodec.unit(new RevealingAvailable());
        @Override public boolean test(IContext context) {
            return new Available().test(context) || BuiltInRegistries.ATTRIBUTE.containsKey(THAUMATURGE_DISCOUNT);
        }
        @Override public MapCodec<RevealingAvailable> codec() { return CODEC; }
    }

    private record EmbroideryAvailable() implements ICondition {
        private static final MapCodec<EmbroideryAvailable> CODEC = MapCodec.unit(new EmbroideryAvailable());
        @Override public boolean test(IContext context) {
            return canDiscountVis();
        }
        @Override public MapCodec<EmbroideryAvailable> codec() { return CODEC; }
    }

    private static Optional<Component> describe(ResourceLocation trait,int rank) {
        if (trait.equals(EMBROIDERY)) return Optional.of(canDiscountVis()
                ? Component.translatable("tooltip.forgebound_integration.vis_embroidery",discountPoints(rank)+"%")
                : Component.translatable("tooltip.forgebound_integration.worn_unavailable"));
        if (trait.equals(RunicArmor.UPGRADE)) return Optional.of(RunicArmor.available()
                ? Component.translatable("tooltip.forgebound_integration.runic_capacity",RunicArmor.capacity(rank))
                : Component.translatable("tooltip.forgebound_integration.worn_unavailable"));
        return Optional.empty();
    }

    private static boolean canDiscountVis() {
        return BuiltInRegistries.ATTRIBUTE.containsKey(THAUMCRAFT_COST)
                || BuiltInRegistries.ATTRIBUTE.containsKey(THAUMATURGE_DISCOUNT);
    }

    private static int discountPoints(long rank) { return Math.clamp(rank,0,100); }

    private static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        boolean active = player.isAlive() && !player.isSpectator();
        var head = player.getItemBySlot(EquipmentSlot.HEAD);
        var overlay = attribute(player, OVERLAY);
        var revealing = attribute(player, REVEALING);
        if (overlay != null || revealing != null) {
            var traits = active && EquipmentContent.isWorkingGear(head)
                    ? ForgeboundApi.traitLevels(player.serverLevel(), head) : Map.<ResourceLocation,Integer>of();
            boolean vision = traits.containsKey(VISION);
            update(overlay, VISION, vision ? 1 : 0, AttributeModifier.Operation.ADD_VALUE);
            update(revealing, VISION, vision || traits.containsKey(SENSES) ? 1 : 0, AttributeModifier.Operation.ADD_VALUE);
        }
        var cost = attribute(player, THAUMCRAFT_COST);
        var discount = attribute(player, THAUMATURGE_DISCOUNT);
        var runic = attribute(player, RunicArmor.THAUMCRAFT_CAPACITY);
        if (cost == null && discount == null && runic == null) return;
        long points = 0;
        long shield = 0;
        if (active) {
            for (var stack : EquipmentActions.armor(player).toList()) {
                var worn = ForgeboundApi.traitLevels(player.serverLevel(),stack);
                points += worn.getOrDefault(EMBROIDERY,0);
                shield += worn.getOrDefault(RunicArmor.UPGRADE,0);
            }
        }
        double fraction = discountPoints(points) / 100d;
        update(cost, EMBROIDERY, -fraction, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        // Thaumaturge converts its fractional attribute to whole points by truncating.
        update(discount, EMBROIDERY, fraction == 0 ? 0 : Math.nextUp(fraction), AttributeModifier.Operation.ADD_VALUE);
        update(runic, RunicArmor.UPGRADE, RunicArmor.capacity(shield), AttributeModifier.Operation.ADD_VALUE);
    }

    private static AttributeInstance attribute(ServerPlayer player, ResourceLocation id) {
        return WornAttributeRules.attribute(player,id);
    }

    private static void update(AttributeInstance attribute, ResourceLocation id, double value, AttributeModifier.Operation operation) {
        WornAttributeRules.set(attribute,id,value,operation);
    }

    private static ResourceLocation id(String namespace, String path) {
        return ResourceLocation.fromNamespaceAndPath(namespace, path);
    }
}
