package dev.forgebound.compat.recipes;

import dev.forgebound.Forgebound;
import dev.forgebound.material.MaterialSync;
import dev.forgebound.processing.RecipeSource;
import io.netty.buffer.Unpooled;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.Connection;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.UUID;

/** Sends resolved recipe data before NeoForge triggers the normal client recipe reload. */
public final class BrowserSync {
    private static final int CHUNK_SIZE = 64;
    private static final int CHUNK_BYTES = 384*1024;
    private static final Map<MinecraftServer, Bundle> SERVER = new WeakHashMap<>();
    private static final Map<Connection, Assembly> INCOMING = new WeakHashMap<>();
    private static final Map<Connection, Recipes> CLIENT = Collections.synchronizedMap(new WeakHashMap<>());

    private record Bundle(UUID revision, RecipeSource source, List<Chunk> chunks) {}
    private record Assembly(UUID revision, int total, List<BrowserRecipe> rows) {}
    private record Recipes(UUID revision, List<BrowserRecipe> rows) {}

    private BrowserSync() {}

    public static void register(RegisterPayloadHandlersEvent event) {
        if (FMLEnvironment.dist.isClient() && !ModList.get().isLoaded("jei") && !ModList.get().isLoaded("emi")) return;
        event.registrar("10").optional().playToClient(Chunk.TYPE, Chunk.CODEC, BrowserSync::receive);
    }

    public static void send(ServerPlayer player, UUID revision) {
        if (!player.connection.hasChannel(Chunk.TYPE)) return;
        for (var chunk : bundle(player.server, revision).chunks()) PacketDistributor.sendToPlayer(player, chunk);
    }

    private static Bundle bundle(MinecraftServer server, UUID revision) {
        var source = RecipeSource.current(server.overworld());
        var bundle = SERVER.get(server);
        if (bundle == null || bundle.source() != source || !bundle.revision().equals(revision)) {
            bundle = new Bundle(revision, source, build(server, revision));
            SERVER.put(server, bundle);
        }
        return bundle;
    }

    public static List<BrowserRecipe> recipes(Connection connection) {
        var active = MaterialSync.clientRevision(connection).orElse(null);
        return recipes(connection, active);
    }

    private static List<BrowserRecipe> recipes(Connection connection, UUID revision) {
        var recipes = CLIENT.get(connection);
        return recipes != null && recipes.revision().equals(revision) ? recipes.rows() : List.of();
    }

    private static List<Chunk> build(MinecraftServer server, UUID revision) {
        var recipes = BrowserCatalog.load(server.overworld());
        if (recipes.isEmpty()) return List.of(new Chunk(revision, 0, 0, List.of()));
        var chunks = new ArrayList<Chunk>();
        var measure = new RegistryFriendlyByteBuf(Unpooled.buffer(),server.registryAccess());
        try {
            int offset=0;
            int bytes=0;
            for (int index=0;index<recipes.size();index++) {
                measure.clear();
                BrowserRecipe.CODEC.encode(measure,recipes.get(index));
                int size=measure.writerIndex();
                if (index>offset && (index-offset>=CHUNK_SIZE || bytes+size>CHUNK_BYTES)) {
                    chunks.add(new Chunk(revision,offset,recipes.size(),recipes.subList(offset,index)));
                    offset=index;
                    bytes=0;
                }
                bytes+=size;
            }
            chunks.add(new Chunk(revision,offset,recipes.size(),recipes.subList(offset,recipes.size())));
        } finally {
            measure.release();
        }
        return List.copyOf(chunks);
    }

    private static void receive(Chunk chunk, IPayloadContext context) {
        var connection = context.connection();
        MaterialSync.clientRevision(connection).ifPresent(revision -> accept(connection, revision, chunk));
    }

    private static void accept(Connection connection, UUID revision, Chunk chunk) {
        if (!chunk.revision().equals(revision) || chunk.offset() < 0 || chunk.total() < 0
                || (long) chunk.offset() + chunk.recipes().size() > chunk.total()) return;
        if (chunk.offset() == 0) INCOMING.put(connection, new Assembly(revision, chunk.total(), new ArrayList<>()));
        var assembly = INCOMING.get(connection);
        if (assembly == null || !assembly.revision().equals(revision) || assembly.total() != chunk.total()
                || assembly.rows().size() != chunk.offset()) return;
        assembly.rows().addAll(chunk.recipes());
        if (assembly.rows().size() == chunk.total()) {
            CLIENT.put(connection, new Recipes(revision, List.copyOf(assembly.rows())));
            INCOMING.remove(connection);
        }
    }

    private record Chunk(UUID revision, int offset, int total, List<BrowserRecipe> recipes) implements CustomPacketPayload {
        static final Type<Chunk> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, "browser_recipes"));
        static final StreamCodec<RegistryFriendlyByteBuf, Chunk> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, Chunk::revision, ByteBufCodecs.VAR_INT, Chunk::offset, ByteBufCodecs.VAR_INT, Chunk::total,
                BrowserRecipe.CODEC.apply(ByteBufCodecs.list(CHUNK_SIZE)), Chunk::recipes, Chunk::new);

        @Override public Type<Chunk> type() { return TYPE; }
    }
}
