package dev.forgebound.material;

import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Collectors;

/** Several rolls can yield the same item from one substrate and mesh. */
final class SievePools {
    private SievePools() {}

    static boolean supports(ResourceLocation serializer) {
        return serializer.getNamespace().equals("exdeorum")
                && (serializer.getPath().equals("sieve") || serializer.getPath().equals("compressed_sieve"));
    }

    private record Setup(AcquisitionResource feed, AcquisitionResource mesh, int feedCount, int meshCount) {}
    private record Group(AcquisitionResource mesh, int feedCount, int meshCount, List<AcquisitionRecipes.Route> rolls) {}

    static void append(Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes,
                       Map<AcquisitionResource, List<AcquisitionRecipes.Route>> sieve) {
        sieve.forEach((output, rolls) -> {
            var target = routes.computeIfAbsent(output, unused -> new ArrayList<>());
            var setups = new LinkedHashMap<Setup, List<AcquisitionRecipes.Route>>();
            for (var roll : rolls) {
                if (roll.inputs().size() != 2 || roll.inputs().getFirst().retained() || !roll.inputs().getLast().retained()
                        || roll.outputs().size() != 1) {
                    target.add(roll);
                    continue;
                }
                var feed = roll.inputs().getFirst();
                var mesh = roll.inputs().getLast();
                for (var substrate : feed.resources()) for (var screen : mesh.resources()) {
                    var setup = new Setup(substrate, screen, feed.count(), mesh.count());
                    setups.computeIfAbsent(setup, unused -> new ArrayList<>()).add(roll);
                }
            }
            var groups = new LinkedHashMap<Group, TreeSet<AcquisitionResource>>();
            setups.forEach((setup, active) -> {
                var group = new Group(setup.mesh(), setup.feedCount(), setup.meshCount(), List.copyOf(active));
                groups.computeIfAbsent(group, unused -> new TreeSet<>()).add(setup.feed());
            });
            groups.forEach((group, feed) -> target.add(merge(group, List.copyOf(feed))));
        });
    }

    private static AcquisitionRecipes.Route merge(Group group, List<AcquisitionResource> feed) {
        var rolls = group.rolls();
        var primary = rolls.getFirst();
        var inputs = List.of(new AcquisitionRecipes.Input(feed, group.feedCount(), false),
                new AcquisitionRecipes.Input(List.of(group.mesh()), group.meshCount(), true));
        var evidence = rolls.size() == 1 ? primary.conditions() : "sieve/" + rolls.stream()
                .map(route -> route.id().toString()).collect(Collectors.joining(","));
        return new AcquisitionRecipes.Route(primary.id(), inputs, rolls.stream().mapToInt(AcquisitionRecipes.Route::process).max().orElseThrow(),
                rolls.stream().mapToInt(AcquisitionRecipes.Route::products).sum(), true, primary.outputs(),
                rolls.stream().mapToInt(AcquisitionRecipes.Route::usageTicks).max().orElseThrow(),
                rolls.stream().mapToInt(AcquisitionRecipes.Route::minimumTier).max().orElseThrow(),
                rolls.stream().mapToDouble(AcquisitionRecipes.Route::expectedProducts).sum(), 0, evidence);
    }
}
