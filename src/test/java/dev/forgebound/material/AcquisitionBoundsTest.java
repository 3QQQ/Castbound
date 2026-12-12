package dev.forgebound.material;

import net.minecraft.resources.ResourceLocation;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AcquisitionBoundsTest {
    private static AcquisitionResource item(int index) {
        return AcquisitionResource.item("test:stock_"+index);
    }

    @Test
    void costingKeepsTheCheapestValidMultiStepConversionAndRequiresTheMachine() {
        var raw=item(0);
        var saw=item(1);
        var sheet=item(2);
        var shape=item(3);
        var product=item(4);
        var routes=new LinkedHashMap<AcquisitionResource,List<AcquisitionRecipes.Route>>();
        routes.put(sheet,List.of(cut("sheet",sheet,raw,1,4,saw)));
        routes.put(shape,List.of(cut("shape",shape,sheet,1,2,saw),cut("return",shape,product,1,3,saw)));
        routes.put(product,List.of(cut("direct",product,raw,1,1,saw),cut("fitted",product,shape,2,1,saw)));
        var initial = Map.of(raw,new AcquisitionBalance.Price(2,null,8),saw,new AcquisitionBalance.Price(1,null,50));
        var quote=new AcquisitionBalance.Search(routes,initial,Map.of()).price(product);
        assertEquals(2,quote.tier());
        assertEquals(2.0,quote.costPerProduct());
        assertEquals("fitted",quote.route().id().getPath());
        org.junit.jupiter.api.Assertions.assertNull(new AcquisitionBalance.Search(routes,Map.of(raw,initial.get(raw)),Map.of()).price(product));
        org.junit.jupiter.api.Assertions.assertNull(new AcquisitionBalance.Search(routes,Map.of(saw,initial.get(saw)),Map.of()).price(product));
    }

    private static AcquisitionRecipes.Route cut(String name,AcquisitionResource output,AcquisitionResource source,
                                                int count,int products,AcquisitionResource saw) {
        return new AcquisitionRecipes.Route(ResourceLocation.parse("test:"+name),List.of(
                AcquisitionRecipes.Input.consume(source,count),AcquisitionRecipes.Input.keep(saw,1)),
                0,products,true,Set.of(output),0,1);
    }

    @Test
    void propagationMatchesRepeatedRelaxationForAlternativesCyclesAndRetainedInputs() {
        var generator = new Random(550);
        for (int test=0;test<180;test++) {
            var recipes = new LinkedHashMap<AcquisitionResource,List<AcquisitionRecipes.Route>>();
            var sources = new HashMap<AcquisitionResource,AcquisitionBalance.Price>();
            var fallback = new HashMap<AcquisitionResource,Integer>();
            int count = generator.nextInt(4,55);
            for (int i=0; i<count; i++) {
                var product = item(i);
                if (generator.nextInt(6)==0) sources.put(product,new AcquisitionBalance.Price(generator.nextInt(1,6),null,1));
                if (generator.nextInt(4)==0) fallback.put(product,generator.nextInt(1,6));
                var choices = new ArrayList<AcquisitionRecipes.Route>();
                int routes = generator.nextInt(4);
                for(int r=0;r<routes;r++) {
                    var inputs = new ArrayList<AcquisitionRecipes.Input>();
                    int slots = generator.nextInt(5);
                    for(int n=0;n<slots;n++) {
                        var options = generator.ints(0,count).distinct().limit(generator.nextInt(1,5))
                                .mapToObj(AcquisitionBoundsTest::item).toList();
                        inputs.add(generator.nextBoolean()
                                ? AcquisitionRecipes.Input.distinctSetup(options,generator.nextInt(1,options.size()+1))
                                : new AcquisitionRecipes.Input(options,generator.nextInt(1,10),generator.nextBoolean()));
                    }
                    choices.add(new AcquisitionRecipes.Route(ResourceLocation.parse("test:lane_"+i+"_"+r),
                            inputs,generator.nextInt(5),1,true,Set.of(product),0,generator.nextInt(1,6)));
                }
                recipes.put(product,choices);
            }
            var actual = AcquisitionBalance.tierBounds(recipes,sources,fallback);
            var expected = new HashMap<>(fallback);
            sources.forEach((resource,price)->expected.put(resource,price.tier()));
            boolean changed;
            do {
                changed = false;
                for (var entry : recipes.entrySet()) for (var route : entry.getValue()) {
                    int candidate = reference(route,expected);
                    if (candidate<expected.getOrDefault(entry.getKey(),6)) {
                        expected.put(entry.getKey(),candidate);
                        changed=true;
                    }
                }
            } while(changed);
            assertEquals(expected,actual.resources(),"resource tiers in graph "+test);
            for (var options:recipes.values()) for (var route:options) {
                assertEquals(reference(route,expected),actual.routes().get(route),"graph "+test+", "+route.id());
            }
        }
    }

    private static int reference(AcquisitionRecipes.Route route,Map<AcquisitionResource,Integer> tiers) {
        int stage=1;
        for (var input:route.inputs()) {
            int[] costs=input.resources().stream().mapToInt(key->tiers.getOrDefault(key,6)).sorted().toArray();
            int level=costs[input.distinct()?input.count()-1:0];
            if (level>5) return 6;
            stage=Math.max(stage,level);
        }
        return Math.min(5,Math.max(route.minimumTier(),stage+route.process()));
    }
}
