package dev.forgebound.equipment;

import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.MaterialCatalog;
import dev.forgebound.material.MaterialTraits;
import dev.forgebound.metallurgy.MetallurgyContent;
import net.minecraft.ChatFormatting;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.Connection;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.WeakHashMap;

/** Reads the live server catalog for both workshop panels and item tooltips. */
public final class WorkshopInspection {
    private static final int MAX_LINES = 192;
    private static final int MAX_REPAIR_ITEMS = 4096;
    private static final long INTERVAL = 100_000_000L;
    private static final WeakHashMap<Connection, Long> LAST_REQUEST = new WeakHashMap<>();
    private static final WeakHashMap<Connection, Result> LAST_RESPONSE = new WeakHashMap<>();
    private static final StreamCodec<RegistryFriendlyByteBuf,List<Component>> LINES =
            ComponentSerialization.STREAM_CODEC.apply(ByteBufCodecs.list(MAX_LINES));

    private WorkshopInspection() {}

    enum View { STANDARD, FITTED, REPAIR, MELTING, MAINTENANCE, ASSEMBLY }

    private static final StreamCodec<io.netty.buffer.ByteBuf,View> VIEW = ByteBufCodecs.idMapper(
            index->View.values()[index],View::ordinal);

    record Request(UUID revision, int serial, ItemStack stack, View view) implements CustomPacketPayload {
        private static final Type<Request> TYPE = new Type<>(EquipmentContent.id("workshop_inspection"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, Request::revision, ByteBufCodecs.VAR_INT, Request::serial,
                ItemStack.OPTIONAL_STREAM_CODEC, Request::stack, VIEW, Request::view, Request::new);
        @Override public Type<Request> type() { return TYPE; }
    }

    record FittedPart(Component heading,List<Component> stats,List<Component> traits) {
        static final StreamCodec<RegistryFriendlyByteBuf,FittedPart> CODEC = StreamCodec.composite(
                ComponentSerialization.STREAM_CODEC,FittedPart::heading,LINES,FittedPart::stats,LINES,FittedPart::traits,FittedPart::new);

        FittedPart {
            stats = stats.stream().limit(MAX_LINES).toList();
            traits = traits.stream().limit(MAX_LINES).toList();
        }
    }

    record RecipeCheck(ResourceLocation recipe, ItemStack sample, WorkshopOperation.Status status) {
        static final StreamCodec<RegistryFriendlyByteBuf, RecipeCheck> CODEC = StreamCodec.composite(
                ResourceLocation.STREAM_CODEC, RecipeCheck::recipe, ItemStack.STREAM_CODEC, RecipeCheck::sample,
                ByteBufCodecs.idMapper(
                        WorkshopOperation.Status::byId, WorkshopOperation.Status::ordinal), RecipeCheck::status, RecipeCheck::new);
    }

    record Card(List<Component> facts,List<Component> names,List<Component> effects,List<FittedPart> fittedParts,
                List<ResourceLocation> repairItems,List<RecipeCheck> recipeChecks) {
        static final Card EMPTY = new Card(List.of(),List.of(),List.of());
        static final StreamCodec<RegistryFriendlyByteBuf,Card> CODEC = StreamCodec.composite(
                LINES, Card::facts, LINES, Card::names, LINES, Card::effects,
                FittedPart.CODEC.apply(ByteBufCodecs.list(5)), Card::fittedParts,
                ResourceLocation.STREAM_CODEC.apply(ByteBufCodecs.list(MAX_REPAIR_ITEMS)), Card::repairItems,
                RecipeCheck.CODEC.apply(ByteBufCodecs.list(MAX_REPAIR_ITEMS)), Card::recipeChecks, Card::new);

        Card(List<Component> facts,List<Component> names,List<Component> effects) { this(facts,names,effects,List.of()); }
        Card(List<Component> facts,List<Component> names,List<Component> effects,List<FittedPart> fittedParts) {
            this(facts,names,effects,fittedParts,List.of());
        }

        Card(List<Component> facts,List<Component> names,List<Component> effects,List<FittedPart> fittedParts,List<ResourceLocation> repairItems) {
            this(facts,names,effects,fittedParts,repairItems,List.of());
        }

        Card {
            facts = facts.stream().limit(MAX_LINES).toList();
            names = names.stream().limit(MAX_LINES).toList();
            effects = effects.stream().limit(MAX_LINES).toList();
            fittedParts = List.copyOf(fittedParts);
            repairItems = repairItems.stream().limit(MAX_REPAIR_ITEMS).toList();
            recipeChecks = recipeChecks.stream().limit(MAX_REPAIR_ITEMS).toList();
        }

        List<Component> rows(boolean expanded) {
            var result = new ArrayList<>(facts);
            result.addAll(expanded ? effects : names);
            return result;
        }
    }

