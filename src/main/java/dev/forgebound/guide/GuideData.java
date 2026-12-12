package dev.forgebound.guide;

import dev.forgebound.compat.recipes.BrowserRecipe;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

final class GuideData {
    private static final int INDEX_CHUNK_SIZE = 256;
    static final int PAGE_LINE_LIMIT = 320;
    static final int RECIPE_CHOICES = 16;

    private GuideData() {}

    enum Section {
        MATERIALS, PARTS, RECIPES, ACQUISITION, ELEMENTS, SURVEY;

        String label() { return "guide.forgebound.section." + name().toLowerCase(Locale.ROOT); }
    }

    enum Volume {
        BEGINNER("encyclopedia", "beginner", Section.ACQUISITION),
        MATERIALS("materials_manual", "materials", Section.MATERIALS),
        SMELTING("smelting_manual", "smelting", Section.RECIPES),
        WEAPONRY("weaponry_manual", "weaponry", Section.PARTS),
        NOTES("workshop_notes", "notes", Section.ELEMENTS);

        final String item;
        final String chapter;
        final Section indexSection;

        Volume(String item, String chapter, Section indexSection) {
            this.item = item;
            this.chapter = chapter;
            this.indexSection = indexSection;
        }

        Component title() { return Component.translatable("item.forgebound." + item); }

    }

    record OpenManual(Volume volume, UUID revision) implements CustomPacketPayload {
        static final Type<OpenManual> TYPE = payloadType("open_manual");
        static final StreamCodec<ByteBuf, OpenManual> CODEC = StreamCodec.composite(
                ByteBufCodecs.idMapper(index -> Volume.values()[index], Volume::ordinal), OpenManual::volume,
                UUIDUtil.STREAM_CODEC, OpenManual::revision, OpenManual::new);
        @Override public Type<OpenManual> type() { return TYPE; }
    }

    static final StreamCodec<ByteBuf, Component> TEXT = ByteBufCodecs.fromCodec(ComponentSerialization.CODEC);

    record Key(Section section, ResourceLocation id) {
        static final StreamCodec<ByteBuf, Key> CODEC = StreamCodec.composite(
                ByteBufCodecs.idMapper(ordinal -> Section.values()[ordinal], Section::ordinal), Key::section,
                ResourceLocation.STREAM_CODEC, Key::id, Key::new);
    }

    record Entry(Key key, Component title) {
        static final StreamCodec<ByteBuf, Entry> CODEC = StreamCodec.composite(
                Key.CODEC, Entry::key, TEXT, Entry::title, Entry::new);
    }

    record Line(Component text, Optional<Key> link) {
        static final StreamCodec<ByteBuf, Line> CODEC = StreamCodec.composite(
                TEXT, Line::text, ByteBufCodecs.optional(Key.CODEC), Line::link, Line::new);

        static Line text(Component text) { return new Line(text, Optional.empty()); }
        static Line link(Component text, Key target) { return new Line(text, Optional.of(target)); }
    }

    record Index(UUID revision, ResourceLocation preset, List<Entry> entries) {
        List<IndexChunk> chunks() {
            var chunks = new ArrayList<IndexChunk>();
            for (int offset = 0; offset < entries.size();) {
                int end = offset + Math.min(INDEX_CHUNK_SIZE, entries.size() - offset);
                chunks.add(new IndexChunk(revision, preset, offset, entries.size(), entries.subList(offset, end)));
                offset = end;
            }
            return List.copyOf(chunks);
        }
    }

    record IndexChunk(UUID revision, ResourceLocation preset, int offset, int total, List<Entry> entries)
            implements CustomPacketPayload {
        static final Type<IndexChunk> TYPE = payloadType("guide_index_chunk");
        static final StreamCodec<ByteBuf, IndexChunk> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, IndexChunk::revision,
                ResourceLocation.STREAM_CODEC, IndexChunk::preset,
                ByteBufCodecs.VAR_INT, IndexChunk::offset,
                ByteBufCodecs.VAR_INT, IndexChunk::total,
                Entry.CODEC.apply(ByteBufCodecs.list(INDEX_CHUNK_SIZE)), IndexChunk::entries, IndexChunk::new);

