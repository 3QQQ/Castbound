package dev.forgebound.guide;

import dev.forgebound.equipment.MaintenanceCatalog;
import dev.forgebound.material.MaterialSync;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.Connection;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.FormattedCharSequence;
import net.neoforged.neoforge.network.PacketDistributor;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

final class GuideClient {
    private static GuideData.IndexAssembly assembling = new GuideData.IndexAssembly();
    private static Connection connection;
    private static UUID expectedRevision;
    private static GuideData.Index cached;
    private static final Map<GuideData.Key, Component> entryTitles = new HashMap<>();
    private static final Map<ResourceLocation, GuideData.ManualCard> manualCards = new HashMap<>();
    private static boolean liveModifierLinks;

    private GuideClient() {}

    static void revisionChanged(Connection sender, UUID revision) {
        switchConnection(sender);
        if (!revision.equals(expectedRevision)) {
            expectedRevision = revision;
            assembling = new GuideData.IndexAssembly();
            clearIndex();
        }
    }

    private static boolean active(Connection sender, UUID revision) {
        return MaterialSync.clientRevision(sender).filter(revision::equals).isPresent();
    }

    static void read(GuideData.OpenManual manual, Connection sender) {
        if (!active(sender, manual.revision())) return;
        switchConnection(sender);
        if (cached != null && !cached.revision().equals(manual.revision())) clearIndex();
        Minecraft.getInstance().setScreen(new WorkshopManualScreen(manual.volume()));
    }

    static void open(GuideData.IndexChunk chunk, Connection sender) {
        if (!active(sender, chunk.revision())) return;
        switchConnection(sender);
        var index = assembling.accept(chunk);
        if (index == null) return;
        cached = index;
        entryTitles.clear();
        manualCards.clear();
        liveModifierLinks = false;
        index.entries().forEach(entry -> entryTitles.put(entry.key(), entry.title()));
        PacketDistributor.sendToServer(new GuideData.IndexReady(index.revision()));
        if (Minecraft.getInstance().screen instanceof EncyclopediaScreen screen && screen.index != index) {
            Minecraft.getInstance().setScreen(screen.refresh(index));
        }
    }

    static void reopen(GuideData.Reopen request, Connection sender) {
        if (!active(sender, request.revision())) return;
        switchConnection(sender);
        if (cached != null && !cached.revision().equals(request.revision())) clearIndex();
    }

    static boolean hasIndex() {
        return cached != null;
    }

    static void openIndex(GuideData.Section section, Screen manual) {
        if (cached != null) Minecraft.getInstance().setScreen(new EncyclopediaScreen(cached, section, manual));
    }

    static void openEntry(GuideData.Key key, Screen manual) {
        if (cached != null && entryTitles.containsKey(key)) {
            Minecraft.getInstance().setScreen(new EncyclopediaScreen(cached, key.section(), manual, key));
        }
    }

    static Component entryTitle(GuideData.Key key) { return entryTitles.get(key); }

    static GuideData.ManualCard processCard(ResourceLocation topic) { return manualCards.get(topic); }

    static GuideData.Key manualLink(GuideData.Key key) {
        var id = key.id();
        String prefix = "classic_modifiers/";
        if (!liveModifierLinks || key.section() != GuideData.Section.RECIPES || !id.getNamespace().equals("forgebound")
                || !id.getPath().startsWith(prefix)) return key;
        var modifier = id.getPath().substring(prefix.length());
        if (!ManualContents.classicModifierListed(modifier)) return key;
        var card = manualCards.get(GuideData.modifierCard(modifier));
        return card == null ? null : card.key();
    }

    static void showFoundry(GuideData.FoundryCards cards, Connection sender) {
        showManualCards(cards.revision(), cards.cards().stream().map(GuideData.ManualCard::fromProcess).toList(), false, sender);
    }

    static void showProcessCards(GuideData.ProcessCards cards, Connection sender) {
        showManualCards(cards.revision(), cards.cards().stream().map(GuideData.ManualCard::fromProcess).toList(), false, sender);
    }

