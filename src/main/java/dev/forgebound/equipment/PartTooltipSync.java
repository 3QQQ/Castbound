package dev.forgebound.equipment;

import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.MaterialSync;
import io.netty.buffer.Unpooled;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.Connection;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.WeakHashMap;

/** Publishes loose-part trait names without adding components to stackable recipe ingredients. */
public final class PartTooltipSync {
    private static final int IDS_PER_GROUP = 64;
    private static final int GROUPS_PER_PAGE = 128;
    private static final int PAGE_BYTES = 192 * 1024;
    private static final Map<MinecraftServer,Bundle> SERVER = new WeakHashMap<>();
    private static final Map<Connection,Incoming> RECEIVING = new WeakHashMap<>();
    private static final Map<Connection,Names> CLIENT = new WeakHashMap<>();

    private record MaterialModel(ResourceLocation material,ResourceLocation model) {}
    private record Bundle(UUID revision,List<Page> pages) {}
    private record Incoming(UUID revision,int next,Map<ResourceLocation,List<Component>> parts) {}
    private record Names(UUID revision,Map<ResourceLocation,List<Component>> parts) {}

    private record Group(List<Component> names,List<ResourceLocation> ids) {
        private static final StreamCodec<RegistryFriendlyByteBuf,Group> CODEC = StreamCodec.composite(
                ComponentSerialization.STREAM_CODEC.apply(ByteBufCodecs.list(192)), Group::names,
                ResourceLocation.STREAM_CODEC.apply(ByteBufCodecs.list(IDS_PER_GROUP)), Group::ids,
                Group::new);
    }

    private record Page(UUID revision,int index,boolean last,List<Group> groups) implements CustomPacketPayload {
        private static final Type<Page> TYPE = new Type<>(EquipmentContent.id("part_tooltips"));
        private static final StreamCodec<RegistryFriendlyByteBuf,Page> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, Page::revision,
                ByteBufCodecs.VAR_INT, Page::index,
                ByteBufCodecs.BOOL, Page::last,
                Group.CODEC.apply(ByteBufCodecs.list(GROUPS_PER_PAGE)), Page::groups,
                Page::new);
        @Override public Type<Page> type() { return TYPE; }
    }

    private PartTooltipSync() {}

    public static void register(PayloadRegistrar registrar) {
        registrar.playToClient(Page.TYPE,Page.CODEC,(page,context)->MaterialSync.clientRevision(context.connection())
                .ifPresent(revision->accept(context.connection(),revision,page)));
    }

    public static void send(ServerPlayer player,UUID revision) {
        for (var page : pages(player.server,revision)) PacketDistributor.sendToPlayer(player,page);
    }

    private static List<Page> pages(MinecraftServer server,UUID revision) {
        var current = SERVER.get(server);
        if (current == null || !current.revision().equals(revision)) {
            current = new Bundle(revision,build(server,revision));
            SERVER.put(server,current);
        }
        return current.pages();
    }

    private static List<Page> build(MinecraftServer server,UUID revision) {
        var resources = server.getResourceManager();
        var rules = MaterialReload.traitRules(resources);
        var knownMaterials = MaterialReload.get(resources).materialIds();
        var uses = PartInformation.partUses(resources);
        var parts = new TreeMap<>(MaterialReload.toolParts(resources));
        BuiltInRegistries.ITEM.entrySet().forEach(entry->{
            if (entry.getValue() instanceof PickaxePartItem nativePart) parts.put(entry.getKey().location(),nativePart.definition());
        });
        var possible = new HashMap<MaterialModel,Boolean>();
        var grouped = new LinkedHashMap<List<Component>,List<ResourceLocation>>();
        parts.forEach((id,part)->{
            var traits = Map.<ResourceLocation,Integer>of();
            if (part.core().isPresent() || possible.computeIfAbsent(new MaterialModel(part.material(),part.model()),key ->
                    !knownMaterials.contains(key.material()) || !rules.materialPreview(key.material(),key.model()).isEmpty())) {
                traits = PartInformation.visibleTraits(rules,uses,id,part);
            }
            var names = PartInformation.looseNames(rules,id,part,traits).stream().limit(192).toList();
            if (!names.isEmpty()) grouped.computeIfAbsent(names,ignored->new ArrayList<>()).add(id);
        });
        var buffer = new RegistryFriendlyByteBuf(Unpooled.buffer(),server.registryAccess());
        try {
            return partition(revision,grouped,buffer);
        } finally {
            buffer.release();
        }
    }

    private static List<Page> partition(UUID revision,Map<List<Component>,List<ResourceLocation>> grouped,RegistryFriendlyByteBuf buffer) {
        var groups = new ArrayList<Group>();
        var pages = new ArrayList<Page>();
        int bytes = 0;
        for (var entry : grouped.entrySet()) {
            var ids = entry.getValue();
            for (int offset=0; offset<ids.size(); offset+=IDS_PER_GROUP) {
                var group = new Group(entry.getKey(),List.copyOf(ids.subList(offset,Math.min(offset+IDS_PER_GROUP,ids.size()))));
                buffer.clear();
                Group.CODEC.encode(buffer,group);
                int size = buffer.writerIndex();
                if (size > PAGE_BYTES) continue; // Detailed hover inspection is still available for an oversized custom entry.
                if (bytes+size > PAGE_BYTES || groups.size() == GROUPS_PER_PAGE) {
                    pages.add(new Page(revision,pages.size(),false,List.copyOf(groups)));
                    groups.clear();
                    bytes = 0;
                }
                groups.add(group);
                bytes += size;
            }
        }
        pages.add(new Page(revision,pages.size(),true,List.copyOf(groups)));
        return List.copyOf(pages);
    }

    private static void accept(Connection connection,UUID revision,Page page) {
        if (!page.revision().equals(revision) || page.index()<0) return;
        if (page.index()==0) RECEIVING.put(connection,new Incoming(revision,0,new HashMap<>()));
        var incoming = RECEIVING.get(connection);
        if (incoming == null || incoming.next()!=page.index() || !incoming.revision().equals(revision)) return;
        for (var group : page.groups()) {
            var names = List.copyOf(group.names());
            group.ids().forEach(id->incoming.parts().put(id,names));
        }
        if (page.last()) {
            CLIENT.put(connection,new Names(revision,Map.copyOf(incoming.parts())));
            RECEIVING.remove(connection);
        } else {
            RECEIVING.put(connection,new Incoming(revision,incoming.next()+1,incoming.parts()));
        }
    }

    @org.jetbrains.annotations.Nullable
    static List<Component> names(Connection connection,UUID revision,ItemStack stack) {
        var names = CLIENT.get(connection);
        if (names == null || !names.revision().equals(revision)) return null;
        ResourceLocation part = null;
        if (stack.getItem() instanceof PickaxePartItem) part = BuiltInRegistries.ITEM.getKey(stack.getItem());
        else if (stack.getItem() instanceof DataToolPartItem) part = stack.get(EquipmentContent.PART_DEFINITION.get());
        return part == null ? List.of() : names.parts().getOrDefault(part,List.of());
    }

    public static void clear(Connection connection) {
        CLIENT.remove(connection);
        RECEIVING.remove(connection);
    }
}
