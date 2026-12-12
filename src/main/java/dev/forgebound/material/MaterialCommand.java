package dev.forgebound.material;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.event.RegisterCommandsEvent;

import java.util.Locale;
import java.util.Map;
import java.util.StringJoiner;
import java.util.TreeMap;

public final class MaterialCommand {
    private MaterialCommand() {}

    public static void register(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("forgebound")
                .requires(source -> source.hasPermission(2))
                .then(BalanceReports.command())
                .then(Commands.literal("preset").executes(context -> {
                    send(context.getSource(), "Castbound gameplay preset %s", catalog(context).preset());
                    return 1;
                }))
                .then(Commands.literal("held")
                        .then(dev.forgebound.equipment.EquipmentOverrides.command())
                        .executes(context -> held(context, null))
                        .then(Commands.argument("model", ResourceLocationArgument.id())
                                .suggests((context, builder) -> SharedSuggestionProvider.suggestResource(catalog(context).partIds(), builder))
                                .executes(context -> held(context, ResourceLocationArgument.getId(context, "model")))))
                .then(Commands.literal("material")
                        .then(Commands.argument("material", ResourceLocationArgument.id())
                                .suggests((context, builder) ->
                                        SharedSuggestionProvider.suggestResource(catalog(context).materialIds(), builder))
                                .then(Commands.argument("part", ResourceLocationArgument.id())
                                        .suggests((context, builder) ->
                                                SharedSuggestionProvider.suggestResource(catalog(context).partIds(), builder))
                                        .executes(MaterialCommand::explain))))
                .then(Commands.literal("properties")
                        .then(Commands.argument("material", ResourceLocationArgument.id())
                                .suggests((context, builder) ->
                                        SharedSuggestionProvider.suggestResource(catalog(context).materialIds(), builder))
                                .executes(context -> showProperties(context, null))
                                .then(Commands.argument("part", ResourceLocationArgument.id())
                                        .suggests((context, builder) ->
                                                SharedSuggestionProvider.suggestResource(catalog(context).partIds(), builder))
                                        .executes(context -> showProperties(context,
                                                ResourceLocationArgument.getId(context, "part")))))));
    }

    private static MaterialCatalog catalog(CommandContext<CommandSourceStack> context) {
        return MaterialReload.get(context.getSource().getServer().getResourceManager());
    }

    private static int held(CommandContext<CommandSourceStack> context, ResourceLocation model) throws CommandSyntaxException {
        var player = context.getSource().getPlayerOrException();
        var stack = player.getMainHandItem();
        var ids = dev.forgebound.api.v1.ForgeboundApi.identify(player.serverLevel(), stack);
        if (model == null && dev.forgebound.api.v1.ForgeboundApi.equipment(stack).isPresent()) {
            var traits = dev.forgebound.api.v1.ForgeboundApi.traitLevels(player.serverLevel(), stack);
            traits.forEach((id, level) -> send(context.getSource(), "%s · %d", id, level));
            return traits.size();
        }
        if (ids.size() != 1) {
            send(context.getSource(), ids.isEmpty() ? "No confirmed material for the held item" : "Ambiguous material choices %s", ids);
            return 0;
        }
        var material = ids.getFirst();
        send(context.getSource(), "Material %s", material);
        var resources = player.serverLevel().getServer().getResourceManager();
        var selected = model == null ? MaterialReload.inputModel(resources, stack, material).orElse(null) : model;
        if (selected == null) return 1;
        try {
            var values = catalog(context).calculate(material, selected);
            send(context.getSource(), "Model %s", selected);
            values.forEach((name, calculation) -> send(context.getSource(), "%s = %.4f", name, calculation.result()));
            var part = new dev.forgebound.api.v1.ForgeboundApi.Part(material, "head", material, selected);
            MaterialReload.traitRules(resources).resolve(java.util.List.of(part))
                    .forEach((trait, rank) -> send(context.getSource(), "%s · %d", trait, rank));
            return values.size();
        } catch (IllegalArgumentException unavailable) {
            context.getSource().sendFailure(Component.literal(unavailable.getMessage()));
            return 0;
        }
    }

    private static int explain(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        ResourceLocation material = ResourceLocationArgument.getId(context, "material");
        ResourceLocation part = ResourceLocationArgument.getId(context, "part");
        Map<String, MaterialCatalog.Calculation> traces;
        MaterialCatalog catalog = catalog(context);
        var player = context.getSource().getPlayer();
        try {
            var blocker = catalog.blocker(material, part, id -> player != null && MaterialSync.hasAdvancement(player, id));
            traces = catalog.calculate(material, part);
            send(context.getSource(), "%s / %s [%s]", material, part, catalog.materialDefinition(material).data().state());
            catalog.acquisitionSummary(material).ifPresent(quote -> {
                send(context.getSource(), "Acquisition tier %d (%s)%s", quote.tier(), quote.basis(),
                        quote.powerTier().map(tier -> ", equipment band " + tier).orElse(""));
                showUnitCost(context.getSource(),material,catalog);
            });
            if (blocker.isPresent()) {
                var restriction = blocker.get();
                send(context.getSource(), "Eligibility: %s (%s)", restriction.restriction(), restriction.detail());
            } else {
                send(context.getSource(), "Eligibility: eligible");
            }
        } catch (IllegalArgumentException exception) {
            context.getSource().sendFailure(Component.literal(exception.getMessage()));
            return 0;
        }
        traces.forEach((name, trace) -> {
            send(context.getSource(), "%s = %.4f (model %s, base %.4f, modeled %.4f, price factor %.4f, override factor %.4f, scaled %.4f%s)",
                    name, trace.result(), trace.model(), trace.base(), trace.automatic(), trace.acquisitionMultiplier(), trace.multiplier(),
                    trace.scaled(), trace.fixed().map(fixed -> ", fixed " + fixed).orElse(""));
            trace.equipmentMinimum().ifPresent(reference -> send(context.getSource(),
                    "  equipment %s: %.4f, reference minimum %.4f", reference.item(), reference.nativeValue(), reference.minimum()));
            trace.override().ifPresent(origin -> send(context.getSource(), "  override %s", origin));
            for (var term : trace.terms()) {
                String input = term.observed().map(MaterialCommand::describeObservation).orElse("missing (model fallback)");
                send(context.getSource(), "  %s: %s, %.4f → %s → %.4f × %.4f = %.4f", term.property(), input,
                        term.ratio(), term.mapping().description(), term.mapping().value(), term.weight(), term.contribution());
            }
        });
        return traces.size();
    }

    private static void showUnitCost(CommandSourceStack source,ResourceLocation material,MaterialCatalog catalog) {
        var future = catalog.acquisitionQuoteAsync(material,net.minecraft.Util.backgroundExecutor());
        var server = source.getServer();
        var player = source.getPlayer();
        boolean pending = !future.isDone();
        if (pending) source.sendSuccess(() -> Component.translatable("command.forgebound.unit_cost_pending",material),false);
        future.whenCompleteAsync((value,error) -> {
            if (!server.isRunning() || player != null && player.hasDisconnected()
                    || MaterialReload.get(server.getResourceManager()) != catalog) return;
            if (error != null) {
                dev.forgebound.Forgebound.LOGGER.warn("Cannot calculate unit cost for {}",material,error);
                source.sendFailure(Component.translatable("command.forgebound.unit_cost_failed",material));
            } else if (value.isPresent() && value.get().unitCost().isPresent()) {
                var quote = value.get();
                source.sendSuccess(() -> Component.translatable("command.forgebound.unit_cost_result",material,
                        String.format(Locale.ROOT,"%.4f",quote.unitCost().get()),
                        quote.workRecipe().map(recipe -> " (" + recipe + ")").orElse("")),false);
            } else if (pending) {
                source.sendSuccess(() -> Component.translatable("command.forgebound.unit_cost_unavailable",material),false);
            }
        },server);
    }

    private static int showProperties(CommandContext<CommandSourceStack> context, ResourceLocation part)
            throws CommandSyntaxException {
        ResourceLocation material = ResourceLocationArgument.getId(context, "material");
        MaterialCatalog catalog = catalog(context);
        Map<ResourceLocation, MaterialCatalog.Observed> observations;
        try {
            observations = part == null ? catalog.observations(material) : catalog.observations(material, part);
        } catch (IllegalArgumentException exception) {
            context.getSource().sendFailure(Component.literal(exception.getMessage()));
            return 0;
        }
        String subject = part == null ? material.toString() : material + " / " + part;
        send(context.getSource(), "%s [%s] has %d recorded properties",
                subject, catalog.materialDefinition(material).data().state(), observations.size());
        new TreeMap<>(observations).forEach((property, observed) ->
                send(context.getSource(), "%s [%s] %s", property, catalog.propertyDefinition(property).group()
                        .getSerializedName(), describeObservation(observed)));
        return observations.size();
    }

    private static String describeObservation(MaterialCatalog.Observed observed) {
        var measurement = observed.measurement();
        StringJoiner details = new StringJoiner(" | ", " (", ")");
        details.add(measurement.conditions()).add(measurement.source()).add(observed.origin());
        measurement.provenance().ifPresent(provenance -> {
            details.add(provenance.evidence().getSerializedName());
            provenance.temperatureK().ifPresent(value -> details.add(value + " K"));
            provenance.pressurePa().ifPresent(value -> details.add(value + " Pa"));
            provenance.standardUncertainty().ifPresent(value -> details.add("standard uncertainty " + value + " " + measurement.unit()));
            provenance.locator().ifPresent(details::add);
            provenance.sourceUrl().ifPresent(details::add);
        });
        return measurement.value() + " " + measurement.unit() + details;
    }

    private static void send(CommandSourceStack source, String format, Object... args) {
        source.sendSuccess(() -> Component.literal(String.format(Locale.ROOT, format, args)), false);
    }
}