    static void showManualCards(GuideData.ManualCards cards, Connection sender) {
        showManualCards(cards.revision(), cards.cards(), true, sender);
    }

    private static void showManualCards(UUID revision, List<GuideData.ManualCard> cards, boolean includeModifiers, Connection sender) {
        if (!active(sender, revision)) return;
        switchConnection(sender);
        manualCards.clear();
        for (var card : cards) manualCards.put(card.topic(), card);
        liveModifierLinks = includeModifiers;
    }

    static GuideData.Index currentIndex() { return cached; }

    static void requestEntry(GuideData.Key key) {
        if (cached != null && entryTitles.containsKey(key)) {
            PacketDistributor.sendToServer(new GuideData.Request(cached.revision(), key, 0));
        }
    }

    private static void clearIndex() {
        cached = null;
        entryTitles.clear();
        manualCards.clear();
        liveModifierLinks = false;
    }

    private static void switchConnection(Connection sender) {
        if (connection != sender) {
            connection = sender;
            expectedRevision = null;
            assembling = new GuideData.IndexAssembly();
            clearIndex();
        }
    }

    static void show(GuideData.Page page, Connection sender) {
        if (!active(sender, page.revision())) return;
        if (Minecraft.getInstance().screen instanceof EncyclopediaScreen book) {
            book.receive(page);
            if (book.manual instanceof WorkshopManualScreen manual) manual.receive(page);
        } else if (Minecraft.getInstance().screen instanceof WorkshopManualScreen manual) manual.receive(page);
    }

    static void showAssemblyDiagram(GuideData.AssemblyDiagram diagram, Connection sender) {
        showRecipeDiagram(new GuideData.RecipeDiagram(diagram.revision(), diagram.key(), diagram.recipe()), sender);
    }

    static void showRecipeDiagram(GuideData.RecipeDiagram diagram, Connection sender) {
        if (active(sender, diagram.revision()) && Minecraft.getInstance().screen instanceof EncyclopediaScreen book) book.receiveDiagram(diagram);
    }

    static void showCraftingDiagram(GuideData.CraftingDiagram diagram, Connection sender) {
        if (!active(sender, diagram.revision())) return;
        if (Minecraft.getInstance().screen instanceof EncyclopediaScreen book) {
            book.receiveCrafting(diagram);
            if (book.manual instanceof WorkshopManualScreen manual) manual.receive(diagram);
        } else if (Minecraft.getInstance().screen instanceof WorkshopManualScreen manual) manual.receive(diagram);
    }

    static final class EncyclopediaScreen extends Screen {
        private static final int MARGIN = 12;
        private static final int TOP = 78;
        private static final int ROW = 17;
        private static final int TEXT_LINE = 11;
        private static final int PAGER_HEIGHT = 24;
        private static final int DIAGRAM_LABEL = 13;
        private final GuideData.Index index;
        private final Screen manual;
        private GuideNavigation.Location initialLocation;
        private GuideData.Key initialAnchor;
        private final Map<GuideData.Section, List<GuideData.Entry>> sections = new EnumMap<>(GuideData.Section.class);
        private final Map<GuideData.Key, Component> titles = new HashMap<>();
        private final Map<GuideData.Key, String> searchTitles = new HashMap<>();
        private final Deque<GuideNavigation.Location> history = new ArrayDeque<>();
        private final List<DrawLine> detail = new ArrayList<>();
        private final List<GuideRecipeDiagram.Slot> diagramSlots = new ArrayList<>();
        private GuideData.Section section;
        private GuideData.Key selected;
        private GuideData.Page page;
        private GuideData.RecipeDiagram diagram;
        private GuideData.RecipeGrid crafting;
        private List<GuideData.Entry> matching = List.of();
        private EditBox search;
        private Button back;
        private Button previousPage;
        private Button nextPage;
        private int sidebar;
        private int indexScroll;
        private int pageScroll;
        private int requestedPage;
        private int pageCount = 1;
        private String query = "";

