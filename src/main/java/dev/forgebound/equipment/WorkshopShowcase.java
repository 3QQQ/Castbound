package dev.forgebound.equipment;

import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.MaterialSync;
import net.minecraft.network.Connection;
import net.minecraft.core.UUIDUtil;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.function.Predicate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/** Representative creative stacks from the recipes and definitions loaded by this server. */
public final class WorkshopShowcase {
    private static final int MAX_ITEMS = 256;
    private static final Map<Connection, Payload> CLIENT = new WeakHashMap<>();

    private WorkshopShowcase() {}

    public static void register(PayloadRegistrar registrar) {
        registrar.playToClient(Payload.TYPE, Payload.CODEC, (payload, context) -> {
            var connection = context.connection();
            MaterialSync.clientRevision(connection).ifPresent(revision -> accept(connection, revision, payload));
        });
    }

    public static void send(ServerPlayer player, UUID revision) {
        PacketDistributor.sendToPlayer(player, new Payload(revision, build(player)));
    }

    static List<ItemStack> received(Connection connection) {
        return MaterialSync.clientRevision(connection).map(revision -> received(connection, revision)).orElse(List.of());
    }

    private static void accept(Connection connection, UUID active, Payload payload) {
        if (payload.revision().equals(active)) CLIENT.put(connection, payload);
    }

    private static List<ItemStack> received(Connection connection, UUID active) {
        var payload = CLIENT.get(connection);
        return payload != null && payload.revision().equals(active) ? payload.stacks() : List.of();
    }

    private record Payload(UUID revision, List<ItemStack> stacks) implements CustomPacketPayload {
        private static final Type<Payload> TYPE = new Type<>(EquipmentContent.id("workshop_showcase"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Payload> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, Payload::revision,
                ItemStack.STREAM_CODEC.apply(ByteBufCodecs.list(MAX_ITEMS)), Payload::stacks, Payload::new);

        private Payload { stacks = List.copyOf(stacks); }

        @Override public Type<Payload> type() { return TYPE; }
    }

    static List<ItemStack> build(ServerPlayer player) {
        var level = player.serverLevel();
        var catalog = MaterialReload.get(player.server.getResourceManager());
        var candidates = EffectiveAssemblyCatalog.catalogue(level, EffectiveRecipeCatalog.current(level));
        var advancements = new HashMap<ResourceLocation,Boolean>();
        Predicate<ResourceLocation> unlocked = id -> advancements.computeIfAbsent(id, key -> MaterialSync.hasAdvancement(player,key));
        Predicate<ToolPartDefinition> allowed = definition -> EffectiveAssemblyCatalog.allowed(catalog,definition,unlocked);

        var starter = EffectiveAssemblyCatalog.starterPickaxe(candidates.recipes()).orElse(null);
        var byKind = new EnumMap<ToolKind,List<EffectiveAssemblyCatalog.Recipe>>(ToolKind.class);
        candidates.recipes().stream().sorted(Comparator
                .comparing((EffectiveAssemblyCatalog.Recipe row) -> row != starter)
                .thenComparing(row -> WorkshopDefaults.generated(row.id())))
                .forEach(row -> byKind.computeIfAbsent(row.tool().kind(),ignored -> new ArrayList<>()).add(row));

        var samples = new ArrayList<ItemStack>();
        for (var kind : ToolKind.stationOrder(false)) {
            if (kind == ToolKind.PLATE_SHIELD) {
                candidates.shields().stream().filter(shield -> EquipmentContent.traitParts(shield).stream().allMatch(part ->
                        catalog.blocker(part.material(),part.model(),unlocked).isEmpty())).findFirst().ifPresent(samples::add);
                continue;
            }
            for (var row : byKind.getOrDefault(kind,List.of())) {
                var sample = EffectiveAssemblyCatalog.unlockedExample(level,row,allowed);
                if (sample.isEmpty()) continue;
                samples.add(sample);
                break;
            }
        }
        var parts = new LinkedHashMap<String,ToolPart>();
        for (var part : candidates.parts()) {
            if (!part.dataDefined()) continue;
            var pattern = WorkshopDefaults.patternOf(part.id());
            String group = pattern.isEmpty() ? part.model().toString() : pattern;
            if (!parts.containsKey(group) && allowed.test(part.definition())) parts.put(group,part);
        }
        parts.values().stream().limit(MAX_ITEMS - samples.size()).map(ToolPart::asItem).forEach(samples::add);
        return samples.stream().map(stack -> stack.copyWithCount(1)).toList();
    }
}
