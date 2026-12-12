package dev.forgebound.material;

import dev.forgebound.Forgebound;
import dev.forgebound.compat.recipes.BrowserSync;
import dev.forgebound.guide.Encyclopedia;
import dev.forgebound.equipment.WorkshopShowcase;
import dev.forgebound.equipment.PartTooltipSync;
import dev.forgebound.metallurgy.MetallurgyInformation;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.HashMap;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Predicate;

public final class MaterialSync {
    private static final int MAX_MATERIALS = 2048;
    private static final int MAX_PARTS = 256;
    private static final int MAX_ID_LENGTH = 128;
    private static final int MAX_STATE_LENGTH = 64;
    private static final int MAX_NOTE_LENGTH = 512;
    private static final long MIN_PREVIEW_INTERVAL_NANOS = 200_000_000L;
    private static final StreamCodec<ByteBuf, ResourceLocation> ID =
            ByteBufCodecs.stringUtf8(MAX_ID_LENGTH).map(ResourceLocation::parse, ResourceLocation::toString);

    // The payload registrar runs these handlers on the appropriate game thread.
    private static final Map<Connection, Manifest> CLIENT_MANIFESTS = Collections.synchronizedMap(new WeakHashMap<>());
    private static final Map<Connection, Long> LAST_REQUEST = new WeakHashMap<>();

    private MaterialSync() {}

    public record MaterialSummary(ResourceLocation id, String category, String state) {
        private static final StreamCodec<ByteBuf, MaterialSummary> CODEC = StreamCodec.composite(
                ID, MaterialSummary::id,
                ByteBufCodecs.stringUtf8(32), MaterialSummary::category,
                ByteBufCodecs.stringUtf8(MAX_STATE_LENGTH), MaterialSummary::state,
                MaterialSummary::new);
    }

    public record Manifest(UUID revision, ResourceLocation preset, int elementCount,
                           List<MaterialSummary> materials,List<ResourceLocation> parts,Map<ResourceLocation,MetallurgyInformation.CastUnits> castUnits)
            implements CustomPacketPayload {
        private static final Type<Manifest> TYPE = payloadType("material_manifest");
        static final StreamCodec<ByteBuf, Manifest> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, Manifest::revision,
                ID, Manifest::preset,
                ByteBufCodecs.VAR_INT, Manifest::elementCount,
                MaterialSummary.CODEC.apply(ByteBufCodecs.list(MAX_MATERIALS)), Manifest::materials,
                ID.apply(ByteBufCodecs.list(MAX_PARTS)), Manifest::parts,
                ByteBufCodecs.map(HashMap::new,ID,MetallurgyInformation.CastUnits.CODEC,MAX_MATERIALS), Manifest::castUnits,
                Manifest::new);

        public Manifest {
            materials = List.copyOf(materials);
            parts = List.copyOf(parts);
            castUnits = Map.copyOf(castUnits);
        }