        private record DrawLine(FormattedCharSequence text, GuideData.Key link) {}

        EncyclopediaScreen(GuideData.Index index, GuideData.Section section, Screen manual) {
            this(index, section, manual, null);
        }

        EncyclopediaScreen(GuideData.Index index, GuideData.Section section, Screen manual, GuideData.Key initialEntry) {
            super(GuideCatalog.label("catalog"));
            this.index = index;
            this.section = section;
            this.manual = manual;
            initialLocation = initialEntry == null ? null : new GuideNavigation.Location(initialEntry, 0, 0);
            for (var entry : index.entries()) {
                sections.computeIfAbsent(entry.key().section(), ignored -> new ArrayList<>()).add(entry);
                titles.put(entry.key(), entry.title());
            }
        }

        private EncyclopediaScreen refresh(GuideData.Index updated) {
            var replacement = new EncyclopediaScreen(updated, section, manual);
            var location = selected == null ? null : currentLocation();
            var reading = new GuideNavigation.Reading(location, List.copyOf(history), firstVisible(), indexScroll)
                    .presentIn(replacement.titles.keySet());
            replacement.initialLocation = reading.current();
            replacement.initialAnchor = reading.firstVisible();
            replacement.indexScroll = reading.indexOffset();
            replacement.history.addAll(reading.history());
            replacement.query = query;
            return replacement;
        }

        @Override
        public void onClose() {
            minecraft.setScreen(manual);
        }

        @Override
        protected void init() {
            var anchor = initialAnchor == null ? firstVisible() : initialAnchor;
            int offset = indexScroll;
            initialAnchor = null;
            sidebar = Math.min(255, Math.max(105, width / 3));
            int available = width - 2 * MARGIN;
            int tabs = GuideData.Section.values().length;
            int tabWidth = (available - 3 * (tabs - 1)) / tabs;
            for (var tab : GuideData.Section.values()) {
                int x = MARGIN + tab.ordinal() * (tabWidth + 3);
                addRenderableWidget(Button.builder(Component.translatable(tab.label()), button -> changeSection(tab))
                        .bounds(x, 30, tabWidth, 19).build());
            }
            search = new EditBox(font, MARGIN + 2, 55, sidebar - 4, 17, GuideCatalog.label("search"));
            search.setHint(GuideCatalog.label("search"));
            search.setMaxLength(120);
            search.setValue(query);
            search.setResponder(value -> { query = value; filter(); });
            addRenderableWidget(search);
            back = addRenderableWidget(Button.builder(GuideCatalog.label("back"), button -> goBack())
                    .bounds(width - 56 - MARGIN, 54, 56, 18).build());
            previousPage = addRenderableWidget(Button.builder(Component.literal("‹"), button -> requestPage(requestedPage - 1, 0))
                    .tooltip(Tooltip.create(GuideCatalog.label("previous_page")))
                    .bounds(detailX(), panelBottom() - 21, 20, 18).build());
            nextPage = addRenderableWidget(Button.builder(Component.literal("›"), button -> requestPage(requestedPage + 1, 0))
                    .tooltip(Tooltip.create(GuideCatalog.label("next_page")))
                    .bounds(width - MARGIN - 21, panelBottom() - 21, 20, 18).build());
            updateNavigation();
            filter();
            indexScroll = GuideNavigation.indexOffset(matching, anchor, offset, visibleIndex());
            rebuildLines();
            if (selected == null && initialLocation != null) {
                select(initialLocation, false);
                initialLocation = null;
            } else if (selected == null && !matching.isEmpty()) select(matching.get(indexScroll).key(), false);
        }

        private void changeSection(GuideData.Section next) {
            section = next;
            filter();
            if (!matching.isEmpty()) {
                select(matching.getFirst().key(), true);
            } else if (selected != null) {
                rememberLocation();
                selected = null;
                pageCount = 1;
                clearPage(0, 0);
            }
        }

