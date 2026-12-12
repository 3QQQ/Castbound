package dev.forgebound.verification;

import dev.forgebound.metallurgy.MetallurgyContent;
import dev.forgebound.metallurgy.MetallurgyInformation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;

import static dev.forgebound.verification.ReleaseChecks.check;
import static dev.forgebound.verification.WorldChecks.id;

/** Verify the first binding, an exclusion and an authored melt, then remove both overrides. */
final class NuggetChecks {
    private final WorldChecks world;
    private final MinecraftServer server;
    private final List<String> original;
    private CompletableFuture<Void> reload;
    private int phase;

    NuggetChecks(WorldChecks world) {
        this.world = world;
        server = world.level.getServer();
        original = List.copyOf(server.getPackRepository().getSelectedIds());
    }

    boolean advance() throws Exception {
        if (reload != null) {
            if (!reload.isDone()) return false;
            reload.join();
        }
        boolean altered = phase == 1;
        var gold = MetallurgyContent.activeMelting(world.level, Items.GOLD_NUGGET.getDefaultInstance());
        var iron = MetallurgyContent.activeMelting(world.level, Items.IRON_NUGGET.getDefaultInstance()).orElseThrow();
        var units = MetallurgyInformation.castUnits(world.level);
        check(gold.isEmpty() == altered, "Nugget exclusion one reload behind");
        check(iron.value().fluid().getAmount() == (altered ? 12 : 16), "Authored melting priority");
        check(units.get(id("molten_iron")).nuggets() == 16
                && units.get(id("molten_gold")).nuggets() == (altered ? 0 : 16), "Inconsistent casting units");
        if (phase == 2) {
            world.result.put("restored", true);
            return true;
        }
        var selected = new ArrayList<>(original);
        if (phase == 0) {
            new WorkshopChecks(world).testNuggetCasting();
            var root = server.getWorldPath(LevelResource.DATAPACK_DIR).resolve("nugget_override_qa");
            Files.createDirectories(root.resolve("data/forgebound/tags/item"));
            Files.createDirectories(root.resolve("data/qa/recipe"));
            Files.writeString(root.resolve("pack.mcmeta"), """
                    {"pack":{"pack_format":48,"description":"Nugget overrides"}}
                    """);
            Files.writeString(root.resolve("data/forgebound/tags/item/casting_nugget_exclusions.json"), """
                    {"values":["minecraft:gold_nugget"]}
                    """);
            Files.writeString(root.resolve("data/qa/recipe/iron.json"), """
                    {"type":"forgebound:melting","ingredient":{"item":"minecraft:iron_nugget"},
                     "fluid":{"id":"forgebound:molten_iron","amount":12},"temperature":500}
                    """);
            selected.add("file/nugget_override_qa");
            server.getPackRepository().reload();
        } else {
            world.result.put("excluded_gold", true);
            world.result.put("custom_iron_mb", iron.value().fluid().getAmount());
        }
        phase++;
        reload = server.reloadResources(selected);
        return false;
    }
}
