package dev.forgebound;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Check every shipped namespace, including optional tags that can be empty without a companion mod. */
class TagTranslationTest {
    @Test
    void everyOwnTagHasBothNames() throws IOException {
        var resources = new ArrayList<>(List.of(Path.of("src/main/resources")));
        try (var addons = Files.list(Path.of("addons"))) {
            addons.map(path -> path.resolve("src/main/resources")).filter(Files::isDirectory).forEach(resources::add);
        }
        Map<String, Path> owners = new HashMap<>();
        var keys = new TreeSet<String>();
        for (var root : resources) {
            var assets = root.resolve("assets");
            if (Files.isDirectory(assets)) {
                try (var namespaces = Files.list(assets)) {
                    namespaces.filter(Files::isDirectory).forEach(dir -> owners.put(dir.getFileName().toString(), dir));
                }
            }
            var data = root.resolve("data");
            if (!Files.isDirectory(data)) continue;
            try (var files = Files.walk(data)) {
                for (var file : files.filter(p -> p.toString().endsWith(".json")).toList()) {
                    Path relative = data.relativize(file);
                    if (relative.getNameCount() < 4 || !relative.getName(1).toString().equals("tags")) continue;
                    String namespace = relative.getName(0).toString();
                    if (!(namespace.equals("forgebound") || namespace.startsWith("forgebound_"))) continue;
                    int cutoff = relative.getName(2).toString().equals("worldgen") ? 4 : 3;
                    String type = dotted(relative.subpath(2, cutoff));
                    String name = dotted(relative.subpath(cutoff, relative.getNameCount()));
                    keys.add("tag." + type + "." + namespace + "." + name.substring(0, name.length() - 5));
                }
            }
        }
        assertFalse(keys.isEmpty());
        for (String language : List.of("en_us", "zh_cn")) {
            var translations = new HashMap<String, JsonObject>();
            for (var namespace : owners.entrySet()) {
                var file = namespace.getValue().resolve("lang/" + language + ".json");
                if (Files.isRegularFile(file)) {
                    translations.put(namespace.getKey(), JsonParser.parseString(Files.readString(file)).getAsJsonObject());
                }
            }
            var missing = keys.stream().filter(key -> {
                String namespace = key.substring(key.indexOf(".forgebound") + 1).split("[.]", 2)[0];
                var localized = translations.get(namespace);
                return localized == null || !localized.has(key) || localized.get(key).getAsString().isBlank();
            }).toList();
            assertTrue(missing.isEmpty(), () -> "Missing " + language + " tag names " + missing);
        }
    }

    private static String dotted(Path path) {
        return path.toString().replace(path.getFileSystem().getSeparator(), ".");
    }
}