    record Result(UUID revision, int serial, Card card) implements CustomPacketPayload {
        private static final Type<Result> TYPE = new Type<>(EquipmentContent.id("workshop_inspection_result"));
        private static final StreamCodec<RegistryFriendlyByteBuf, Result> CODEC = StreamCodec.composite(
                UUIDUtil.STREAM_CODEC, Result::revision, ByteBufCodecs.VAR_INT, Result::serial,
                Card.CODEC, Result::card, Result::new);
        @Override public Type<Result> type() { return TYPE; }
    }

    public static void register(PayloadRegistrar registrar) {
        registrar.playToServer(Request.TYPE, Request.CODEC, WorkshopInspection::handle)
                .playToClient(Result.TYPE, Result.CODEC, (result, context) -> LAST_RESPONSE.put(context.connection(), result));
    }

    static Result take(Connection connection) { return LAST_RESPONSE.remove(connection); }

    private static void handle(Request request, IPayloadContext context) {
        if (!(context.player() instanceof ServerPlayer player)) return;
        var resources = player.server.getResourceManager();
        if (!MaterialReload.revision(resources).equals(request.revision())) return;
        long now = System.nanoTime();
        Long before = LAST_REQUEST.get(context.connection());
        if (before != null && now - before < INTERVAL) return;
        LAST_REQUEST.put(context.connection(), now);
        var content = switch (request.view()) {
            case STANDARD -> card(player,request.stack());
            case FITTED -> fitted(player,request.stack());
            case REPAIR -> repair(player,request.stack());
            case MELTING -> melting(player,request.stack());
            case MAINTENANCE -> maintenance(player,request.stack());
            case ASSEMBLY -> assembly(player,request.stack());
        };
        context.reply(new Result(request.revision(), request.serial(), content));
    }

    static Card maintenance(ServerPlayer player, ItemStack requested) {
        if (!(player.containerMenu instanceof AssemblyMenu menu) || !menu.stillValid(player)) return Card.EMPTY;
        var equipped = menu.getSlot(AssemblyMenu.BASE_SLOT).getItem();
        if (equipped.isEmpty() || !ItemStack.matches(equipped, requested)) return Card.EMPTY;
        return new Card(List.of(), List.of(), List.of(), List.of(), List.of(), MaintenanceCatalog.inspection(player, equipped));
    }

    static Card assembly(ServerPlayer player, ItemStack requested) {
        if (!(player.containerMenu instanceof AssemblyMenu menu) || !menu.stillValid(player)) return Card.EMPTY;
        return EffectiveAssemblyCatalog.publishedSample(player.serverLevel(), requested).map(recipe -> new Card(
                List.of(), List.of(), List.of(), List.of(), List.of(),
                List.of(new RecipeCheck(recipe.viewerId(), recipe.output(), menu.assemblyStatus(recipe))))).orElse(Card.EMPTY);
    }

    static List<Component> describe(ServerPlayer player, ItemStack stack) {
        return card(player,stack).rows(true);
    }

    static Card repair(ServerPlayer player,ItemStack stack) {
        var choices = MaintenanceCatalog.repairStock(player.serverLevel(),stack);
        if (choices.isEmpty()) return Card.EMPTY;
        var lines = new ArrayList<Component>();
        lines.add(Component.translatable("container.forgebound.available_repair_materials"));
        for (var choice : choices.stream().limit(MAX_LINES-1).toList()) lines.add(choice.item().getHoverName());
        return new Card(lines,List.of(),List.of(),List.of(),choices.stream()
                .map(choice -> BuiltInRegistries.ITEM.getKey(choice.item().getItem())).toList());
    }

    static Card melting(ServerPlayer player,ItemStack stack) {
        var active = MetallurgyContent.activeMelting(player.serverLevel(),stack);
        if (active.isEmpty()) return new Card(List.of(Component.translatable("tooltip.forgebound.melting_unavailable")
                .withStyle(ChatFormatting.RED)),List.of(),List.of());
        var recipe = active.orElseThrow().value();
        var liquid = recipe.fluid();
        var lines = new ArrayList<Component>();
        lines.add(Component.translatable("tooltip.forgebound.melting_result",liquid.getHoverName(),liquid.getAmount()));
        lines.add(Component.translatable("recipe.forgebound.temperature",recipe.temperature()));
        if (!MetallurgyContent.canHeatInFoundry(recipe.temperature())) {
            lines.add(Component.translatable("recipe.forgebound.foundry_heat_limit",MetallurgyContent.foundryHeatLimit()).withStyle(ChatFormatting.RED));
        }
        return new Card(lines,List.of(),List.of());
    }