        private GuideData.Key firstVisible() { return indexScroll < matching.size() ? matching.get(indexScroll).key() : null; }

        private void filter() {
            var text = query.trim().toLowerCase(Locale.ROOT);
            var entries = sections.getOrDefault(section, List.of());
            var indexEntries = entries.stream().filter(entry -> !GuideCatalog.isModifierPaymentPage(entry.key().id()));
            matching = text.isEmpty() ? indexEntries.filter(entry -> !MaintenanceCatalog.isExampleId(entry.key().id())).toList()
                    : indexEntries.filter(entry -> entry.key().id().toString().contains(text)
                    || searchTitles.computeIfAbsent(entry.key(), ignored -> entry.title().getString().toLowerCase(Locale.ROOT))
                            .contains(text)).toList();
            indexScroll = 0;
        }

        private void goBack() {
            if (!history.isEmpty()) select(history.pop(), false);
        }

        private void select(GuideData.Key key, boolean remember) {
            select(new GuideNavigation.Location(key, 0, 0), remember);
        }

        private void select(GuideNavigation.Location location, boolean remember) {
            var key = location.key();
            if (!titles.containsKey(key)) return;
            if (key.equals(selected) && location.page() == requestedPage) {
                if (!remember) {
                    pageScroll = location.scroll();
                    rebuildLines();
                    updateNavigation();
                }
                return;
            }
            if (remember && selected != null) rememberLocation();
            if (section != key.section()) {
                section = key.section();
                search.setValue("");
                filter();
            }
            selected = key;
            pageCount = 1;
            requestPage(location.page(), location.scroll());
        }

        private GuideNavigation.Location currentLocation() { return new GuideNavigation.Location(selected, requestedPage, pageScroll); }

        private void rememberLocation() {
            if (history.size() == 48) history.removeLast();
            history.push(currentLocation());
        }

        private void requestPage(int number, int scroll) {
            clearPage(number, scroll);
            PacketDistributor.sendToServer(new GuideData.Request(index.revision(), selected, number));
        }

        private void clearPage(int number, int scroll) {
            requestedPage = number;
            page = null;
            diagram = null;
            crafting = null;
            detail.clear();
            pageScroll = scroll;
            updateNavigation();
        }

        private void updateNavigation() {
            back.active = !history.isEmpty();
            previousPage.visible = nextPage.visible = pageCount > 1;
            previousPage.active = page != null && requestedPage > 0;
            nextPage.active = page != null && requestedPage + 1 < pageCount;
        }

        void receive(GuideData.Page update) {
            if (!index.revision().equals(update.revision()) || !update.key().equals(selected)
                    || update.number() != GuideNavigation.page(requestedPage, update.total())) return;
            requestedPage = update.number();
            page = update;
            pageCount = update.total();
            rebuildLines();
            updateNavigation();
        }

        void receiveDiagram(GuideData.RecipeDiagram update) {
            if (!index.revision().equals(update.revision()) || !update.key().equals(selected) || requestedPage != 0) return;
            diagram = update;
            rebuildLines();
        }

        void receiveCrafting(GuideData.CraftingDiagram update) {
            if (!index.revision().equals(update.revision()) || !update.key().equals(selected) || requestedPage != 0) return;
            crafting = update.grid();
            rebuildLines();
        }

        private int detailX() { return MARGIN + sidebar + 10; }
        private int panelBottom() { return Math.max(TOP + ROW, height - MARGIN); }
        private int visibleIndex() { return Math.max(1, (panelBottom() - TOP) / ROW); }
        private int detailBottom() { return panelBottom() - (pageCount > 1 ? PAGER_HEIGHT : 0); }
        private int visibleText() { return Math.max(1, (detailBottom() - textTop() - 5) / TEXT_LINE); }

