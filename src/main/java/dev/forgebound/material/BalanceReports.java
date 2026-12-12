package dev.forgebound.material;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.EquipmentContent;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

final class BalanceReports {
    private static final com.google.gson.Gson JSON = new GsonBuilder().disableHtmlEscaping().setPrettyPrinting().create();

    private BalanceReports() {}

    static LiteralArgumentBuilder<CommandSourceStack> command() {
        return Commands.literal("balance")
                .then(Commands.literal("coverage").executes(BalanceReports::coverage))
                .then(Commands.literal("materials")
                        .then(Commands.argument("model", ResourceLocationArgument.id())
                                .suggests((context, builder) -> SharedSuggestionProvider.suggestResource(
                                        MaterialReload.get(resources(context)).partIds(), builder))
                                .executes(context -> materials(context, null))
                                .then(Commands.argument("presets", StringArgumentType.greedyString())
                                        .executes(context -> materials(context, StringArgumentType.getString(context, "presets"))))))
                .then(Commands.literal("equipment")
                        .executes(context -> equipment(context, null))
                        .then(Commands.argument("presets", StringArgumentType.greedyString())
                                .executes(context -> equipment(context, StringArgumentType.getString(context, "presets")))));
    }

    private static ResourceManager resources(CommandContext<CommandSourceStack> context) {
        return context.getSource().getServer().getResourceManager();
    }

    private static List<MaterialCatalog> catalogs(ResourceManager resources, String selected) {
        var presets = selected == null ? MaterialReload.presets(resources)
                : Arrays.stream(selected.trim().split("\\s+")).map(ResourceLocation::parse).distinct().toList();
        return presets.stream().map(preset -> MaterialReload.comparePreset(resources, preset)).toList();
    }

    private static int materials(CommandContext<CommandSourceStack> context, String selected) {
        try {
            var model = ResourceLocationArgument.getId(context, "model");
            var catalogs = catalogs(resources(context), selected);
            if (catalogs.stream().noneMatch(catalog -> catalog.partIds().contains(model))) {
                throw new IllegalArgumentException("Unknown Forgebound model " + model);
            }
            var output = report("materials");
            output.addProperty("model", model.toString());
            var rows = new JsonArray();
            for (var catalog : catalogs) {
                for (var material : catalog.materialIds().stream().sorted().toList()) {
                    var row = new JsonObject();
                    row.addProperty("preset", catalog.preset().toString());
                    row.addProperty("material", material.toString());
                    row.addProperty("state", catalog.materialDefinition(material).data().state());
                    if (catalog.partIds().contains(model)) {
                        try {
                            row.add("stats", calculated(catalog.calculate(material, model)));
                            var player = context.getSource().getPlayer();
                            var blocker = catalog.blocker(material, model, id -> player != null && MaterialSync.hasAdvancement(player, id));
                            blocker.ifPresent(restriction -> row.addProperty("restriction", restriction.detail()));
                        } catch (IllegalArgumentException unavailable) {
                            row.addProperty("restriction", unavailable.getMessage());
                        }
                    } else {
                        row.addProperty("restriction", "model_unavailable");
                    }
                    rows.add(row);
                }
            }
            output.add("rows", rows);
            return save(context, "materials", output, rows.size());
        } catch (IllegalArgumentException e) {
            return fail(context, e);
        }
    }

