package dev.forgebound.metallurgy;

import dev.forgebound.Forgebound;
import dev.forgebound.equipment.EffectiveRecipeCatalog;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.PartCastingDefaults;
import dev.forgebound.equipment.ToolKind;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.processing.ProcessRecipeOrder;
import net.minecraft.core.component.DataComponentPatch;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.ColorRGBA;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.RecipeSerializer;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ColoredFallingBlock;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.FlowingFluid;
import net.minecraft.world.level.material.Fluid;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.extensions.IMenuTypeExtension;
import net.neoforged.neoforge.common.crafting.DataComponentIngredient;
import net.neoforged.neoforge.fluids.BaseFlowingFluid;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.function.Supplier;
import java.util.stream.Stream;

public final class MetallurgyContent {
    private static final Map<ResourceManager, Alloys> ACTIVE_ALLOYS = new WeakHashMap<>();
    public record CastingPreview(List<ItemStack> molds, ItemStack output, boolean replating, FluidStack sampleLiquid) {
        public FluidStack liquid(CastingRecipe recipe) { return sampleLiquid.isEmpty() ? recipe.fluid() : sampleLiquid; }
    }
    private record Alloys(List<RecipeHolder<AlloyRecipe>> ordered, List<RecipeHolder<AlloyRecipe>> active) {}
    private record CastInput(boolean basin, Optional<Ingredient> mold, Fluid fluid, DataComponentPatch patch) {}
    private record MeltInput(Ingredient ingredient, Fluid chargedFluid, int chargedAmount) {}

    public static List<RecipeHolder<CastingRecipe>> authoredCasting(RecipeManager recipes) {
        return recipes.getAllRecipesFor(CASTING.get());
    }

    public static List<RecipeHolder<CastingRecipe>> authoredCasting(RecipeManager recipes, ResourceManager resources) {
        return ProcessRecipeOrder.order(authoredCasting(recipes), resources);
    }

    public static List<RecipeHolder<CastingRecipe>> authoredCasting(Level level) {
        return ProcessRecipeOrder.ordered(level, CASTING.get());
    }

    public static List<RecipeHolder<MeltingRecipe>> authoredMelting(RecipeManager recipes, ResourceManager resources) {
        return ProcessRecipeOrder.order(recipes.getAllRecipesFor(MELTING.get()), resources);
    }

    public static List<RecipeHolder<AlloyRecipe>> activeAlloys(RecipeManager recipes, ResourceManager resources) {
        return AlloyRecipe.distinctInputs(ProcessRecipeOrder.orderById(recipes.getAllRecipesFor(ALLOY.get()), resources));
    }

    public static List<RecipeHolder<AlloyRecipe>> activeAlloys(ServerLevel level) {
        var resources = level.getServer().getResourceManager();
        var ordered = ProcessRecipeOrder.orderedById(level, ALLOY.get());
        var current = ACTIVE_ALLOYS.get(resources);
        if (current == null || current.ordered() != ordered) {
            current = new Alloys(ordered, AlloyRecipe.distinctInputs(ordered));
            ACTIVE_ALLOYS.put(resources, current);
        }
        return current.active();
    }

    /** Drops exactly shadowed foundry routes while the production graph is being prepared. */
    public static Set<ResourceLocation> shadowedFoundryRecipes(RecipeManager recipes, ResourceManager resources) {
        var shadowed = new HashSet<ResourceLocation>();
        var casts = new HashSet<CastInput>();
        for (var holder : authoredCasting(recipes, resources)) {
            var recipe = holder.value();
            if (recipe.treatsWorkpiece()) continue;
            var liquid = recipe.fluid();
            if (!casts.add(new CastInput(recipe.basin(), recipe.mold(), liquid.getFluid(), liquid.getComponentsPatch()))) shadowed.add(holder.id());
        }
        var melts = new HashSet<MeltInput>();
        var allCharges = new HashSet<Ingredient>();
        for (var holder : authoredMelting(recipes, resources)) {
            var recipe = holder.value();
            var key = recipe.matchCastCharge() ? new MeltInput(recipe.ingredient(), recipe.fluid().getFluid(), recipe.fluid().getAmount())
                    : new MeltInput(recipe.ingredient(), null, 0);
            if (allCharges.contains(recipe.ingredient()) || !melts.add(key)) shadowed.add(holder.id());
            if (!recipe.matchCastCharge()) allCharges.add(recipe.ingredient());
        }
        var alloys = activeAlloys(recipes, resources).stream().map(RecipeHolder::id).collect(java.util.stream.Collectors.toSet());
        for (var holder : recipes.getAllRecipesFor(ALLOY.get())) if (!alloys.contains(holder.id())) shadowed.add(holder.id());
        return Set.copyOf(shadowed);
    }

