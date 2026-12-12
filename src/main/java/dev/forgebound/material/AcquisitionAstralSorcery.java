package dev.forgebound.material;

import com.google.gson.JsonElement;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Recipe;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import static dev.forgebound.material.AcquisitionRecipes.Input.consume;
import static dev.forgebound.material.AcquisitionRecipes.Input.keep;

/** Quotes the active lightwell and infusion recipes using Astral Sorcery's ordinary catalyst states. */
final class AcquisitionAstralSorcery {
    static final ResourceLocation LIGHTWELL = ResourceLocation.parse("astralsorcery:lightwell");
    static final ResourceLocation INFUSION = ResourceLocation.parse("astralsorcery:infusion");
    private static final ResourceLocation CRYSTAL_ATTRIBUTES = ResourceLocation.parse("astralsorcery:crystal_attributes");

    private AcquisitionAstralSorcery() {}

    static boolean supports(ResourceLocation serializer) {
        return LIGHTWELL.equals(serializer) || INFUSION.equals(serializer);
    }

    static void append(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes, ResourceLocation serializer,
                       AcquisitionProcessSources.Job job, Recipe<?> nativeRecipe,
                       Function<JsonElement, List<AcquisitionResource>> choices) {
        try {
            if (LIGHTWELL.equals(serializer)) lightwell(routes,job,choices);
            else infusion(routes,job,nativeRecipe,choices);
        } catch(ReflectiveOperationException | LinkageError unavailable) {
            // Unsupported optional versions leave their native recipes in place.
        }
    }

    private static void lightwell(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes,
                                  AcquisitionProcessSources.Job job, Function<JsonElement,List<AcquisitionResource>> choices)
            throws ReflectiveOperationException {
        var recipe=job.recipe();
        var ingredient=recipe.get("input");
        if (ingredient==null) return;
        var fluid=AcquisitionRecipes.location(recipe.get("generated_fluid"));
        if (fluid==null || !BuiltInRegistries.FLUID.containsKey(fluid)) return;
        float production=recipe.get("production_multiplier").getAsFloat();
        float shatter=recipe.get("shatter_multiplier").getAsFloat();
        if (!Float.isFinite(production) || !Float.isFinite(shatter) || production<=0 || shatter<0) return;

        var result=new AcquisitionResource(AcquisitionResource.Kind.FLUID,fluid);
        for(var catalyst : choices.apply(ingredient)) {
            var stack=BuiltInRegistries.ITEM.get(catalyst.id()).getDefaultInstance();
            int tiers=tiers(stack);
            double rate=Math.sqrt(tiers)*production;
            int lifetime=shatter==0 ? 1 : 1+(int)(1000f*(tiers*(1f/shatter)));
            double mean=rate*lifetime;
            if (lifetime<=0 || !Double.isFinite(mean)) continue;
            var input=shatter==0 ? keep(catalyst,1) : consume(catalyst,1);
            var yield=new AcquisitionProcessSources.Amount(shatter==0?(int)Math.floor(rate):0,mean);
            AcquisitionProcessSources.emit(routes,job,List.of(input),Map.of(result,yield),job.tier(),1,
                    "lightwell/open_above/default_catalyst_tier_"+tiers);
        }
    }

    @SuppressWarnings("unchecked")
    private static int tiers(ItemStack stack) throws ReflectiveOperationException {
        var component=(DataComponentType<Object>)BuiltInRegistries.DATA_COMPONENT_TYPE.get(CRYSTAL_ATTRIBUTES);
        var state=component==null?null:stack.get(component);
        return state==null?1:Math.max(1,(int)state.getClass().getMethod("getTotalTierCount").invoke(state));
    }

    private static void infusion(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes,
                                 AcquisitionProcessSources.Job job,Recipe<?> nativeRecipe,
                                 Function<JsonElement,List<AcquisitionResource>> choices) throws ReflectiveOperationException {
        var recipe=job.recipe();
        var ingredient=recipe.get("item_input");
        if (ingredient==null) return;
        var sources=choices.apply(ingredient);
        var fluid=AcquisitionRecipes.location(recipe.get("fluid_input"));
        var output=(ItemStack)nativeRecipe.getClass().getMethod("getOutput").invoke(nativeRecipe);
        if (sources.isEmpty() || fluid==null || output.isEmpty() || !BuiltInRegistries.FLUID.containsKey(fluid)) return;
        var result=AcquisitionResource.item(BuiltInRegistries.ITEM.getKey(output.getItem()));
        var materials=new AcquisitionRecipes.Input(sources,1,false);
        var liquid=new AcquisitionResource(AcquisitionResource.Kind.FLUID,fluid);
        var yield=Map.of(result,new AcquisitionProcessSources.Amount(output.getCount(),output.getCount()));
        var infuser=Class.forName("hellfirepvp.astralsorcery.common.tile.TileInfuser");
        var positions=(Set<?>)infuser.getMethod("getLiquidOffsets").invoke(null);
        int pools=positions.size();
        double chance=recipe.get("fluid_consumption_chance").getAsFloat();
        if(pools>0 && Double.isFinite(chance) && chance>=0 && chance<=1){
            double consumed=ordinaryConsumption(pools,chance,recipe.get("consume_multiple_fluids").getAsBoolean());
            var input=new AcquisitionRecipes.Input(List.of(liquid),1000*pools,chance==0,consumed);
            AcquisitionProcessSources.emit(routes,job,List.of(materials,input),yield,job.tier(),1,
                    "starlight_infuser/pools_per_success");
        }
        if(recipe.get("accept_chalice_input").getAsBoolean()){
            var exact=(FluidStack)nativeRecipe.getClass().getMethod("getChaliceInputFluidStack").invoke(nativeRecipe);
            int amount=exact.getAmount();
            var inputs=amount>0?List.of(materials,consume(liquid,amount)):List.of(materials);
            AcquisitionProcessSources.emit(routes,job,inputs,yield,job.tier(),1,"starlight_infuser/chalice");
        }
    }

    private static double ordinaryConsumption(int pools,double chance,boolean multiple) {
        if (chance==0) return 0;
        if (!multiple) return 1000;
        // An ordinary infusion completes only when at least one pool is consumed.
        double succeeds=-Math.expm1(pools*Math.log1p(-chance));
        return 1000*pools*chance/succeeds;
    }
}