        private float diagramScale() {
            if (page == null || diagram == null && crafting == null) return 0;
            float horizontal = (width - detailX() - MARGIN - 8F) / GuideRecipeDiagram.WIDTH;
            float vertical = (detailBottom() - TOP - 14F - 2 * TEXT_LINE) / diagramHeight();
            float scale = Math.min(1F, Math.min(horizontal, vertical));
            return scale >= 0.5F ? scale : 0;
        }

        private int diagramHeight() {
            return DIAGRAM_LABEL + (crafting == null ? GuideRecipeDiagram.height(diagram.recipe()) : GuideRecipeDiagram.gridHeight(crafting));
        }

        private int textTop() {
            float scale = diagramScale();
            return TOP + 5 + (scale > 0 ? (int) Math.ceil(diagramHeight() * scale) + 4 : 0);
        }

        private void rebuildLines() {
            detail.clear();
            if (page == null) return;
            int available = Math.max(30, width - detailX() - MARGIN - 10);
            for (var line : page.lines()) {
                Component displayed = line.link().isPresent()
                        ? line.text().copy().withStyle(net.minecraft.ChatFormatting.AQUA) : line.text();
                for (var text : font.split(displayed, available)) detail.add(new DrawLine(text, line.link().orElse(null)));
            }
            pageScroll = Math.clamp(pageScroll, 0, Math.max(0, detail.size() - visibleText()));
        }

        @Override
        public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            renderTransparentBackground(graphics);
            graphics.fill(MARGIN, TOP, MARGIN + sidebar, panelBottom(), 0xE01E1D1A);
            graphics.fill(detailX() - 5, TOP, width - MARGIN, panelBottom(), 0xE024221D);
            graphics.drawString(font, title, MARGIN, 12, 0xFFEEEEEE);
            var preset = Component.translatableWithFallback(sectionPrefix("preset_name.") + index.preset().getPath(), index.preset().toString());
            var presetLabel = GuideCatalog.label("preset_active", preset);
            if (font.width(presetLabel) < width / 2) {
                graphics.drawString(font, presetLabel, width - MARGIN - font.width(presetLabel), 12, 0xFFEBCC89);
            }
            var selection = titles.get(selected);
            if (selection != null) graphics.drawString(font, font.plainSubstrByWidth(selection.getString(),
                    Math.max(0, width - detailX() - MARGIN - 58)), detailX(), 59, 0xFFF3D291);
            if (matching.isEmpty()) {
                graphics.drawString(font, GuideCatalog.label("no_results"), MARGIN + 4, TOP + 5, 0xFFBBBBBB);
            }
            for (int row = 0; row < visibleIndex() && indexScroll + row < matching.size(); row++) {
                var entry = matching.get(indexScroll + row);
                int y = TOP + row * ROW;
                if (entry.key().equals(selected)) graphics.fill(MARGIN + 1, y + 1, MARGIN + sidebar - 1, y + ROW, 0xFF574A31);
                graphics.drawString(font, font.plainSubstrByWidth(entry.title().getString(), sidebar - 9), MARGIN + 4, y + 5, 0xFFEDE6D1);
            }
            if (page == null && selected != null) graphics.drawString(font, GuideCatalog.label("loading"), detailX(), TOP + 5, 0xFFAAAAAA);
            drawDiagram(graphics);
            int top = textTop();
            for (int row = 0; row < visibleText() && pageScroll + row < detail.size(); row++) {
                graphics.drawString(font, detail.get(pageScroll + row).text(), detailX(), top + row * TEXT_LINE, 0xFFEDE6D1);
            }
            if (pageCount > 1) {
                var counter = GuideCatalog.label("page_count", requestedPage + 1, pageCount);
                graphics.drawCenteredString(font, counter, (detailX() + width - MARGIN) / 2, panelBottom() - 16, 0xFFEBCC89);
            }
        }