        IndexChunk {
            if (total < 1 || offset < 0 || offset >= total || entries.isEmpty()
                    || entries.size() > Math.min(INDEX_CHUNK_SIZE, total - offset)) {
                throw new IllegalArgumentException("Invalid encyclopedia index segment");
            }
            entries = List.copyOf(entries);
        }

        @Override public Type<IndexChunk> type() { return TYPE; }
    }

    static final class IndexAssembly {
        private final List<Entry> entries = new ArrayList<>();
        private IndexChunk first;

        Index accept(IndexChunk chunk) {
            if (chunk.offset() == 0) {
                entries.clear();
                first = chunk;
            }
            if (first == null || !first.revision().equals(chunk.revision()) || !first.preset().equals(chunk.preset())
                    || first.total() != chunk.total() || entries.size() != chunk.offset()) return null;
            entries.addAll(chunk.entries());
            if (entries.size() != chunk.total()) return null;
            var complete = new Index(chunk.revision(), chunk.preset(), List.copyOf(entries));
            entries.clear();
            first = null;
            return complete;
        }

    }

    record IndexReady(UUID revision) implements CustomPacketPayload {
        static final Type<IndexReady> TYPE = payloadType("guide_index_ready");
        static final StreamCodec<ByteBuf, IndexReady> CODEC =
                StreamCodec.composite(UUIDUtil.STREAM_CODEC, IndexReady::revision, IndexReady::new);
        @Override public Type<IndexReady> type() { return TYPE; }
    }

    record Reopen(UUID revision) implements CustomPacketPayload {
        static final Type<Reopen> TYPE = payloadType("guide_reopen");
        static final StreamCodec<ByteBuf, Reopen> CODEC =
                StreamCodec.composite(UUIDUtil.STREAM_CODEC, Reopen::revision, Reopen::new);
        @Override public Type<Reopen> type() { return TYPE; }
    }

    record Request(UUID revision, Key key, int page) implements CustomPacketPayload {
        static final Type<Request> TYPE = payloadType("guide_request");
        static final StreamCodec<ByteBuf, Request> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, Request::revision, Key.CODEC, Request::key,
                ByteBufCodecs.VAR_INT, Request::page, Request::new);
        @Override public Type<Request> type() { return TYPE; }
    }

    record RecipeCell(List<ResourceLocation> items) {
        static final StreamCodec<ByteBuf, RecipeCell> CODEC = ResourceLocation.STREAM_CODEC
                .apply(ByteBufCodecs.list(RECIPE_CHOICES)).map(RecipeCell::new, RecipeCell::items);
        RecipeCell { items = List.copyOf(items); }
    }

    record RecipeCard(int width, int height, List<RecipeCell> cells, ResourceLocation result, int count, boolean shapeless) {
        static final StreamCodec<ByteBuf, RecipeCard> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, RecipeCard::width, ByteBufCodecs.VAR_INT, RecipeCard::height,
                RecipeCell.CODEC.apply(ByteBufCodecs.list(9)), RecipeCard::cells,
                ResourceLocation.STREAM_CODEC, RecipeCard::result, ByteBufCodecs.VAR_INT, RecipeCard::count,
                ByteBufCodecs.BOOL, RecipeCard::shapeless, RecipeCard::new);

        RecipeCard {
            if (width < 1 || width > 3 || height < 1 || height > 3 || cells.size() != width * height || count < 1) {
                throw new IllegalArgumentException("Invalid guide recipe card");
            }
            cells = List.copyOf(cells);
        }
    }

    record GridCell(List<ItemStack> items) {
        static final StreamCodec<RegistryFriendlyByteBuf, GridCell> CODEC = ItemStack.STREAM_CODEC
                .apply(ByteBufCodecs.list(RECIPE_CHOICES)).map(GridCell::new, GridCell::items);
        GridCell { items = List.copyOf(items); }
    }

    record RecipeGrid(int width, int height, List<GridCell> cells, ItemStack result, boolean shapeless) {
        static final StreamCodec<RegistryFriendlyByteBuf, RecipeGrid> CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, RecipeGrid::width, ByteBufCodecs.VAR_INT, RecipeGrid::height,
                GridCell.CODEC.apply(ByteBufCodecs.list(9)), RecipeGrid::cells,
                ItemStack.STREAM_CODEC, RecipeGrid::result, ByteBufCodecs.BOOL, RecipeGrid::shapeless, RecipeGrid::new);

        RecipeGrid {
            if (width < 1 || width > 3 || height < 1 || height > 3 || cells.size() != width * height || result.isEmpty()) {
                throw new IllegalArgumentException("Invalid guide recipe grid");
            }
            cells = List.copyOf(cells);
        }

        RecipeCard legacy() {
            var ids = cells.stream().map(cell -> new RecipeCell(cell.items().stream()
                    .map(item -> BuiltInRegistries.ITEM.getKey(item.getItem())).distinct().toList())).toList();
            return new RecipeCard(width, height, ids, BuiltInRegistries.ITEM.getKey(result.getItem()), result.getCount(), shapeless);
        }

        static Optional<RecipeGrid> fromLegacy(RecipeCard card) {
            return BuiltInRegistries.ITEM.getOptional(card.result()).map(item -> new ItemStack(item, card.count()))
                    .filter(stack -> !stack.isEmpty()).map(result -> {
                var cells = card.cells().stream().map(cell -> new GridCell(cell.items().stream().flatMap(id -> BuiltInRegistries.ITEM
                        .getOptional(id).map(ItemStack::new).stream()).filter(stack -> !stack.isEmpty()).toList())).toList();
                return new RecipeGrid(card.width(), card.height(), cells, result, card.shapeless());
            });
        }
    }

    record CraftingDiagram(UUID revision, Key key, RecipeGrid grid) implements CustomPacketPayload {
        static final Type<CraftingDiagram> TYPE = payloadType("guide_crafting_diagram");
        static final StreamCodec<RegistryFriendlyByteBuf, CraftingDiagram> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, CraftingDiagram::revision, Key.CODEC, CraftingDiagram::key,
                RecipeGrid.CODEC, CraftingDiagram::grid, CraftingDiagram::new);
        @Override public Type<CraftingDiagram> type() { return TYPE; }
    }

    private static final int LEGACY_FOUNDRY_TOPICS = 3;

    enum ProcessTopic {
        MELT_COPPER, CAST_COPPER, ALLOY_BRONZE, FORM_PICKAXE_HEAD, ASSEMBLE_PICKAXE, REPAIR_PICKAXE, REPLACE_PICKAXE_HEAD;

        boolean legacyFoundry() { return ordinal() < LEGACY_FOUNDRY_TOPICS; }
        ResourceLocation key() { return ResourceLocation.fromNamespaceAndPath("forgebound", "process/" + name().toLowerCase(Locale.ROOT)); }
    }

    record ProcessCard(ProcessTopic topic, Key key, BrowserRecipe diagram) {
        static final StreamCodec<RegistryFriendlyByteBuf, ProcessCard> CODEC = StreamCodec.composite(
                ByteBufCodecs.idMapper(id -> ProcessTopic.values()[id], ProcessTopic::ordinal), ProcessCard::topic,
                Key.CODEC, ProcessCard::key, BrowserRecipe.CODEC, ProcessCard::diagram, ProcessCard::new);
    }

    record ProcessCards(UUID revision, List<ProcessCard> cards) implements CustomPacketPayload {
        static final Type<ProcessCards> TYPE = payloadType("guide_process_cards");
        static final StreamCodec<RegistryFriendlyByteBuf, ProcessCards> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, ProcessCards::revision, ProcessCard.CODEC.apply(ByteBufCodecs.list(ProcessTopic.values().length)),
                ProcessCards::cards, ProcessCards::new);

        ProcessCards { cards = List.copyOf(cards); }
        @Override public Type<ProcessCards> type() { return TYPE; }
    }

    // Previous versions of the optional channel accept only the original three topic ordinals.
    record FoundryCards(UUID revision, List<ProcessCard> cards) implements CustomPacketPayload {
        static final Type<FoundryCards> TYPE = payloadType("guide_foundry_cards");
        static final StreamCodec<RegistryFriendlyByteBuf, FoundryCards> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, FoundryCards::revision, ProcessCard.CODEC.apply(ByteBufCodecs.list(LEGACY_FOUNDRY_TOPICS)),
                FoundryCards::cards, FoundryCards::new);

        FoundryCards { cards = List.copyOf(cards); }
        @Override public Type<FoundryCards> type() { return TYPE; }
    }

    static ResourceLocation modifierCard(String modifier) {
        return ResourceLocation.fromNamespaceAndPath("forgebound", "modifier/" + modifier);
    }

    record ManualCard(ResourceLocation topic, Key key, BrowserRecipe diagram) {
        static final StreamCodec<RegistryFriendlyByteBuf, ManualCard> CODEC = StreamCodec.composite(
                ResourceLocation.STREAM_CODEC, ManualCard::topic, Key.CODEC, ManualCard::key,
                BrowserRecipe.CODEC, ManualCard::diagram, ManualCard::new);

        static ManualCard fromProcess(ProcessCard card) { return new ManualCard(card.topic().key(), card.key(), card.diagram()); }
    }

    record ManualCards(UUID revision, List<ManualCard> cards) implements CustomPacketPayload {
        static final Type<ManualCards> TYPE = payloadType("guide_manual_cards");
        static final StreamCodec<RegistryFriendlyByteBuf, ManualCards> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, ManualCards::revision, ManualCard.CODEC.apply(ByteBufCodecs.list(64)),
                ManualCards::cards, ManualCards::new);

        ManualCards { cards = List.copyOf(cards); }
        @Override public Type<ManualCards> type() { return TYPE; }
    }

    record AssemblyDiagram(UUID revision, Key key, BrowserRecipe recipe) implements CustomPacketPayload {
        static final Type<AssemblyDiagram> TYPE = payloadType("guide_assembly_diagram");
        static final StreamCodec<RegistryFriendlyByteBuf, AssemblyDiagram> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, AssemblyDiagram::revision, Key.CODEC, AssemblyDiagram::key,
                BrowserRecipe.CODEC, AssemblyDiagram::recipe, AssemblyDiagram::new);

        @Override public Type<AssemblyDiagram> type() { return TYPE; }
    }

    record RecipeDiagram(UUID revision, Key key, BrowserRecipe recipe) implements CustomPacketPayload {
        static final Type<RecipeDiagram> TYPE = payloadType("guide_recipe_diagram");
        static final StreamCodec<RegistryFriendlyByteBuf, RecipeDiagram> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, RecipeDiagram::revision, Key.CODEC, RecipeDiagram::key,
                BrowserRecipe.CODEC, RecipeDiagram::recipe, RecipeDiagram::new);

        @Override public Type<RecipeDiagram> type() { return TYPE; }
    }

    record Page(UUID revision, Key key, int number, int total, List<Line> lines, Optional<RecipeCard> recipe) implements CustomPacketPayload {
        static final Type<Page> TYPE = payloadType("guide_page");
        static final StreamCodec<ByteBuf, Page> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, Page::revision, Key.CODEC, Page::key,
                ByteBufCodecs.VAR_INT, Page::number, ByteBufCodecs.VAR_INT, Page::total,
                Line.CODEC.apply(ByteBufCodecs.list(PAGE_LINE_LIMIT)), Page::lines,
                ByteBufCodecs.optional(RecipeCard.CODEC), Page::recipe, Page::new);

        Page {
            if (number < 0 || number >= total || lines.size() > PAGE_LINE_LIMIT) {
                throw new IllegalArgumentException("Invalid encyclopedia detail page");
            }
            lines = List.copyOf(lines);
        }

        @Override public Type<Page> type() { return TYPE; }
    }

    private static <T extends CustomPacketPayload> CustomPacketPayload.Type<T> payloadType(String name) {
        return new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath("forgebound", name));
    }
}
