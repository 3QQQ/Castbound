package example.forgebound.survey;

import dev.forgebound.api.v1.ForgeboundApi;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

@Mod(SurveyAddon.ID)
@EventBusSubscriber(modid = SurveyAddon.ID)
public final class SurveyAddon {
    static final String ID = "forgebound_sdk_sample";

    public SurveyAddon() {
        ForgeboundApi.requireCompatible(1, 1);
        ForgeboundApi.registerWorkshopContent(ID, 100);
        ForgeboundApi.registerTrait(id("survey"), new ForgeboundApi.Trait() {
            @Override
            public void afterMining(ForgeboundApi.Mining context) {
                if (context.block().is(BlockTags.MINEABLE_WITH_PICKAXE)) {
                    context.player().addEffect(new MobEffectInstance(MobEffects.DIG_SPEED, 80, 0));
                }
            }

            @Override
            public void afterMelee(ForgeboundApi.Melee context) {
                if (context.target().isAlive()) context.target().addEffect(new MobEffectInstance(MobEffects.GLOWING, 60, 0));
            }
        });
        ForgeboundApi.registerPartSprite(id("survey_pickaxe_head"), ResourceLocation.withDefaultNamespace("item/amethyst_shard"));
        ForgeboundApi.registerMaterialAlias(id("survey_copper"), id("survey_copper"),
                ResourceLocation.parse("forgebound:copper_element_reference"));
    }

    @SubscribeEvent
    public static void command(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("forgebound_sdk_sample").executes(context -> {
            var catalog = ForgeboundApi.catalog(context.getSource().getLevel());
            var evaluation = catalog.evaluate(id("survey_copper"), id("survey_profile"), ignored -> false);
            var durability = evaluation.stats().get("durability");
            context.getSource().sendSuccess(() -> Component.translatable(ID + ".report", ForgeboundApi.version().toString(),
                    catalog.preset().toString(), durability == null ? "?" : durability.result()), false);
            if (ForgeboundApi.version().supports(1,5)) {
                var traits = catalog.partTraits(id("survey_pickaxe"),0,id("survey_pickaxe_head"));
                traits.ifPresent(levels -> context.getSource().sendSuccess(() ->
                        Component.translatable(ID + ".traits", levels.getOrDefault(id("survey"),0)), false));
            }
            return durability == null ? 0 : 1;
        }));
    }

    private static ResourceLocation id(String name) { return ResourceLocation.fromNamespaceAndPath(ID, name); }
}
