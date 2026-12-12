package dev.forgebound.material;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.forgebound.Forgebound;
import net.minecraft.client.Minecraft;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.List;
import java.util.Optional;

@EventBusSubscriber(modid = Forgebound.MOD_ID, value = Dist.CLIENT)
public final class ClientMaterialCommand {
    private ClientMaterialCommand() {}

    @SubscribeEvent
    public static void register(RegisterClientCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("forgebound_catalog")
                .executes(context -> report(context.getSource()))
                .then(Commands.literal("preview")
                        .then(Commands.argument("material", ResourceLocationArgument.id())
                                .suggests((context, builder) -> SharedSuggestionProvider.suggestResource(
                                        manifest().map(catalog -> catalog.materials().stream().map(MaterialSync.MaterialSummary::id).toList())
                                                .orElse(List.of()), builder))
                                .then(Commands.argument("part", ResourceLocationArgument.id())
                                        .suggests((context, builder) -> SharedSuggestionProvider.suggestResource(
                                                manifest().map(MaterialSync.Manifest::parts).orElse(List.of()), builder))
                                        .executes(ClientMaterialCommand::request)))));
    }

    private static Optional<MaterialSync.Manifest> manifest() {
        var listener = Minecraft.getInstance().getConnection();
        return listener == null ? Optional.empty() : MaterialSync.manifest(listener.getConnection());
    }

    private static int report(CommandSourceStack source) {
        var view = manifest();
        if (view.isEmpty()) {
            source.sendFailure(Component.literal("Castbound has not received this server's catalog"));
            return 0;
        }
        var catalog = view.get();
        source.sendSuccess(() -> Component.literal("Castbound catalog " + catalog.revision() + " · " + catalog.preset() + " · "
                + catalog.elementCount() + " elements · " + catalog.materials().size() + " materials · "
                + catalog.parts().size() + " parts"), false);
        return 1;
    }

    private static int request(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        var view = manifest();
        if (view.isEmpty()) {
            return report(context.getSource());
        }
        ResourceLocation material = ResourceLocationArgument.getId(context, "material");
        ResourceLocation part = ResourceLocationArgument.getId(context, "part");
        var catalog = view.get();
        if (catalog.materials().stream().noneMatch(entry -> entry.id().equals(material)) || !catalog.parts().contains(part)) {
            context.getSource().sendFailure(Component.literal("Unknown material or part in the server catalog"));
            return 0;
        }
        PacketDistributor.sendToServer(new MaterialSync.PreviewRequest(catalog.revision(), material, part));
        return 1;
    }
}