    private static int equipment(CommandContext<CommandSourceStack> context, String selected) throws CommandSyntaxException {
        var player = context.getSource().getPlayerOrException();
        try {
            var resources = resources(context);
            var definitions = MaterialReload.tools(resources);
            var catalogs = catalogs(resources, selected);
            var output = report("equipment");
            var rows = new JsonArray();
            for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
                var stack = player.getInventory().getItem(slot);
                var equipment = ForgeboundApi.equipment(stack).orElse(null);
                if (equipment == null) continue;
                var row = new JsonObject();
                row.addProperty("slot", slot);
                row.addProperty("equipment", equipment.definition().toString());
                row.addProperty("saved_durability", equipment.durability());
                row.addProperty("saved_wear", equipment.wear());
                row.addProperty("broken", equipment.broken());
                EquipmentContent.savedAttackSpeed(stack).ifPresent(value -> row.addProperty("saved_attack_speed", value));
                var definition = definitions.get(equipment.definition());
                var values = new JsonObject();
                for (var catalog : catalogs) {
                    var preset = new JsonObject();
                    try {
                        var parts = new JsonArray();
                        for (var part : EquipmentContent.traitParts(stack)) {
                            var component = new JsonObject();
                            component.addProperty("part", part.id().toString());
                            component.addProperty("role", part.role());
                            component.addProperty("material", part.material().toString());
                            component.addProperty("model", part.model().toString());
                            component.add("stats", calculated(catalog.calculate(part.material(), part.model())));
                            parts.add(component);
                        }
                        preset.add("parts", parts);
                        preset.add("base_assembly", JSON.toJsonTree(EquipmentContent.assemblyValues(stack, catalog, definition)));
                    } catch (IllegalArgumentException error) {
                        preset.addProperty("restriction", error.getMessage());
                    }
                    values.add(catalog.preset().toString(), preset);
                }
                row.add("presets", values);
                rows.add(row);
            }
            output.add("rows", rows);
            return save(context, "equipment", output, rows.size());
        } catch (IllegalArgumentException e) {
            return fail(context, e);
        }
    }

    private static int coverage(CommandContext<CommandSourceStack> context) {
        var resources = resources(context);
        var level = context.getSource().getServer().overworld();
        var installed = new TreeMap<ResourceLocation, List<String>>();
        BuiltInRegistries.ITEM.stream().forEach(item -> {
            var materials = ForgeboundApi.identify(level, new ItemStack(item));
            if (materials.size() == 1) {
                installed.computeIfAbsent(materials.getFirst(), ignored -> new java.util.ArrayList<>())
                        .add(BuiltInRegistries.ITEM.getKey(item).toString());
            }
        });
        var batches = new TreeMap<>(MaterialReload.surveys(resources));
        var output = report("coverage");
        var counts = new TreeMap<String, Integer>();
        var rows = new JsonArray();
        batches.forEach((batch, survey) -> {
            for (var candidate : survey.materials()) {
                var row = new JsonObject();
                row.addProperty("survey", batch.toString());
                row.addProperty("row", candidate.row());
                row.addProperty("id", candidate.id());
                row.addProperty("label", candidate.label());
                row.add("observed_mods", JSON.toJsonTree(candidate.mods()));
                row.add("survey_terms", JSON.toJsonTree(candidate.terms()));
                candidate.element().ifPresent(symbol -> row.addProperty("element", symbol));
                var references = new JsonObject();
                for (var material : candidate.references()) {
                    references.add(material.toString(), JSON.toJsonTree(installed.getOrDefault(material, List.of()).stream().sorted().toList()));
                }
                row.add("material_references", references);
                var status = candidate.references().stream().anyMatch(installed::containsKey) ? "active_input"
                        : !candidate.references().isEmpty() ? "reference_only"
                        : candidate.element().isPresent() ? "element_only"
                        : !candidate.mods().isEmpty() ? "mod_hint" : "identity_unconfirmed";
                row.addProperty("status", status);
                counts.merge(status, 1, Integer::sum);
                rows.add(row);
            }
        });
        output.add("counts", JSON.toJsonTree(counts));
        output.add("rows", rows);
        return save(context, "coverage", output, rows.size());
    }

    private static JsonObject calculated(Map<String, MaterialCatalog.Calculation> values) {
        var stats = new JsonObject();
        new TreeMap<>(values).forEach((name, trace) -> {
            var stat = new JsonObject();
            stat.addProperty("result", trace.result());
            stat.addProperty("automatic", trace.automatic());
            trace.acquisitionTier().ifPresent(tier -> stat.addProperty("acquisition_tier", tier));
            trace.acquisitionPosition().ifPresent(position -> stat.addProperty("acquisition_position", position));
            trace.acquisitionBasis().ifPresent(basis -> stat.addProperty("acquisition_basis", basis));
            stat.addProperty("acquisition_multiplier", trace.acquisitionMultiplier());
            trace.equipmentMinimum().ifPresent(reference -> {
                stat.addProperty("reference_item",reference.item().toString());
                stat.addProperty("reference_item_value",reference.nativeValue());
                stat.addProperty("reference_minimum",reference.minimum());
            });
            stat.addProperty("multiplier", trace.multiplier());
            trace.fixed().ifPresent(number -> stat.addProperty("fixed", number));
            trace.override().ifPresent(origin -> stat.addProperty("override", origin));
            stat.add("fallback_properties", JSON.toJsonTree(trace.terms().stream().filter(term -> term.observed().isEmpty())
                    .map(term -> term.property().toString()).distinct().toList()));
            stats.add(name, stat);
        });
        return stats;
    }

    private static JsonObject report(String kind) {
        var report = new JsonObject();
        report.addProperty("type", kind);
        return report;
    }

    private static int save(CommandContext<CommandSourceStack> context, String name, JsonObject data, int count) {
        var world = context.getSource().getServer().getWorldPath(LevelResource.ROOT);
        try {
            var directory = Files.createDirectories(world.resolve("forgebound-reports"));
            var output = Files.createTempFile(directory, name + "-", ".json");
            try (var writer = Files.newBufferedWriter(output)) {
                JSON.toJson(data, writer);
            }
            context.getSource().sendSuccess(() -> Component.literal("Castbound exported " + count + " rows to forgebound-reports/"
                    + output.getFileName()), false);
            return count;
        } catch (IOException exception) {
            return fail(context, exception);
        }
    }

    private static int fail(CommandContext<CommandSourceStack> context, Exception error) {
        context.getSource().sendFailure(Component.literal(error.getMessage()));
        return 0;
    }
}
