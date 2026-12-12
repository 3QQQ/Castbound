package dev.forgebound.guide;

import dev.forgebound.Forgebound;
import dev.forgebound.compat.recipes.BrowserLayout;
import dev.forgebound.compat.recipes.BrowserRecipe;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.PageButton;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Draws the two-page reader with the Mantle book atlas used by Tinkers' Construct. */
final class WorkshopManualScreen extends Screen {
    private static final ResourceLocation BOOK = ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, "textures/gui/manual/book.png");
    private static final int BOOK_WIDTH = 412;
    private static final int BOOK_HEIGHT = 200;
    private static final int TEXT = 0xff33281c;
    private static final int LINK = 0xff1b5671;
    private static final int PAGE_WIDTH = 165;
    private static final int TITLE_Y = 19;
    private static final int TITLE_ROW = 11;
    private static final int RECIPE_PREVIEW = GuideRecipeDiagram.GRID_PREVIEW_HEIGHT;
    private static final int PLAN_PREVIEW = 13 + 64 + 14;
    private static final int ASSEMBLY_PREVIEW = GuideRecipeDiagram.ASSEMBLY_HEIGHT + 27;
    private static final int MODIFIER_PREVIEW = 103;
    private final GuideData.Volume volume;
    private final List<ManualContents.Topic> topics;
    private final List<Hit> links = new ArrayList<>();
    private final List<IconHit> items = new ArrayList<>();
    private final Map<GuideData.Key, GuideData.RecipeGrid> recipeGrids = new HashMap<>();
    private final Set<GuideData.Key> recipeReplies = new HashSet<>();
    private final Set<GuideData.Key> requested = new HashSet<>();
    private final Map<String, Integer> chapterPages = new HashMap<>();
    private List<PrintedPage> pages = List.of();
    private int contentsPage;
    private GuideData.Index recipeIndex;
    private Button previous;
    private Button next;
    private Button catalog;
    private Button contents;
    private float scale;
    private int bookX;
    private int bookY;
    private int page;

    private record Hit(int x, int y, int width, int height, Component text, Runnable select) {
        Hit(int x, int y, int width, Component text, Runnable select) { this(x, y, width, 10, text, select); }
        boolean contains(double dx, double dy) { return dx >= x && dx < x + width && dy >= y && dy < y + height; }
    }

    private record IconHit(int x, int y, ItemStack stack, Component note) {
        boolean contains(double dx, double dy) { return dx >= x && dx < x + 16 && dy >= y && dy < y + 16; }
    }

    private enum PageKind { INTRO, CONTENTS, TOPIC }

    private record PrintedPage(PageKind kind, ManualContents.Topic topic, int fragment, Component title,
                               List<FormattedCharSequence> heading, int bodyTop,
                               List<FormattedCharSequence> text, List<GuideData.Key> references) {}

    WorkshopManualScreen(GuideData.Volume volume) {
        super(volume.title());
        this.volume = volume;
        topics = ManualContents.topics(volume);
    }

    @Override
    protected void init() {
        scale = Math.clamp(Math.min((width - 12F) / BOOK_WIDTH, (height - 38F) / BOOK_HEIGHT), 0.05F, 1F);
        bookX = (width - Math.round(BOOK_WIDTH * scale)) / 2;
        bookY = (height - Math.round(BOOK_HEIGHT * scale) - 24) / 2;
        layoutPages();
        previous = addRenderableWidget(new PageButton(x(20), y(174), false, button -> changePage(-2), true));
        next = addRenderableWidget(new PageButton(x(BOOK_WIDTH - 23 / scale - 20), y(174), true,
                button -> changePage(2), true));
        contents = addRenderableWidget(Button.builder(GuideCatalog.label("book.contents"), button -> goTo(contentsPage))
                .bounds(width / 2 - 104, y(BOOK_HEIGHT) + 5, 74, 20).build());
        catalog = addRenderableWidget(Button.builder(GuideCatalog.label("catalog"),
                button -> GuideClient.openIndex(volume.indexSection, this))
                .bounds(width / 2 - 26, y(BOOK_HEIGHT) + 5, 130, 20).build());
        updateNavigation();
    }

    private void layoutPages() {
        var anchor = page < pages.size() ? pages.get(page) : null;
        var layout = new ArrayList<PrintedPage>();
        chapterPages.clear();
        contentsPage = -1;
        if (volume != GuideData.Volume.NOTES) {
            addPages(layout, PageKind.INTRO, null, getTitle(), ManualContents.text(volume, "intro"), List.of(), 24);
            contentsPage = layout.size();
            var title = GuideCatalog.label("book.contents");
            layout.add(new PrintedPage(PageKind.CONTENTS, null, 0, title, heading(title), 0, List.of(), List.of()));
        }
        for (var topic : topics) {
            chapterPages.put(topic.id(), layout.size());
            var references = new ArrayList<GuideData.Key>();
            topic.card().ifPresent(references::add);
            references.addAll(topic.references());
            int preview = topic.id().startsWith("modifier/") ? MODIFIER_PREVIEW
                    : topic.process().filter(GuideData.ProcessTopic.ASSEMBLE_PICKAXE.key()::equals).isPresent() ? ASSEMBLY_PREVIEW
                    : topic.card().isPresent() || topic.process().isPresent() ? RECIPE_PREVIEW
                    : isPlan(topic) ? PLAN_PREVIEW : topic.icons().isEmpty() ? 0 : 23;
            addPages(layout, PageKind.TOPIC, topic, topic.title(volume), topic.body(volume), references, preview);
        }
        pages = List.copyOf(layout);
        if (anchor == null) return;
        int target = anchor.kind() == PageKind.CONTENTS ? contentsPage
                : anchor.topic() == null ? 0 : chapterPages.getOrDefault(anchor.topic().id(), 0);
        int distance = 0;
        while (distance < anchor.fragment() && target + distance + 1 < pages.size()) {
            var candidate = pages.get(target + distance + 1);
            if (candidate.kind() != anchor.kind() || candidate.topic() != anchor.topic()) break;
            distance++;
        }
        page = (target + distance) / 2 * 2;
    }

    private void addPages(List<PrintedPage> layout, PageKind kind, ManualContents.Topic topic, Component title,
                          Component body, List<GuideData.Key> references, int previewHeight) {
        var header = heading(title);
        int nextTop = headingBottom(header);
        var text = font.split(body, PAGE_WIDTH);
        var slices = ManualPagination.split(text.size(), references.size(), nextTop + previewHeight, nextTop);
        for (int part = 0; part < slices.size(); part++) {
            var slice = slices.get(part);
            layout.add(new PrintedPage(kind, topic, part, title, header, slice.top(), text.subList(slice.textStart(), slice.textEnd()),
                    references.subList(slice.linkStart(), slice.linkEnd())));
        }
    }

    private boolean isPlan(ManualContents.Topic topic) { return volume == GuideData.Volume.SMELTING && topic.id().equals("floor_plan"); }

    private int x(float offset) { return bookX + Math.round(offset * scale); }
    private int y(float offset) { return bookY + Math.round(offset * scale); }

    private void changePage(int amount) {
        goTo(page + amount);
    }

    private int pageCount() { return Math.ceilDiv(pages.size(), 2) * 2; }

    private void goTo(int number) {
        page = Math.clamp(number / 2 * 2, 0, pageCount() - 2);
        updateNavigation();
        requestCards();
    }

    private void updateNavigation() {
        previous.visible = page > 0;
        next.visible = page + 2 < pageCount();
        contents.active = contentsPage >= 0 && page != contentsPage / 2 * 2;
        contents.visible = contentsPage >= 0;
        catalog.active = GuideClient.hasIndex();
    }

    @Override
    public void tick() {
        catalog.active = GuideClient.hasIndex();
        requestCards();
    }

    private void requestCards() {
        var active = GuideClient.currentIndex();
        if (recipeIndex != active) {
            recipeIndex = active;
            requested.clear();
            recipeGrids.clear();
            recipeReplies.clear();
        }
        if (active == null) return;
        for (int i = page; i < Math.min(page + 2, pages.size()); i++) {
            var printed = pages.get(i);
            if (printed.topic() == null || printed.fragment() != 0) continue;
            printed.topic().card().filter(key -> GuideClient.entryTitle(key) != null && requested.add(key))
                    .ifPresent(GuideClient::requestEntry);
        }
    }

    void receive(GuideData.Page update) {
        if (update.number() == 0 && waitsFor(update.key(), update.revision())) {
            recipeReplies.add(update.key());
            if (!recipeGrids.containsKey(update.key())) update.recipe().flatMap(GuideData.RecipeGrid::fromLegacy)
                    .ifPresent(grid -> recipeGrids.put(update.key(), grid));
        }
    }

    void receive(GuideData.CraftingDiagram diagram) {
        if (waitsFor(diagram.key(), diagram.revision())) {
            recipeGrids.put(diagram.key(), diagram.grid());
        }
    }

    private boolean waitsFor(GuideData.Key key, java.util.UUID revision) {
        return recipeIndex != null && recipeIndex == GuideClient.currentIndex() && recipeIndex.revision().equals(revision)
                && requested.contains(key);
    }

    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderTransparentBackground(graphics);
        links.clear();
        items.clear();
        var pose = graphics.pose();
        pose.pushPose();
        pose.translate(bookX, bookY, 0);
        pose.scale(scale, scale, 1F);
        graphics.blit(BOOK, 0, 0, 0, 0, BOOK_WIDTH, BOOK_HEIGHT, 512, 512);
        graphics.blit(BOOK, 0, 0, 0, BOOK_HEIGHT, BOOK_WIDTH, BOOK_HEIGHT, 512, 512);
        drawPage(graphics, page, 23);
        drawPage(graphics, page + 1, BOOK_WIDTH / 2 + 19);
        pose.popPose();
    }

    private void drawPage(GuiGraphics graphics, int number, int left) {
        if (number < pages.size()) {
            var printed = pages.get(number);
            int top = drawHeading(graphics, printed, left);
            if (printed.kind() == PageKind.CONTENTS) drawContents(graphics, left, top);
            else {
                if (printed.fragment() == 0) {
                    if (printed.kind() == PageKind.INTRO) {
                        drawIcon(graphics, ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, volume.item), 1, left, top);
                    } else drawPreview(graphics, printed.topic(), left, top);
                }
                drawBody(graphics, printed, left);
            }
        }
        graphics.drawCenteredString(font, Component.literal(Integer.toString(number + 1)), left + 82, 174, TEXT);
    }

    private void drawContents(GuiGraphics graphics, int left, int top) {
        for (var chapter : ManualContents.chapters(volume)) {
            int target = chapterPages.getOrDefault(chapter.firstTopic(), 0);
            Component title = Component.literal((target + 1) + "  ").append(chapter.title(volume));
            drawIcon(graphics, chapter.icon(), 1, left, top);
            link(graphics, left + 20, top + 4, PAGE_WIDTH - 20, title, () -> goTo(target));
            top += 23;
        }
    }

    private void drawPreview(GuiGraphics graphics, ManualContents.Topic topic, int left, int top) {
        if (topic.card().isPresent()) {
            var key = topic.card().orElseThrow();
            boolean current = recipeIndex == GuideClient.currentIndex();
            var grid = current ? recipeGrids.get(key) : null;
            if (grid != null) {
                int phase = minecraft.level == null ? 0 : (int) (minecraft.level.getGameTime() / 24);
                int y = top + (RECIPE_PREVIEW - GuideRecipeDiagram.gridHeight(grid)) / 2;
                GuideRecipeDiagram.drawGrid(graphics, font, grid, left, y, TEXT, phase,
                        slot -> items.add(new IconHit(slot.x(), slot.y(), slot.stack(), null)));
            } else {
                var status = !GuideClient.hasIndex() || GuideClient.entryTitle(key) != null && (!current || !recipeReplies.contains(key))
                        ? "book.loading_recipe" : "book.no_recipe_card";
                graphics.drawString(font, font.plainSubstrByWidth(GuideCatalog.label(status).getString(), PAGE_WIDTH), left, top, TEXT, false);
            }
        } else if (topic.process().isPresent()) {
            drawProcessCard(graphics, topic.process().orElseThrow(), left, top);
        } else if (isPlan(topic)) {
            drawSmelteryPlan(graphics, left, top);
        } else if (!topic.icons().isEmpty()) {
            int position = left;
            for (var icon : topic.icons()) {
                drawIcon(graphics, icon, 1, position, top);
                position += 22;
            }
        }
    }

    private void drawBody(GuiGraphics graphics, PrintedPage printed, int left) {
        int top = printed.bodyTop();
        for (var line : printed.text()) {
            graphics.drawString(font, line, left, top, TEXT, false);
            top += ManualPagination.TEXT_ROW;
        }
        int footer = ManualPagination.BOTTOM - printed.references().size() * ManualPagination.LINK_ROW;
        for (var entry : printed.references()) {
            var active = GuideClient.manualLink(entry);
            var title = active == null ? null : GuideClient.entryTitle(active);
            if (title != null) link(graphics, left, footer, PAGE_WIDTH, Component.literal("› ").append(title),
                    () -> GuideClient.openEntry(active, this));
            footer += ManualPagination.LINK_ROW;
        }
    }

    private void drawSmelteryPlan(GuiGraphics graphics, int left, int top) {
        int baseX = left + 8;
        int wallX = left + 79;
        graphics.drawString(font, GuideCatalog.label("book.base_layer"), baseX, top, TEXT, false);
        graphics.drawString(font, GuideCatalog.label("book.wall_layer"), wallX, top, TEXT, false);
        top += 13;
        int tile = 12;
        int brick = 0xff4d4944;
        int controller = 0xffca6a38;
        int tank = 0xff992b28;
        int drain = 0xff577d8c;
        for (int z = 0; z < 3; z++) {
            for (int x = 0; x < 3; x++) drawBlockCell(graphics, baseX + x * tile, top + (z + 1) * tile, tile, brick);
        }
        for (int ring = 1; ring <= 3; ring++) {
            drawBlockCell(graphics, wallX + ring * tile, top, tile,
                    ring == 1 ? tank : ring == 2 ? controller : brick);
            drawBlockCell(graphics, wallX + ring * tile, top + 4 * tile, tile, brick);
            drawBlockCell(graphics, wallX, top + ring * tile, tile, brick);
            drawBlockCell(graphics, wallX + 4 * tile, top + ring * tile, tile, ring == 2 ? drain : brick);
        }
        int legend = top + 64;
        drawBlockCell(graphics, left, legend, 8, tank);
        graphics.drawString(font, GuideCatalog.label("book.tank"), left + 10, legend - 1, TEXT, false);
        drawBlockCell(graphics, left + 48, legend, 8, controller);
        graphics.drawString(font, GuideCatalog.label("book.controller"), left + 58, legend - 1, TEXT, false);
        drawBlockCell(graphics, left + 115, legend, 8, drain);
        graphics.drawString(font, GuideCatalog.label("book.drain"), left + 125, legend - 1, TEXT, false);
    }

    private static void drawBlockCell(GuiGraphics graphics, int x, int y, int size, int color) {
        graphics.fill(x, y, x + size - 1, y + size - 1, color);
    }

    private List<FormattedCharSequence> heading(Component text) {
        return font.split(text.copy().withStyle(net.minecraft.ChatFormatting.BOLD), PAGE_WIDTH);
    }

    private static int headingBottom(List<FormattedCharSequence> heading) {
        return TITLE_Y + Math.min(3, heading.size()) * TITLE_ROW + 5;
    }

    private int drawHeading(GuiGraphics graphics, PrintedPage printed, int left) {
        int y = TITLE_Y;
        var heading = printed.heading();
        for (var line : heading.subList(0, Math.min(3, heading.size()))) {
            graphics.drawString(font, line, left, y, TEXT, false);
            y += TITLE_ROW;
        }
        if (heading.size() > 3) links.add(new Hit(left, y - TITLE_ROW, PAGE_WIDTH, printed.title(), null));
        return y + 5;
    }

    private void drawProcessCard(GuiGraphics graphics, ResourceLocation topic, int left, int top) {
        var card = GuideClient.processCard(topic);
        if (card == null) {
            var status = GuideCatalog.label(GuideClient.hasIndex() ? "book.no_recipe_card" : "book.loading_recipe");
            graphics.drawString(font, font.plainSubstrByWidth(status.getString(), PAGE_WIDTH), left, top, TEXT, false);
            return;
        }
        var recipe = card.diagram();
        var station = recipe.station().stack().getHoverName();
        graphics.drawString(font, font.plainSubstrByWidth(station.getString(), PAGE_WIDTH), left, top, TEXT, false);
        int linkOffset = 55;
        boolean modifier = BrowserLayout.modifierGrid(recipe);
        int phase = minecraft.level == null ? 0 : (int) (minecraft.level.getGameTime() / 24);
        if (recipe.assemblyKind() != null || modifier) {
            GuideRecipeDiagram.draw(graphics, font, recipe, left, top + 11, TEXT, phase,
                    slot -> items.add(new IconHit(slot.x(), slot.y(), slot.stack(),
                            slot.stack().isEmpty() ? recipe.modifierEquipmentHint() : null)));
            linkOffset = (modifier ? MODIFIER_PREVIEW : ASSEMBLY_PREVIEW) - 13;
        } else if (recipe.inputs().size() <= 3 && recipe.outputs().size() <= 2) {
            for (int i = 0; i < recipe.inputs().size(); i++) {
                drawProcessCell(graphics, recipe.inputs().get(i), phase, recipe, left + 3 + i * 32, top + 13);
            }
            if (!recipe.outputs().isEmpty()) {
                graphics.drawString(font, "→", left + 104, top + 17, TEXT, false);
                int outputX = left + (recipe.outputs().size() == 1 ? 128 : 126);
                for (var output : recipe.outputs()) {
                    drawProcessCell(graphics, output, phase, null, outputX, top + 13);
                    outputX += 20;
                }
            }
        }
        Component condition = recipe.temperature() > 0 ? Component.translatable("recipe.forgebound.temperature", recipe.temperature())
                : recipe.coolingTicks() > 0 ? Component.translatable("recipe.forgebound.cooling", recipe.coolingTicks())
                : switch (recipe.station()) {
                    case REPAIR, REPLACE, FORGE_REPLACE -> recipe.details().isEmpty() ? null : recipe.details().getFirst();
                    default -> null;
                };
        if (condition != null) graphics.drawString(font, font.plainSubstrByWidth(condition.getString(), PAGE_WIDTH), left, top + 43, TEXT, false);
        if (recipe.modifierPayment().isPresent() && recipe.details().size() >= 3) {
            var slots = recipe.details().get(1);
            int position = top + 12 + GuideRecipeDiagram.height(recipe);
            graphics.drawString(font, font.plainSubstrByWidth(slots.getString(), PAGE_WIDTH), left, position, TEXT, false);
            if (recipe.details().size() > 3) {
                graphics.drawString(font, font.plainSubstrByWidth(recipe.details().get(2).getString(), PAGE_WIDTH), left, position + 10, TEXT, false);
            }
        }
        var title = GuideClient.entryTitle(card.key());
        if (title != null) link(graphics, left, top + linkOffset, PAGE_WIDTH, Component.literal("› ").append(title),
                () -> GuideClient.openEntry(card.key(), this));
    }

    private void drawProcessCell(GuiGraphics graphics, BrowserRecipe.Ingredient cell, int phase, BrowserRecipe inputRecipe, int x, int y) {
        graphics.fill(x - 1, y - 1, x + 17, y + 17, 0x4379624b);
        var liquid = cell.fluid();
        if (!liquid.isEmpty()) {
            GuideRecipeDiagram.drawFluid(graphics, liquid, x, y);
            String amount = liquid.getAmount() + " mB";
            float amountScale = Math.min(1F, 31F / font.width(amount));
            var pose = graphics.pose();
            pose.pushPose();
            pose.translate(x, y + 19, 0);
            pose.scale(amountScale, amountScale, 1F);
            graphics.drawString(font, amount, 0, 0, TEXT, false);
            pose.popPose();
            links.add(new Hit(x, y, 16, 16, GuideRecipeDiagram.fluidLabel(liquid), null));
        } else if (!cell.items().isEmpty()) {
            var stack = cell.items().get(Math.floorMod(phase, cell.items().size()));
            Component note = null;
            if (inputRecipe != null) {
                note = switch (inputRecipe.station()) {
                    case CASTING_TABLE, CASTING_BASIN -> cell.catalyst() ? GuideCatalog.label("book.reusable_mold")
                            : GuideCatalog.label("mold_consumed", stack.getHoverName());
                    default -> cell.catalyst() ? inputRecipe.catalystTooltip() : null;
                };
            }
            drawIcon(graphics, stack, x, y, note);
        }
    }

    private void drawIcon(GuiGraphics graphics, ResourceLocation id, int count, int x, int y) {
        BuiltInRegistries.ITEM.getOptional(id).ifPresent(item -> drawIcon(graphics, new ItemStack(item, count), x, y, null));
    }

    private void drawIcon(GuiGraphics graphics, ItemStack stack, int x, int y, Component note) {
        graphics.renderItem(stack, x, y);
        graphics.renderItemDecorations(font, stack, x, y);
        items.add(new IconHit(x, y, stack, note));
    }

    private void link(GuiGraphics graphics, int left, int y, int maxWidth, Component title, Runnable select) {
        var display = font.plainSubstrByWidth(title.getString(), maxWidth);
        graphics.drawString(font, display, left, y, LINK, false);
        links.add(new Hit(left, y, font.width(display), title, select));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        super.render(graphics, mouseX, mouseY, partialTick);
        double dx = (mouseX - bookX) / scale;
        double dy = (mouseY - bookY) / scale;
        for (var item : items) if (item.contains(dx, dy)) {
            if (item.note() == null) graphics.renderTooltip(font, item.stack(), mouseX, mouseY);
            else if (item.stack().isEmpty()) graphics.renderTooltip(font, item.note(), mouseX, mouseY);
            else {
                var tooltip = new ArrayList<>(getTooltipFromItem(minecraft, item.stack()));
                tooltip.add(item.note());
                graphics.renderTooltip(font, tooltip, Optional.empty(), mouseX, mouseY);
            }
            return;
        }
        for (var link : links) if (link.contains(dx, dy)) {
            graphics.renderTooltip(font, link.text(), mouseX, mouseY);
            return;
        }
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (super.mouseClicked(mouseX, mouseY, button)) return true;
        if (button != 0) return false;
        double dx = (mouseX - bookX) / scale;
        double dy = (mouseY - bookY) / scale;
        for (var link : links) if (link.contains(dx, dy) && link.select() != null) {
            link.select().run();
            return true;
        }
        return false;
    }
}