    /** Live wear, energy and projectile state are rendered locally and cannot change inspection identity. */
    static ItemStack input(ItemStack stack) {
        var request = stack.copyWithCount(1);
        if (!(stack.getItem() instanceof ModularEquipment)) return request;
        request.remove(DataComponents.DAMAGE);
        request.remove(DataComponents.CHARGED_PROJECTILES);
        request.remove(EquipmentContent.PICKAXE_CONDITION.get());
        request.remove(EquipmentContent.FLUX_UPGRADE.get());
        request.remove(EquipmentContent.STOCK_CHARGE.get());
        request.remove(EquipmentContent.MATERIAL_SOULS.get());
        request.remove(EquipmentContent.COATING_POINTS.get());
        request.remove(EquipmentContent.MINING_STREAK.get());
        request.remove(EquipmentContent.MOSS_XP.get());
        request.remove(EquipmentContent.MATERIAL_COOLING.get());
        request.remove(EquipmentContent.MATERIAL_STRIKES.get());
        request.remove(EquipmentContent.LOW_WEAR_TRAITS.get());
        return request;
    }

    static Card card(ServerPlayer player, ItemStack stack) {
        if (stack.isEmpty()) return Card.EMPTY;
        var resources = player.server.getResourceManager();
        var catalog = MaterialReload.get(resources);
        var traits = MaterialReload.traitRules(resources);
        var lines = new ArrayList<Component>();
        var names = new ArrayList<Component>();
        var effects = new ArrayList<Component>();
        try {
            var part = ToolPart.fromInput(resources, stack);
            if (part != null) {
                if (part.dataDefined()) lines.add(Component.translatable("tooltip.forgebound.material", ToolPart.materialName(part.material())));
                var description = PartInformation.describe(player, part.id(), part.definition());
                description.blocker().ifPresent(reason -> lines.add(Component.translatable("guide.forgebound.locked", reason.detail())));
                evaluated(lines, description.evaluation());
                description.core().ifPresent(core -> {
                    lines.add(Component.translatable("guide.forgebound.bolt_insert", ToolPart.materialName(core.material())));
                    evaluated(lines, core.evaluation());
                });
                collect(traits,description.traits(),null,id->PartInformation.looseColor(traits,part.id(),part.definition(),id),names,effects,null,List.of());
            } else if (EquipmentContent.gearKind(stack) != null) {
                if (!EquipmentContent.hasEquipmentBody(stack)) return Card.EMPTY;
                int slots = EquipmentStats.availableSlots(player.serverLevel(), stack);
                if (slots >= 0 && !EquipmentStats.hasSavedSlots(stack)) {
                    lines.add(Component.translatable("tooltip.forgebound.modifier_slots", slots));
                }
                if (EquipmentContent.gearKind(stack) == ToolKind.MATTOCK) {
                    var tiers = EquipmentContent.assemblyValues(stack, catalog);
                    if (tiers.containsKey("harvest_level") && tiers.containsKey("secondary_harvest_level")) {
                        lines.add(Component.translatable("container.forgebound.preview.dual_base_harvest",
                                PartInformation.harvestTier(tiers.get("harvest_level").intValue()),
                                PartInformation.harvestTier(tiers.get("secondary_harvest_level").intValue())));
                    }
                }
                var active = ForgeboundApi.traitLevels(player.serverLevel(),stack);
                var parts = EquipmentContent.traitParts(stack);
                var colors = TraitColors.contributors(traits,parts,active.keySet());
                collect(traits,active,EquipmentContent.gearKind(stack),colors::get,names,effects,stack,parts);
            } else {
                var ids = ForgeboundApi.identify(player.serverLevel(), stack);
                if (ids.size() != 1) return Card.EMPTY;
                var material = ids.getFirst();
                lines.add(Component.translatable("tooltip.forgebound.material", ToolPart.materialName(material)));
                var model = MaterialReload.inputModel(resources, stack, material);
                if (model.isPresent()) lines.addAll(PartInformation.lines(catalog.calculate(material, model.orElseThrow())));
                var rod = MaterialReload.workshop(resources).get(WorkshopDefaults.partId("rod", material));
                if (rod != null && model.filter(rod.definition().model()::equals).isEmpty()) {
                    var stats = catalog.calculate(material, rod.definition().model());
                    var multiplier = stats.get("handle_multiplier");
                    if (multiplier != null) lines.add(PartInformation.stat("handle_multiplier", multiplier.result()));
                }
                var potential = traits.materialPreview(material, model.orElse(null));
                if (!potential.isEmpty()) {
                    effects.add(Component.translatable("guide.forgebound.material_trait_roles"));
                    collect(traits,potential,null,id->TraitColors.material(material),names,effects,null,List.of());
                }
            }
        } catch (IllegalArgumentException | ArithmeticException exception) {
            lines.add(Component.translatable("tooltip.forgebound.inspection_unavailable"));
        }
        return new Card(lines,names,effects);
    }

