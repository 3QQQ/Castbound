package dev.forgebound.integration;

import com.mojang.logging.LogUtils;
import com.mojang.serialization.MapCodec;
import dev.forgebound.api.v1.ForgeboundApi;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.RangedAttribute;
import net.minecraft.world.entity.player.Player;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.conditions.ICondition;
import net.neoforged.neoforge.event.entity.EntityAttributeModificationEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/** Supplies the same worn mana discount to Ars Nouveau's cast check and actual mana payment. */
final class ArsSpellDiscount {
    private static final DeferredRegister<Attribute> ATTRIBUTES = DeferredRegister.create(Registries.ATTRIBUTE, Integration.ID);
    private static final DeferredRegister<MapCodec<? extends ICondition>> CONDITIONS =
            DeferredRegister.create(NeoForgeRegistries.Keys.CONDITION_CODECS, Integration.ID);

    private static final DeferredHolder<Attribute, Attribute> DISCOUNT = ATTRIBUTES.register(
            "ars_spell_discount", () -> new RangedAttribute("attribute.forgebound_integration.ars_spell_discount", 0, 0, 4096).setSyncable(true));
    private static boolean available;

    private ArsSpellDiscount() {}

    static void register(IEventBus bus) {
        ForgeboundApi.registerTrait(id("mana"), new ForgeboundApi.Trait() {});
        ForgeboundApi.registerTrait(id("ars_spell_discount"), new ForgeboundApi.Trait() {});
        CONDITIONS.register("ars_spell_discount", () -> Available.CODEC);
        CONDITIONS.register(bus);
        if (!ModList.get().isLoaded("ars_nouveau")) return;
        ATTRIBUTES.register(bus);
        bus.addListener(ArsSpellDiscount::attach);
        try {
            var event = Class.forName("com.hollingsworth.arsnouveau.api.event.SpellCostCalcEvent");
            var before = Class.forName(event.getName() + "$Pre").asSubclass(Event.class);
            var after = Class.forName(event.getName() + "$Post").asSubclass(Event.class);
            var context = event.getField("context");
            var bridge = new CostEvent(context, event.getField("currentCost"), context.getType().getMethod("getUnwrappedCaster"));
            NeoForge.EVENT_BUS.addListener(EventPriority.LOW, before, bridge::apply);
            NeoForge.EVENT_BUS.addListener(EventPriority.LOW, after, bridge::apply);
            available = true;
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            LogUtils.getLogger().warn("Forgebound could not register with the Ars Nouveau spell cost API", unavailable);
        }
    }

    private static void attach(EntityAttributeModificationEvent event) { event.add(EntityType.PLAYER, DISCOUNT); }

    private record CostEvent(Field context, Field cost, Method caster) {
        void apply(Event event) {
            try {
                if (!(caster.invoke(context.get(event)) instanceof Player player)) return;
                if (player instanceof ServerPlayer server) WornAttributeRules.refresh(server);
                var attribute = player.getAttribute(DISCOUNT);
                if (attribute == null) return;
                int discount = (int) attribute.getValue();
                if (discount > 0) cost.setInt(event, Math.max(0, cost.getInt(event) - discount));
            } catch (ReflectiveOperationException error) {
                throw new IllegalStateException("Could not apply the Ars Nouveau spell cost discount", error);
            }
        }
    }

    private record Available() implements ICondition {
        private static final MapCodec<Available> CODEC = MapCodec.unit(new Available());
        @Override public boolean test(IContext context) { return available; }
        @Override public MapCodec<Available> codec() { return CODEC; }
    }

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(Integration.ID, path); }
}