    public static Optional<CastingPreview> previewCasting(ServerLevel level, CastingRecipe recipe) {
        return previewCasting(level, recipe, false);
    }

    public static Optional<CastingPreview> previewCasting(ServerLevel level, CastingRecipe recipe, boolean generated) {
        var catalog = EffectiveRecipeCatalog.current(level);
        var entries = recipe.treatsWorkpiece() ? catalog.workshopRecipes(level) : catalog.recipes();
        var current = entries.stream().filter(entry -> entry.holder().value()==recipe)
                .map(EffectiveRecipeCatalog.Entry::casting).filter(java.util.Objects::nonNull).findFirst();
        if (current.isPresent()) return current;
        if (authoredCasting(level).stream().anyMatch(holder -> holder.value() == recipe)) return Optional.empty();
        var accepted = new ArrayList<ItemStack>();
        ItemStack output = ItemStack.EMPTY;
        for (var mold : CastingPreviews.samples(recipe)) {
            if (generated && CastingProcess.shadowed(level, recipe, mold)) continue;
            var result = CastingPreviews.result(level,recipe,mold);
            if (result.isEmpty()) continue;
            if (!mold.isEmpty()) accepted.add(mold);
            if (output.isEmpty()) output = result;
        }
        return output.isEmpty() ? Optional.empty() : Optional.of(new CastingPreview(List.copyOf(accepted),output,
                EquipmentContent.gearKind(output)==ToolKind.PLATE_SHIELD && accepted.stream().anyMatch(mold -> EquipmentContent.gearKind(mold)==ToolKind.PLATE_SHIELD),
                FluidStack.EMPTY));
    }

    public static java.util.Map<ResourceLocation,List<CastingPreview>> castingPreviews(ServerLevel level,List<RecipeHolder<CastingRecipe>> generated) {
        return CastingPreviews.collect(level,authoredCasting(level),generated);
    }

    public static Map<RecipeHolder<CastingRecipe>, List<CastingPreview>> treatmentPreviews(ServerLevel level, List<ItemStack> workpieces) {
        return CastingPreviews.treatments(level, workpieces);
    }

    public static Stream<RecipeHolder<CastingRecipe>> defaultEquipmentRecipes(ServerLevel level) {
        return CastingProcess.unshadowedDefaults(level);
    }

    public static Stream<RecipeHolder<MeltingRecipe>> defaultPartRecyclingRecipes(ServerLevel level) {
        var recipes = level.getRecipeManager();
        var resources = level.getServer().getResourceManager();
        var parts = MaterialReload.chargedPartMelts(resources).values().stream()
                .filter(holder -> recipes.byKey(holder.id()).isEmpty())
                .map(holder -> {
                    var recipe = holder.value();
                    var sample = recipe.ingredient().getItems()[0].copy();
                    EquipmentContent.recordCastCharge(level, sample, recipe.fluid());
                    return new RecipeHolder<>(holder.id(), new MeltingRecipe(DataComponentIngredient.of(false, sample),
                            recipe.fluid(), recipe.temperature()));
                });
        return Stream.concat(parts, NuggetRecipes.current(level).melts().values().stream()
                        .filter(holder -> recipes.byKey(holder.id()).isEmpty()))
                .filter(holder -> {
                    var part = new SingleRecipeInput(holder.value().ingredient().getItems()[0]);
                    return matchingMelting(level, part).findFirst().isEmpty();
                });
    }