        @Override
        public Type<Manifest> type() {
            return TYPE;
        }
    }

    public record PreviewRequest(UUID revision, ResourceLocation material, ResourceLocation part)
            implements CustomPacketPayload {
        private static final Type<PreviewRequest> TYPE = payloadType("material_preview_request");
        static final StreamCodec<ByteBuf, PreviewRequest> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, PreviewRequest::revision,
                ID, PreviewRequest::material,
                ID, PreviewRequest::part,
                PreviewRequest::new);

        @Override
        public Type<PreviewRequest> type() {
            return TYPE;
        }
    }

    public record Preview(UUID revision, ResourceLocation material, ResourceLocation part,
                          Optional<String> note, Map<String, Double> stats) implements CustomPacketPayload {
        private static final Type<Preview> TYPE = payloadType("material_preview");
        static final StreamCodec<ByteBuf, Preview> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, Preview::revision,
                ID, Preview::material,
                ID, Preview::part,
                ByteBufCodecs.optional(ByteBufCodecs.stringUtf8(MAX_NOTE_LENGTH)), Preview::note,
                ByteBufCodecs.map(HashMap::new, ByteBufCodecs.stringUtf8(MaterialCatalog.MAX_STAT_NAME_LENGTH),
                        ByteBufCodecs.DOUBLE, MaterialCatalog.MAX_STATS), Preview::stats,
                Preview::new);

        public Preview {
            stats = Map.copyOf(stats);
        }

        @Override
        public Type<Preview> type() {
            return TYPE;
        }
    }

    private static <T extends CustomPacketPayload> Type<T> payloadType(String path) {
        return new Type<>(ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, path));
    }

    static Manifest createManifest(MaterialCatalog catalog) {
        if (catalog.materialIds().size() > MAX_MATERIALS || catalog.partIds().size() > MAX_PARTS) {
            throw new IllegalArgumentException("Castbound catalog exceeds the synchronization limit ("
                    + MAX_MATERIALS + " materials, " + MAX_PARTS + " parts)");
        }
        List<MaterialSummary> materials = catalog.materialIds().stream().sorted().map(id -> {
            validateId(id);
            var definition = catalog.materialDefinition(id);
            if (definition.data().state().length() > MAX_STATE_LENGTH) {
                throw new IllegalArgumentException(definition + ": material state exceeds " + MAX_STATE_LENGTH + " characters");
            }
            return new MaterialSummary(id, definition.data().category(), definition.data().state());
        }).toList();
        List<ResourceLocation> parts = catalog.partIds().stream().sorted().toList();
        parts.forEach(MaterialSync::validateId);
        validateId(catalog.preset());
        return new Manifest(UUID.randomUUID(), catalog.preset(), catalog.elementCount(), materials, parts, Map.of());
    }

    private static void validateId(ResourceLocation id) {
        if (id.toString().length() > MAX_ID_LENGTH) {
            throw new IllegalArgumentException(id + ": material or part id exceeds " + MAX_ID_LENGTH + " characters");
        }
    }

    public static void register(RegisterPayloadHandlersEvent event) {
        var registrar = event.registrar("19");
        registrar
                .playToClient(Manifest.TYPE, Manifest.CODEC, MaterialSync::receiveManifest)
                .playToServer(PreviewRequest.TYPE, PreviewRequest.CODEC, MaterialSync::handleRequest)
                .playToClient(Preview.TYPE, Preview.CODEC, MaterialSync::receivePreview);
        dev.forgebound.equipment.WorkshopInspection.register(registrar);
        PartTooltipSync.register(registrar);
        WorkshopShowcase.register(registrar);
    }

    public static void sendManifest(OnDatapackSyncEvent event) {
        var server = event.getPlayerList().getServer();
        MaterialReload.finishMachineCosts(server);
        var current = MaterialReload.snapshot(server.getResourceManager()).manifest();
        var manifest = new Manifest(current.revision(), current.preset(), current.elementCount(), current.materials(), current.parts(),
                MetallurgyInformation.castUnits(server.overworld()));
        event.getRelevantPlayers().forEach(player -> {
            PacketDistributor.sendToPlayer(player, manifest);
            PartTooltipSync.send(player,manifest.revision());
            WorkshopShowcase.send(player, manifest.revision());
            BrowserSync.send(player, manifest.revision());
            Encyclopedia.refresh(player, manifest.revision());
        });
    }

    static Optional<Manifest> manifest(Connection connection) {
        return Optional.ofNullable(CLIENT_MANIFESTS.get(connection));
    }

    public static Optional<UUID> clientRevision(Connection connection) { return manifest(connection).map(Manifest::revision); }

    public static int clientIngotUnit(Connection connection, ResourceLocation fluid) {
        return clientCastUnits(connection,fluid).ingots();
    }

    public static MetallurgyInformation.CastUnits clientCastUnits(Connection connection,ResourceLocation fluid) {
        var current = CLIENT_MANIFESTS.get(connection);
        return current == null ? MetallurgyInformation.CastUnits.EMPTY : current.castUnits().getOrDefault(fluid,MetallurgyInformation.CastUnits.EMPTY);
    }

    private static void receiveManifest(Manifest manifest, IPayloadContext context) {
        CLIENT_MANIFESTS.put(context.connection(), manifest);
        Encyclopedia.clientRevisionChanged(context.connection(), manifest.revision());
        Forgebound.LOGGER.info("Castbound DME received snapshot {} ({} elements, {} materials, {} parts)",
                manifest.revision(), manifest.elementCount(), manifest.materials().size(), manifest.parts().size());
    }

    private static void handleRequest(PreviewRequest request, IPayloadContext context) {
        long now = System.nanoTime();
        Long previous = LAST_REQUEST.get(context.connection());
        if (previous != null && now - previous < MIN_PREVIEW_INTERVAL_NANOS) {
            return;
        }
        LAST_REQUEST.put(context.connection(), now);

        ServerPlayer player = (ServerPlayer) context.player();
        var snapshot = MaterialReload.snapshot(player.server.getResourceManager());
        if (!snapshot.manifest().revision().equals(request.revision())) {
            return;
        }
        context.reply(createPreview(snapshot.catalog(), request, id -> hasAdvancement(player, id)));
    }

    static Preview createPreview(MaterialCatalog catalog, PreviewRequest request,
                                 Predicate<ResourceLocation> hasAdvancement) {
        Map<String, Double> stats = new TreeMap<>();
        Optional<String> note;
        try {
            note = catalog.blocker(request.material(), request.part(), hasAdvancement)
                    .map(blocker -> blocker.restriction() + " " + blocker.detail());
            catalog.calculate(request.material(), request.part()).forEach((name, stat) -> stats.put(name, stat.result()));
        } catch (IllegalArgumentException exception) {
            note = Optional.of(exception.getMessage());
        }
        return new Preview(request.revision(), request.material(), request.part(),
                note.map(message -> message.substring(0, Math.min(message.length(), MAX_NOTE_LENGTH))), stats);
    }

    public static boolean hasAdvancement(ServerPlayer player, ResourceLocation id) {
        var advancement = player.server.getAdvancements().get(id);
        return advancement != null && player.getAdvancements().getOrStartProgress(advancement).isDone();
    }

    private static void receivePreview(Preview preview, IPayloadContext context) {
        if (manifest(context.connection()).filter(view -> view.revision().equals(preview.revision())).isEmpty()) {
            return;
        }
        String status = preview.note().orElse("eligible");
        StringBuilder message = new StringBuilder().append(preview.material()).append(" / ")
                .append(preview.part()).append(" [").append(status).append("]");
        new TreeMap<>(preview.stats()).forEach((name, value) ->
                message.append(System.lineSeparator()).append(String.format(Locale.ROOT, "%s = %.4f", name, value)));
        context.player().displayClientMessage(Component.literal(message.toString()), false);
        Forgebound.LOGGER.debug("Castbound DME received preview {}", message);
    }
}
