package dev.forgebound.guide;

import dev.forgebound.Forgebound;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.processing.RecipeSource;
import net.minecraft.network.Connection;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.WeakHashMap;
import java.util.UUID;

public final class Encyclopedia {
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Forgebound.MOD_ID);
    private static final java.util.Map<MinecraftServer, GuideCatalog> CATALOGS = new WeakHashMap<>();
    private static final java.util.Map<ServerPlayer, Session> OPEN = new WeakHashMap<>();
    private record Session(RecipeSource source, boolean confirmed) {}
    static final MaterialReload.Extension<java.util.Map<ResourceLocation, GuideCatalog.Acquisition>> ACQUISITION =
            MaterialReload.registerData(ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, "guide_acquisition"),
                    (packs, catalog) -> GuideCatalog.prepareAcquisition(packs));

    static {
        for (var volume : GuideData.Volume.values()) {
            ITEMS.register(volume.item, () -> new Item(new Item.Properties()) {
                @Override
                public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
                    if (player instanceof ServerPlayer server) {
                        var revision = MaterialReload.revision(server.server.getResourceManager());
                        PacketDistributor.sendToPlayer(server, new GuideData.OpenManual(volume, revision));
                        open(server);
                    }
                    return InteractionResultHolder.sidedSuccess(player.getItemInHand(hand), level.isClientSide);
                }
            });
        }
    }

    private Encyclopedia() {}

    public static void register(IEventBus bus) {
        ITEMS.register(bus);
        bus.addListener(Encyclopedia::packets);
        bus.addListener(Encyclopedia::addBook);
    }

    private static void addBook(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey().equals(CreativeModeTabs.TOOLS_AND_UTILITIES)) {
            ITEMS.getEntries().forEach(book -> event.accept(book.get()));
        }
    }

    private static void packets(RegisterPayloadHandlersEvent event) {
        event.registrar("10")
                .playToClient(GuideData.OpenManual.TYPE, GuideData.OpenManual.CODEC,
                        (manual, context) -> GuideClient.read(manual, context.connection()))
                .playToClient(GuideData.IndexChunk.TYPE, GuideData.IndexChunk.CODEC,
                        (chunk, context) -> GuideClient.open(chunk, context.connection()))
                .playToClient(GuideData.Reopen.TYPE, GuideData.Reopen.CODEC,
                        (reopen, context) -> GuideClient.reopen(reopen, context.connection()))
                .playToClient(GuideData.Page.TYPE, GuideData.Page.CODEC, (page, context) -> GuideClient.show(page, context.connection()))
                .playToServer(GuideData.IndexReady.TYPE, GuideData.IndexReady.CODEC, (ready, context) -> {
                    if (context.player() instanceof ServerPlayer player) confirm(player, ready.revision());
                })
                .playToServer(GuideData.Request.TYPE, GuideData.Request.CODEC, (request, context) -> {
                    if (context.player() instanceof ServerPlayer player) request(player, request);
                });
        event.registrar("10").optional().playToClient(GuideData.FoundryCards.TYPE, GuideData.FoundryCards.CODEC,
                (cards, context) -> GuideClient.showFoundry(cards, context.connection()));
        event.registrar("10").optional().playToClient(GuideData.ProcessCards.TYPE, GuideData.ProcessCards.CODEC,
                (cards, context) -> GuideClient.showProcessCards(cards, context.connection()));
        event.registrar("10").optional().playToClient(GuideData.ManualCards.TYPE, GuideData.ManualCards.CODEC,
                (cards, context) -> GuideClient.showManualCards(cards, context.connection()));
        event.registrar("10").optional().playToClient(GuideData.AssemblyDiagram.TYPE, GuideData.AssemblyDiagram.CODEC,
                (diagram, context) -> GuideClient.showAssemblyDiagram(diagram, context.connection()));
        event.registrar("10").optional().playToClient(GuideData.RecipeDiagram.TYPE, GuideData.RecipeDiagram.CODEC,
                (diagram, context) -> GuideClient.showRecipeDiagram(diagram, context.connection()));
        event.registrar("10").optional().playToClient(GuideData.CraftingDiagram.TYPE, GuideData.CraftingDiagram.CODEC,
                (diagram, context) -> GuideClient.showCraftingDiagram(diagram, context.connection()));
    }

    private static void open(ServerPlayer player) {
        var source = RecipeSource.current(player.serverLevel());
        var session = OPEN.get(player);
        if (session != null && session.confirmed() && session.source() == source) {
            PacketDistributor.sendToPlayer(player, new GuideData.Reopen(source.revision()));
            return;
        }
        sendIndex(player, catalog(player.server));
    }

    public static void refresh(ServerPlayer player, UUID revision) {
        var session = OPEN.get(player);
        if (session != null && (!session.source().revision().equals(revision) || session.source() != RecipeSource.current(player.serverLevel()))) {
            sendIndex(player, catalog(player.server));
        }
    }

    public static void clientRevisionChanged(Connection connection, UUID revision) {
        GuideClient.revisionChanged(connection, revision);
    }

    private static void sendIndex(ServerPlayer player, GuideCatalog catalog) {
        OPEN.put(player, new Session(catalog.source(), false));
        for (var chunk : catalog.chunks()) PacketDistributor.sendToPlayer(player, chunk);
        if (player.connection.hasChannel(GuideData.ManualCards.TYPE)) PacketDistributor.sendToPlayer(player, catalog.handbookCards());
        else if (player.connection.hasChannel(GuideData.ProcessCards.TYPE)) PacketDistributor.sendToPlayer(player, catalog.processCards());
        else if (player.connection.hasChannel(GuideData.FoundryCards.TYPE)) PacketDistributor.sendToPlayer(player, catalog.foundryCards());
    }

    private static GuideCatalog catalog(MinecraftServer server) {
        var source = RecipeSource.current(server.overworld());
        var catalog = CATALOGS.get(server);
        if (catalog == null || catalog.source() != source) {
            catalog = new GuideCatalog(server);
            CATALOGS.put(server, catalog);
        }
        return catalog;
    }

    private static void confirm(ServerPlayer player, UUID revision) {
        var session = OPEN.get(player);
        if (session != null && session.source().revision().equals(revision)) OPEN.put(player, new Session(session.source(), true));
    }

    private static void request(ServerPlayer player, GuideData.Request request) {
        var session = OPEN.get(player);
        if (session == null || !session.source().revision().equals(request.revision())) return;
        if (session.source() != RecipeSource.current(player.serverLevel())) {
            open(player);
            return;
        }
        var catalog = catalog(player.server);
        var page = catalog.page(player, request.key(), request.page());
        if (page == null) return;
        int number = page.number();
        boolean moved = number != request.page();
        if (moved) PacketDistributor.sendToPlayer(player, page);
        if (player.connection.hasChannel(GuideData.CraftingDiagram.TYPE)) {
            var diagram = catalog.craftingDiagram(request.key(), number);
            if (diagram != null) PacketDistributor.sendToPlayer(player, diagram);
        }
        if (player.connection.hasChannel(GuideData.RecipeDiagram.TYPE)) {
            var diagram = catalog.recipeDiagram(request.key(), number);
            if (diagram != null) PacketDistributor.sendToPlayer(player, diagram);
        } else if (player.connection.hasChannel(GuideData.AssemblyDiagram.TYPE)) {
            var diagram = catalog.assemblyDiagram(request.key(), number);
            if (diagram != null) PacketDistributor.sendToPlayer(player, diagram);
        }
        if (!moved) PacketDistributor.sendToPlayer(player, page);
    }
}