    /** The shared fallback lookup after the caller checks authored recipes. */
    public static Optional<RecipeHolder<MeltingRecipe>> defaultPartRecyclingRecipe(ServerLevel level, SingleRecipeInput input) {
        var stack = input.item();
        var nugget = NuggetRecipes.current(level).melts().get(stack.getItem());
        if (nugget != null && level.getRecipeManager().byKey(nugget.id()).isEmpty()) return Optional.of(nugget);
        var part = EquipmentContent.castPartId(stack);
        var charge = EquipmentContent.castCharge(stack);
        if (part == null || charge == null) return Optional.empty();
        var generated = MaterialReload.chargedPartMelts(level.getServer().getResourceManager())
                .get(new PartCastingDefaults.RecyclingInput(part, charge.fluid()));
        if (generated == null || level.getRecipeManager().byKey(generated.id()).isPresent()) return Optional.empty();
        var recipe = generated.value();
        if (!recipe.matches(input, level) || !BuiltInRegistries.FLUID.getKey(recipe.fluid().getFluid()).equals(charge.fluid())) {
            return Optional.empty();
        }
        int amount = Math.min(charge.amount(), recipe.fluid().getAmount());
        return amount == recipe.fluid().getAmount() ? Optional.of(generated)
                : Optional.of(new RecipeHolder<>(generated.id(), new MeltingRecipe(recipe.ingredient(),
                        recipe.fluid().copyWithAmount(amount), recipe.temperature())));
    }

    /** Choose the authored recipe group before applying temperature or output capacity limits. */
    public static List<RecipeHolder<MeltingRecipe>> meltingRecipesFor(Level level, SingleRecipeInput input) {
        if (input.isEmpty()) return List.of();
        var authored = matchingMelting(level, input).toList();
        return authored.isEmpty() && level instanceof ServerLevel server
                ? defaultPartRecyclingRecipe(server, input).stream().toList() : authored;
    }

    /** The recipe a foundry selects before checking its fuel and its remaining capacity. */
    public static Optional<RecipeHolder<MeltingRecipe>> activeMelting(Level level,ItemStack stack) {
        if (level == null || stack.isEmpty()) return Optional.empty();
        var input = new SingleRecipeInput(stack);
        return matchingMelting(level, input).findFirst().or(() -> level instanceof ServerLevel server
                ? defaultPartRecyclingRecipe(server, input) : Optional.empty());
    }

    public static int foundryHeatLimit() { return MeltingCycle.LAVA_TEMPERATURE; }
    public static boolean canHeatInFoundry(int temperature) { return temperature<=foundryHeatLimit(); }

    public static FluidStack livingMelt(ServerLevel level,net.minecraft.world.entity.LivingEntity entity) {
        return SmelteryEntityMelting.fluidFor(level,entity);
    }

    private static Stream<RecipeHolder<MeltingRecipe>> matchingMelting(Level level, SingleRecipeInput input) {
        return ProcessRecipeOrder.stockCandidates(level, MELTING.get(), input.item(), MeltingRecipe::ingredient).stream()
                .filter(holder -> holder.value().matches(input, level));
    }
    private static CastingBlockEntity castingStation(ServerLevel level, net.minecraft.core.BlockPos position) {
        return level.hasChunkAt(position) && level.getBlockEntity(position) instanceof CastingBlockEntity casting ? casting : null;
    }

    public static boolean isCastingStation(ServerLevel level, net.minecraft.core.BlockPos position) {
        return castingStation(level, position) != null;
    }

    public static boolean openCastingLoading(net.minecraft.server.level.ServerPlayer player,net.minecraft.core.BlockPos position) {
        var casting = castingStation(player.serverLevel(), position);
        return casting != null && casting.openLoading(player);
    }

    /** Extraction of a cooled result for automation; the cast and planned output stay in the table. */
    public static net.minecraft.world.item.ItemStack extractCastingResult(net.minecraft.server.level.ServerLevel level,
            net.minecraft.core.BlockPos position, int amount, boolean simulate) {
        var casting = castingStation(level, position);
        return casting == null ? ItemStack.EMPTY : casting.extractOutput(amount, simulate);
    }