    static Card fitted(ServerPlayer player, ItemStack stack) {
        var installed = InstalledParts.read(stack);
        if (installed == null) return Card.EMPTY;
        var resources = player.server.getResourceManager();
        var rules = MaterialReload.traitRules(resources);
        var catalog = MaterialReload.get(resources);
        var active = ForgeboundApi.traitLevels(player.serverLevel(),stack);
        var parts = new ArrayList<FittedPart>();
        for (var slot : installed.slots()) {
            var heading = ToolPart.name(stack,slot.id()).copy().withStyle(ChatFormatting.UNDERLINE);
            var part = slot.part();
            if (part == null) {
                parts.add(new FittedPart(heading,List.of(),List.of()));
                continue;
            }
            var contribution = new ForgeboundApi.Part(part.id(),part.role().getSerializedName(),part.material(),part.model());
            parts.add(fittedPart(heading,catalog,rules,installed.kind(),part.role(),contribution,slot.index(),active));
            if (installed.kind() == ToolKind.BOLT && slot.index() == 0 && part.definition().core().isPresent()) {
                var core = part.definition().core().orElseThrow();
                var insert = new ForgeboundApi.Part(part.id(),"bolt_core",core.material(),core.model());
                var name = Component.translatable("guide.forgebound.bolt_insert",ToolPart.materialName(core.material()));
                parts.add(fittedPart(name,catalog,rules,installed.kind(),ToolPartDefinition.Role.HANDLE,insert,2,active));
            }
        }
        return new Card(List.of(),List.of(),List.of(),parts);
    }

    private static FittedPart fittedPart(Component heading,MaterialCatalog catalog,MaterialTraits rules,ToolKind kind,
                                        ToolPartDefinition.Role role,ForgeboundApi.Part source,int slot,Map<ResourceLocation,Integer> active) {
        var color = TraitColors.material(source.material());
        var name = heading.copy().withStyle(ChatFormatting.UNDERLINE);
        if (color != null) name.withColor(color);
        var stats = PartInformation.fittedLines(PartInformation.evaluate(catalog,source.material(),source.model()),kind,role);
        var traits = new ArrayList<Component>();
        rules.partTraits(source,slot).entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(entry->{
            var rank = active.get(entry.getKey());
            if (rank != null) traits.add(PartInformation.traitName(entry.getKey(),Math.min(rank,entry.getValue()),color));
        });
        return new FittedPart(name,stats,traits);
    }

    private static void collect(dev.forgebound.material.MaterialTraits rules,java.util.Map<net.minecraft.resources.ResourceLocation,Integer> levels,
            @org.jetbrains.annotations.Nullable ToolKind kind,java.util.function.Function<net.minecraft.resources.ResourceLocation,Integer> colors,
            List<Component> names,List<Component> effects,@org.jetbrains.annotations.Nullable ItemStack gear,List<ForgeboundApi.Part> parts) {
        var meals = kind == null ? EdibleEquipment.MealBonuses.NONE : EdibleEquipment.bonuses(rules,levels);
        new TreeMap<>(levels).forEach((id,rank)->{
            var color = colors.apply(id);
            names.add(PartInformation.traitName(id,rank,color));
            effects.add(gear == null ? PartInformation.trait(rules,id,rank,kind,color,meals)
                    : PartInformation.equippedTrait(rules,id,rank,kind,color,meals,gear,parts));
        });
    }

    private static void evaluated(List<Component> lines, PartInformation.Evaluation evaluation) {
        lines.addAll(PartInformation.lines(evaluation.stats()));
        evaluation.unavailable().ifPresent(error -> lines.add(Component.translatable("guide.forgebound.unavailable", error)));
    }
}