        private void drawDiagram(GuiGraphics graphics) {
            diagramSlots.clear();
            float scale = diagramScale();
            if (scale == 0) return;
            var pose = graphics.pose();
            pose.pushPose();
            pose.translate(detailX(), TOP + 5, 0);
            pose.scale(scale, scale, 1F);
            var station = crafting == null ? diagram.recipe().station().stack().getHoverName() : GuideCatalog.label("station.crafting");
            graphics.drawString(font, font.plainSubstrByWidth(station.getString(), GuideRecipeDiagram.WIDTH), 0, 0, 0xFFF3D291, false);
            int phase = minecraft.level == null ? 0 : (int) (minecraft.level.getGameTime() / 24);
            if (crafting == null) {
                GuideRecipeDiagram.draw(graphics, font, diagram.recipe(), 0, DIAGRAM_LABEL, 0xFFEDE6D1, phase, diagramSlots::add);
            } else {
                GuideRecipeDiagram.drawGrid(graphics, font, crafting, 0, DIAGRAM_LABEL, 0xFFEDE6D1, phase, diagramSlots::add);
            }
            pose.popPose();
        }

        @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            super.render(graphics, mouseX, mouseY, partialTick);
            float scale = diagramScale();
            if (scale == 0) return;
            float x = (mouseX - detailX()) / scale;
            float y = (mouseY - TOP - 5) / scale;
            for (var slot : diagramSlots) {
                if (x >= slot.x() && x < slot.x() + 16 && y >= slot.y() && y < slot.y() + 16) {
                    if (!slot.fluid().isEmpty()) graphics.renderTooltip(font, GuideRecipeDiagram.fluidLabel(slot.fluid()), mouseX, mouseY);
                    else if (slot.stack().isEmpty() && diagram != null) {
                        graphics.renderTooltip(font, diagram.recipe().modifierEquipmentHint(), mouseX, mouseY);
                    } else if (slot.retained() && diagram != null) {
                        var text = new ArrayList<>(getTooltipFromItem(minecraft, slot.stack()));
                        text.add(diagram.recipe().catalystTooltip());
                        graphics.renderTooltip(font, text, java.util.Optional.empty(), mouseX, mouseY);
                    } else graphics.renderTooltip(font, slot.stack(), mouseX, mouseY);
                    break;
                }
            }
        }

        private static String sectionPrefix(String key) { return "guide.forgebound." + key; }

        @Override
        public boolean mouseClicked(double x, double y, int button) {
            if (button == 0 && y >= TOP && y < panelBottom()) {
                if (x >= MARGIN && x < MARGIN + sidebar) {
                    int row = (int) (y - TOP) / ROW;
                    if (row < visibleIndex() && indexScroll + row < matching.size()) {
                        select(matching.get(indexScroll + row).key(), true);
                        return true;
                    }
                } else if (x >= detailX() && x < width - MARGIN && y >= textTop() && y < detailBottom()) {
                    int row = (int) (y - textTop()) / TEXT_LINE;
                    if (row < visibleText() && pageScroll + row < detail.size()) {
                        var line = detail.get(pageScroll + row);
                        int offset = (int) x - detailX();
                        if (offset <= font.width(line.text())) {
                            if (line.link() != null) { select(line.link(), true); return true; }
                            var style = font.getSplitter().componentStyleAtWidth(line.text(), offset);
                            if (style != null && handleComponentClicked(style)) return true;
                        }
                    }
                }
            }
            return super.mouseClicked(x, y, button);
        }

        @Override
        public boolean mouseScrolled(double x, double y, double horizontal, double vertical) {
            if (y < TOP || y >= panelBottom() || vertical == 0) return super.mouseScrolled(x, y, horizontal, vertical);
            int step = vertical > 0 ? -3 : 3;
            if (x < MARGIN + sidebar) indexScroll = Math.clamp(indexScroll + step, 0, Math.max(0, matching.size() - visibleIndex()));
            else if (y < detailBottom()) pageScroll = Math.clamp(pageScroll + step, 0, Math.max(0, detail.size() - visibleText()));
            else return super.mouseScrolled(x, y, horizontal, vertical);
            return true;
        }

        @Override public boolean isPauseScreen() { return false; }
    }
}