    /** Moves only the items accepted by the destination. Returns true once the output is empty. */
    public static boolean transferCastingResult(ServerLevel level, net.minecraft.core.BlockPos position,
            net.neoforged.neoforge.items.IItemHandler destination, int slot) {
        var casting = castingStation(level, position);
        return casting == null || casting.transferOutput(destination, slot);
    }
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Forgebound.MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(Forgebound.MOD_ID);
    private static final DeferredRegister<Fluid> FLUIDS = DeferredRegister.create(Registries.FLUID, Forgebound.MOD_ID);
    private static final DeferredRegister<FluidType> FLUID_TYPES =
            DeferredRegister.create(NeoForgeRegistries.Keys.FLUID_TYPES, Forgebound.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, Forgebound.MOD_ID);
    private static final DeferredRegister<RecipeType<?>> RECIPES =
            DeferredRegister.create(Registries.RECIPE_TYPE, Forgebound.MOD_ID);
    private static final DeferredRegister<RecipeSerializer<?>> SERIALIZERS =
            DeferredRegister.create(Registries.RECIPE_SERIALIZER, Forgebound.MOD_ID);
    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, Forgebound.MOD_ID);

    static final Supplier<Block> GROUT = buildingBlock("grout", BlockBehaviour.Properties.of().strength(0.8F));
    static final Supplier<Block> SEARED_BRICKS = buildingBlock("seared_bricks",
            BlockBehaviour.Properties.of().strength(3F, 6F).requiresCorrectToolForDrops());
    static final Supplier<MetalStationBlock> MELTER = station("seared_melter", MetalStationBlock.Kind.MELTER);
    static final Supplier<MetalStationBlock> TANK = station("seared_tank", MetalStationBlock.Kind.TANK);
    static final Supplier<MetalStationBlock> GAUGE = station("seared_gauge", MetalStationBlock.Kind.TANK);
    static final Supplier<MetalStationBlock> TABLE = station("casting_table", MetalStationBlock.Kind.TABLE);
    static final Supplier<MetalStationBlock> BASIN = station("casting_basin", MetalStationBlock.Kind.BASIN);
    static final Supplier<MetalStationBlock> CONTROLLER = station("smeltery_controller", MetalStationBlock.Kind.CONTROLLER);
    static final Supplier<MetalStationBlock> DRAIN = station("smeltery_drain", MetalStationBlock.Kind.DRAIN);
    static final Supplier<Block> TIN_ORE = buildingBlock("tin_ore",
            BlockBehaviour.Properties.of().strength(3F, 3F).requiresCorrectToolForDrops());
    static final Supplier<Block> TIN_BLOCK = buildingBlock("tin_block", BlockBehaviour.Properties.of().strength(3F, 6F));
    static final Supplier<Block> BRONZE_BLOCK = buildingBlock("bronze_block", BlockBehaviour.Properties.of().strength(5F, 6F));
    static final Supplier<FaucetBlock> FAUCET = BLOCKS.register("seared_faucet",
            () -> new FaucetBlock(BlockBehaviour.Properties.of().strength(2F).noOcclusion().forceSolidOn()));
    static final Supplier<CastingChannelBlock> CHANNEL = BLOCKS.register("casting_channel",
            () -> new CastingChannelBlock(BlockBehaviour.Properties.of().strength(1F, 10F).noOcclusion().forceSolidOn()));
    static final Supplier<Item> SEARED_BRICK = ITEMS.registerSimpleItem("seared_brick");
    static final Supplier<Item> INGOT_CAST = ITEMS.registerSimpleItem("ingot_cast");
    static final Supplier<Item> NUGGET_CAST = ITEMS.registerSimpleItem("nugget_cast");
    static final Supplier<Item> PICKAXE_HEAD_CAST = ITEMS.registerSimpleItem("pickaxe_head_cast");
    static final Supplier<Item> TIN_INGOT = ITEMS.registerSimpleItem("tin_ingot");
    static final Supplier<Item> BRONZE_INGOT = ITEMS.registerSimpleItem("bronze_ingot");

    static final Metals COPPER = new Metals("copper");
    static final Metals GOLD = new Metals("gold");
    static final Metals TIN = new Metals("tin");
    static final Metals BRONZE = new Metals("bronze");
    static final List<Metals> METALS = List.of(COPPER, GOLD, TIN, BRONZE, new Metals("iron"), new Metals("steel"),
            new Metals("aluminum"), new Metals("aluminum_brass", "alubrass"), new Metals("alumite"),
            new Metals("cobalt"), new Metals("ardite"), new Metals("manyullyn"), new Metals("pig_iron", "pigiron"),
            new Metals("obsidian"), new Metals("emerald", "villager"), new Metals("blood", "cow"));

    static final Supplier<BlockEntityType<MelterBlockEntity>> MELTER_ENTITY = ENTITIES.register("seared_melter",
            () -> BlockEntityType.Builder.of(MelterBlockEntity::new, MELTER.get()).build(null));
    static final Supplier<BlockEntityType<MetalTankBlockEntity>> TANK_ENTITY = ENTITIES.register("seared_tank",
            () -> BlockEntityType.Builder.of(MetalTankBlockEntity::new, TANK.get(), GAUGE.get()).build(null));
    static final Supplier<BlockEntityType<CastingBlockEntity>> CASTING_ENTITY = ENTITIES.register("casting",
            () -> BlockEntityType.Builder.of(CastingBlockEntity::new, TABLE.get(), BASIN.get()).build(null));
    static final Supplier<BlockEntityType<FaucetBlockEntity>> FAUCET_ENTITY = ENTITIES.register("seared_faucet",
            () -> BlockEntityType.Builder.of(FaucetBlockEntity::new, FAUCET.get()).build(null));
    static final Supplier<BlockEntityType<CastingChannelBlockEntity>> CHANNEL_ENTITY = ENTITIES.register("casting_channel",
            () -> BlockEntityType.Builder.of(CastingChannelBlockEntity::new, CHANNEL.get()).build(null));
    static final Supplier<BlockEntityType<SmelteryBlockEntity>> SMELTERY_ENTITY = ENTITIES.register("smeltery_controller",
            () -> BlockEntityType.Builder.of(SmelteryBlockEntity::new, CONTROLLER.get()).build(null));
    static final Supplier<BlockEntityType<SmelteryDrainBlockEntity>> DRAIN_ENTITY = ENTITIES.register("smeltery_drain",
            () -> BlockEntityType.Builder.of(SmelteryDrainBlockEntity::new, DRAIN.get()).build(null));
    static final Supplier<RecipeType<MeltingRecipe>> MELTING = RECIPES.register("melting", () -> RecipeType.simple(id("melting")));
    static final Supplier<RecipeType<CastingRecipe>> CASTING = RECIPES.register("casting", () -> RecipeType.simple(id("casting")));
    static final Supplier<RecipeType<AlloyRecipe>> ALLOY = RECIPES.register("alloy", () -> RecipeType.simple(id("alloy")));
    static final Supplier<RecipeSerializer<MeltingRecipe>> MELTING_SERIALIZER = SERIALIZERS.register("melting",
            () -> new MetalRecipeSerializer<>(MeltingRecipe.CODEC));
    static final Supplier<RecipeSerializer<CastingRecipe>> CASTING_SERIALIZER = SERIALIZERS.register("casting",
            () -> new MetalRecipeSerializer<>(CastingRecipe.CODEC));
    static final Supplier<RecipeSerializer<AlloyRecipe>> ALLOY_SERIALIZER = SERIALIZERS.register("alloy",
            () -> new MetalRecipeSerializer<>(AlloyRecipe.CODEC));
    static final Supplier<MenuType<MelterMenu>> MELTER_MENU = MENUS.register("seared_melter",
            () -> new MenuType<>(MelterMenu::new, FeatureFlags.DEFAULT_FLAGS));
    static final Supplier<MenuType<SmelteryMenu>> SMELTERY_MENU = MENUS.register("smeltery_controller",
            () -> IMenuTypeExtension.create(SmelteryMenu::new));

    private MetallurgyContent() {}

    public static void register(IEventBus bus) {
        SmelteryEntityMelting.register();
        for (String ore : List.of("aluminum", "cobalt", "ardite")) {
            buildingBlock(ore + "_ore", BlockBehaviour.Properties.of().strength(3F, 3F).requiresCorrectToolForDrops());
        }
        for (String ore : List.of("iron", "gold", "copper", "tin", "aluminum", "cobalt")) {
            float hardness = ore.equals("cobalt") ? 10F : 3F;
            blockWithItem(ore + "_gravel_ore", () -> new ColoredFallingBlock(new ColorRGBA(0xff857d72),
                    BlockBehaviour.Properties.ofFullCopy(Blocks.GRAVEL).strength(hardness).requiresCorrectToolForDrops()));
        }
        for (String metal : List.of("aluminum", "aluminum_brass", "alumite", "cobalt", "ardite", "manyullyn", "pig_iron")) {
            ITEMS.registerSimpleItem(metal + "_ingot");
            if (!metal.equals("pig_iron")) {
                buildingBlock(metal + "_block", BlockBehaviour.Properties.of().strength(3F, 6F).requiresCorrectToolForDrops());
            }
        }
        ITEMS.registerSimpleItem("gem_cast");
        ITEMS.registerSimpleItem("shovel_head_cast");
        ITEMS.registerSimpleItem("hatchet_head_cast", new Item.Properties().stacksTo(1));
        for (String shape : List.of("hammer_head", "excavator_head", "broad_axe_head", "scythe_blade",
                "large_plate", "tough_rod", "tough_binding", "knife_blade", "sword_blade", "large_blade",
                "crossbar", "hand_guard", "wide_guard", "small_blade", "arrowhead", "classic_bow_limb",
                "crossbow_limb", "crossbow_body", "shuriken", "sign_head", "helmet_plating",
                "chestplate_plating", "leggings_plating", "boots_plating", "maille",
                "rod", "binding", "chisel_head", "frying_pan_head", "full_guard")) {
            ITEMS.registerSimpleItem(shape + "_cast", new Item.Properties().stacksTo(1));
        }
        ITEMS.register("seared_faucet", () -> new BlockItem(FAUCET.get(), new Item.Properties()));
        ITEMS.register("casting_channel", () -> new BlockItem(CHANNEL.get(), new Item.Properties()));
        BLOCKS.register(bus);
        ITEMS.register(bus);
        FLUIDS.register(bus);
        FLUID_TYPES.register(bus);
        ENTITIES.register(bus);
        RECIPES.register(bus);
        SERIALIZERS.register(bus);
        MENUS.register(bus);
        bus.addListener(MetallurgyContent::registerCapabilities);
    }

    private static void registerCapabilities(RegisterCapabilitiesEvent event) {
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK, TANK_ENTITY.get(), (tank, side) -> tank.tank);
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK, MELTER_ENTITY.get(), (melter, side) -> melter.outputFluid());
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, MELTER_ENTITY.get(), (melter, side) -> melter.inventory);
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK, CASTING_ENTITY.get(),
                (casting, side) -> side == null || side == net.minecraft.core.Direction.UP ? casting.fluidHandler : null);
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK, CHANNEL_ENTITY.get(), CastingChannelBlockEntity::port);
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, CASTING_ENTITY.get(), CastingBlockEntity::items);
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, SMELTERY_ENTITY.get(), (smeltery, side) -> smeltery.inventory);
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK, DRAIN_ENTITY.get(), (drain, side) ->
                side == null || side == drain.getBlockState().getValue(MetalStationBlock.FACING) ? drain.port : null);
    }

    static ResourceLocation id(String path) {
        return ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, path);
    }

    private static Supplier<Block> buildingBlock(String name, BlockBehaviour.Properties properties) {
        return blockWithItem(name, () -> new Block(properties));
    }

    private static <T extends Block> Supplier<T> blockWithItem(String name, Supplier<T> factory) {
        var block = BLOCKS.register(name, factory);
        ITEMS.register(name, () -> new BlockItem(block.get(), new Item.Properties()));
        return block;
    }

    private static Supplier<MetalStationBlock> station(String name, MetalStationBlock.Kind kind) {
        var block = BLOCKS.register(name, () -> new MetalStationBlock(kind,
                BlockBehaviour.Properties.of().strength(3F, 6F).noOcclusion().requiresCorrectToolForDrops()));
        ITEMS.register(name, () -> new BlockItem(block.get(), new Item.Properties()));
        return block;
    }

    public static final class Metals {
        final String name;
        final String texture;
        final Supplier<FluidType> type;
        final Supplier<FlowingFluid> source, flowing;
        final Supplier<LiquidBlock> block;
        final Supplier<Item> bucket;

        Metals(String name) {
            this(name, name);
        }

        Metals(String name, String texture) {
            this(name, texture, FLUID_TYPES, FLUIDS, BLOCKS, ITEMS);
        }

        public Metals(String name, String texture, DeferredRegister<FluidType> types, DeferredRegister<Fluid> fluids,
                      DeferredRegister.Blocks blocks, DeferredRegister.Items items) {
            this.name = name;
            this.texture = texture;
            String id = "molten_" + name;
            type = types.register(id, () -> new FluidType(FluidType.Properties.create()
                    .density(3000).viscosity(6000).temperature(1300).lightLevel(10)));
            source = fluids.register(id, () -> new BaseFlowingFluid.Source(properties()));
            flowing = fluids.register("flowing_" + id, () -> new BaseFlowingFluid.Flowing(properties()));
            block = blocks.register(id, () -> new LiquidBlock(source.get(), BlockBehaviour.Properties.of()
                    .noCollission().strength(100F).noLootTable().liquid().lightLevel(state -> 10)));
            bucket = items.register(id + "_bucket", () -> new BucketItem(source.get(),
                    new Item.Properties().craftRemainder(Items.BUCKET).stacksTo(1)));
        }

        private BaseFlowingFluid.Properties properties() {
            return new BaseFlowingFluid.Properties(type, source, flowing).block(block).bucket(bucket)
                    .slopeFindDistance(2).levelDecreasePerBlock(2).tickRate(30);
        }
    }
}
