package dev.forgebound.compat.recipes;

import dev.forgebound.equipment.AssemblyMenu;
import dev.forgebound.equipment.ClassicModifierRecipe;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.ToolKind;
import dev.forgebound.metallurgy.SmelteryMenu;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.inventory.Slot;
import net.neoforged.neoforge.fluids.FluidStack;

import java.util.List;
import java.util.Optional;

/** A display recipe resolved against the server's active data and item tags. */
public record BrowserRecipe(ResourceLocation id, Station station, List<Ingredient> inputs, List<Ingredient> outputs,
                            int temperature, int coolingTicks, boolean maximumYield, List<Component> details, int replacementSlot,
                            Optional<ClassicModifierRecipe.Payment> modifierPayment, boolean singleBatchTransfer, boolean splitPayment,
                            boolean separatePayment) {
    static final int MAX_INGREDIENTS = SmelteryMenu.MAX_VISIBLE_INPUTS;
    public static final int MAX_DETAIL_LINES = 16;
    private static final int SINGLE_BATCH = 1;
    private static final int SPLIT_PAYMENT = 2;
    private static final int SEPARATE_PAYMENT = 4;
    private static final String SYNTHETIC_ROOT = "/viewer/";

    public static ResourceLocation syntheticId(ResourceLocation id) {
        if (id.getNamespace().equals("forgebound") && id.getPath().startsWith(SYNTHETIC_ROOT)) return id;
        return ResourceLocation.fromNamespaceAndPath("forgebound", SYNTHETIC_ROOT + id.getNamespace() + "/" + id.getPath());
    }

    public static boolean isSyntheticInGroup(ResourceLocation id, String group) {
        var path = id.getPath();
        if (!id.getNamespace().equals("forgebound") || !path.startsWith(SYNTHETIC_ROOT)) return false;
        int groupStart = path.indexOf('/', SYNTHETIC_ROOT.length());
        return groupStart >= 0 && path.startsWith(group + "/", groupStart + 1);
    }

    public BrowserRecipe(ResourceLocation id, Station station, List<Ingredient> inputs, List<Ingredient> outputs,
                         int temperature, int coolingTicks, boolean maximumYield) {
        this(id, station, inputs, outputs, temperature, coolingTicks, maximumYield, List.of());
    }

    public BrowserRecipe(ResourceLocation id, Station station, List<Ingredient> inputs, List<Ingredient> outputs,
                         int temperature, int coolingTicks, boolean maximumYield,List<Component> details) {
        this(id,station,inputs,outputs,temperature,coolingTicks,maximumYield,details,-1);
    }

    public BrowserRecipe(ResourceLocation id, Station station, List<Ingredient> inputs, List<Ingredient> outputs,
                         int temperature, int coolingTicks, boolean maximumYield, List<Component> details, int replacementSlot) {
        this(id, station, inputs, outputs, temperature, coolingTicks, maximumYield, details, replacementSlot, Optional.empty());
    }

    public BrowserRecipe(ResourceLocation id, Station station, List<Ingredient> inputs, List<Ingredient> outputs,
                         int temperature, int coolingTicks, boolean maximumYield, List<Component> details, int replacementSlot,
                         Optional<ClassicModifierRecipe.Payment> modifierPayment) {
        this(id, station, inputs, outputs, temperature, coolingTicks, maximumYield, details, replacementSlot, modifierPayment, false);
    }

    public BrowserRecipe withSingleBatchTransfer(boolean limited) {
        return limited == singleBatchTransfer ? this : new BrowserRecipe(id, station, inputs, outputs, temperature, coolingTicks,
                maximumYield, details, replacementSlot, modifierPayment, limited, splitPayment,separatePayment);
    }

    public BrowserRecipe(ResourceLocation id, Station station, List<Ingredient> inputs, List<Ingredient> outputs,
                         int temperature, int coolingTicks, boolean maximumYield, List<Component> details, int replacementSlot,
                         Optional<ClassicModifierRecipe.Payment> modifierPayment, boolean singleBatchTransfer) {
        this(id,station,inputs,outputs,temperature,coolingTicks,maximumYield,details,replacementSlot,modifierPayment,singleBatchTransfer,false);
    }

    public BrowserRecipe(ResourceLocation id,Station station,List<Ingredient> inputs,List<Ingredient> outputs,int temperature,int coolingTicks,
                         boolean maximumYield,List<Component> details,int replacementSlot,Optional<ClassicModifierRecipe.Payment> modifierPayment,
                         boolean singleBatchTransfer,boolean splitPayment) {
        this(id,station,inputs,outputs,temperature,coolingTicks,maximumYield,details,replacementSlot,modifierPayment,singleBatchTransfer,splitPayment,false);
    }

    public BrowserRecipe withSeparatePayment() {
        return new BrowserRecipe(id,station,inputs,outputs,temperature,coolingTicks,maximumYield,details,replacementSlot,
                modifierPayment,singleBatchTransfer,splitPayment,true);
    }

    public BrowserRecipe withSplitPayment() {
        return new BrowserRecipe(id,station,inputs,outputs,temperature,coolingTicks,maximumYield,details,replacementSlot,
                modifierPayment,true,true,separatePayment);
    }

    <T> T selectPaymentLayout(java.util.function.Function<BrowserRecipe,T> prepare,java.util.function.Predicate<T> ready) {
        return selectPaymentLayout(List::of,prepare,ready);
    }

    <T> T selectPaymentLayout(java.util.function.Function<BrowserRecipe,List<BrowserRecipe>> eligible,
                              java.util.function.Function<BrowserRecipe,T> prepare,java.util.function.Predicate<T> ready) {
        var layouts = new java.util.ArrayList<>(eligible.apply(this));
        if (splitPayment) layouts.addAll(eligible.apply(splitPaymentRecipe()));
        T first = null;
        for (var layout : layouts) {
            var candidate = prepare.apply(layout);
            if (candidate == null) continue;
            if (ready.test(candidate)) return candidate;
            if (first == null) first = candidate;
        }
        return first;
    }

    public BrowserRecipe withPaymentStock(List<List<ItemStack>> choices) {
        var restricted = choices.stream().map(items -> Ingredient.items(items,false)).toList();
        return new BrowserRecipe(id,station,restricted,outputs,temperature,coolingTicks,maximumYield,
                details,replacementSlot,modifierPayment,singleBatchTransfer,false,separatePayment);
    }

    private BrowserRecipe splitPaymentRecipe() {
        var separated = new java.util.ArrayList<Ingredient>();
        for (var payment : inputs) {
            int count = payment.items().getFirst().getCount();
            var unit = Ingredient.items(payment.items().stream().map(stack->stack.copyWithCount(1)).toList(), false);
            for (int index = 0; index < count; index++) separated.add(unit);
        }
        return new BrowserRecipe(id,station,List.copyOf(separated),outputs,temperature,coolingTicks,
                maximumYield,details,replacementSlot,modifierPayment,true,false,separatePayment);
    }

    public enum Category {
        PART_BUILDING("part_building", "part_builder"),
        MELTING("melting", "smeltery_controller", "seared_melter"),
        CASTING("casting", "casting_table", "casting_basin", "forgebound_engineering:continuous_casting"),
        HEATING("heating", "forgebound_metallurgy:high_oven", "forgebound_metallurgy:refining_furnace"),
        PRESSING("pressing", "forgebound_engineering:mechanical_press"),
        MODIFIERS("modifiers", "assembly_bench", "tool_forge"),
        TOOL_BUILDING("equipment_assembly", "assembly_bench", "tool_forge"),
        MAINTENANCE("equipment_maintenance", "assembly_bench", "tool_forge"),
        STENCIL("stencil", "stencil_table"),
        FOUNDRY_FEED("foundry_feed", "smeltery_controller", "smeltery_drain"),
        DECORATION("equipment_decoration","minecraft:crafting_table","minecraft:smithing_table","crafting_station");

        public final ResourceLocation id;
        private final List<String> workstations;

        Category(String name, String... workstations) {
            this.id = ResourceLocation.fromNamespaceAndPath("forgebound", name);
            this.workstations = List.of(workstations);
        }

        public Component title() {
            return Component.translatable("recipe.forgebound.category." + id.getPath());
        }

        public List<ItemStack> workstations() {
            return workstations.stream().map(BrowserRecipe::item).filter(stack -> !stack.isEmpty()).toList();
        }
    }

    public enum Station {
        PART_BUILDER(Category.PART_BUILDING, "part_builder"),
        MELTER(Category.MELTING, "seared_melter"),
        SMELTERY(Category.MELTING, "smeltery_controller"),
        CASTING_TABLE(Category.CASTING, "casting_table"),
        CASTING_BASIN(Category.CASTING, "casting_basin"),
        HIGH_OVEN(Category.HEATING, "forgebound_metallurgy:high_oven"),
        PRESS(Category.PRESSING, "forgebound_engineering:mechanical_press"),
        ASSEMBLY(Category.MODIFIERS, "assembly_bench"),
        REFINING_FURNACE(Category.HEATING, "forgebound_metallurgy:refining_furnace"),
        BENCH_BUILDING(Category.TOOL_BUILDING, "assembly_bench"),
        FORGE_BUILDING(Category.TOOL_BUILDING, "tool_forge"),
        REPAIR(Category.MAINTENANCE,"assembly_bench"),
        REPLACE(Category.MAINTENANCE,"assembly_bench"),
        FORGE_REPLACE(Category.MAINTENANCE,"tool_forge"),
        STENCIL(Category.STENCIL,"stencil_table"),
        ALLOY_FEED(Category.FOUNDRY_FEED,"smeltery_controller"),
        FLUID_FEED(Category.FOUNDRY_FEED,"smeltery_drain"),
        SHARED_HEATING(Category.HEATING,"forgebound_metallurgy:high_oven"),
        @Deprecated // Retain the ordinal for older viewer packets.
        CRAFTING_MODIFIERS(Category.MODIFIERS,"crafting_station"),
        CRAFTING_DECORATION(Category.DECORATION,"minecraft:crafting_table"),
        SMITHING_DECORATION(Category.DECORATION,"minecraft:smithing_table"),
        FORGE_MODIFIERS(Category.MODIFIERS,"tool_forge");

        public final Category category;
        private final String item;

        Station(Category category, String item) {
            this.category = category;
            this.item = item;
        }

        public ItemStack stack() {
            return BrowserRecipe.item(item);
        }
    }

    public Component modifierEquipmentHint() {
        return Component.translatable("recipe.forgebound.modifier_equipment");
    }

    public boolean removesUpgrade() {
        return modifierPayment.filter(ClassicModifierRecipe.Payment::removesUpgrade).isPresent();
    }

    public Optional<ClassicModifierRecipe> modifierDefinition(RecipeManager recipes) {
        if (modifierPayment.isEmpty()) return Optional.empty();
        var direct = modifierDefinition(recipes, id);
        if (direct.isPresent() || !id.getNamespace().equals("forgebound") || !id.getPath().startsWith(SYNTHETIC_ROOT)) return direct;
        // A split payment row appends its variant to the original recipe's namespaced path.
        var path = id.getPath().substring(SYNTHETIC_ROOT.length());
        int namespaceEnd = path.indexOf('/');
        if (namespaceEnd < 0) return Optional.empty();
        var namespace = path.substring(0, namespaceEnd);
        for (int end = path.length(); end > namespaceEnd + 1; end = path.lastIndexOf('/', end - 1)) {
            var source = ResourceLocation.tryBuild(namespace, path.substring(namespaceEnd + 1, end));
            if (source == null) continue;
            var definition = modifierDefinition(recipes, source);
            if (definition.isPresent()) return definition;
        }
        return Optional.empty();
    }

    private Optional<ClassicModifierRecipe> modifierDefinition(RecipeManager recipes, ResourceLocation source) {
        return recipes.byKey(source).map(RecipeHolder::value)
                .filter(ClassicModifierRecipe.class::isInstance).map(ClassicModifierRecipe.class::cast)
                .filter(recipe -> recipe.modifier().equals(modifierPayment.orElseThrow().modifier()));
    }

    boolean transferable(Ingredient input) {
        return !input.items().isEmpty() && (!input.catalyst() || reusableInput(input));
    }

    boolean reusableInput(Ingredient input) {
        return input.catalyst() && switch (station) {
            case PRESS, CASTING_TABLE, CASTING_BASIN -> true;
            default -> false;
        };
    }

    public Component catalystTooltip() {
        if (station == Station.PART_BUILDER) return Component.translatable("recipe.forgebound.pattern_unlock");
        return Component.translatable(station.category == Category.MAINTENANCE
                ? "recipe.forgebound.maintenance_subject" : "recipe.forgebound.reusable");
    }

    List<Ingredient> transferInputs() { return inputs.stream().filter(this::transferable).toList(); }

    public ItemStack assemblySample() {
        if (station.category != Category.TOOL_BUILDING || outputs.isEmpty() || outputs.getFirst().items().isEmpty()) return ItemStack.EMPTY;
        return outputs.getFirst().items().getFirst();
    }

    public ToolKind assemblyKind() { return EquipmentContent.gearKind(assemblySample()); }

    private ItemStack maintenanceSubject() {
        if (station.category != Category.MAINTENANCE || inputs.size()!=2 || !inputs.getFirst().catalyst()
                || inputs.getFirst().items().isEmpty() || inputs.get(1).items().isEmpty()) return ItemStack.EMPTY;
        return inputs.getFirst().items().getFirst();
    }

    List<Slot> maintenanceSlots(AssemblyMenu menu) {
        var example = maintenanceSubject();
        if (example.isEmpty()) return List.of();
        var stock = inputs.get(1).items().getFirst();
        return station == Station.REPAIR ? menu.repairRecipeSlots(id,example,stock) : menu.replacementRecipeSlots(id,example,stock,replacementSlot);
    }

    Optional<Component> maintenanceWarning(AssemblyMenu menu) {
        var example = maintenanceSubject();
        if (example.isEmpty()) return Optional.empty();
        var stock = inputs.get(1).items().getFirst();
        return menu.maintenanceWarning(id, example, stock, replacementSlot);
    }

    private static ItemStack item(String path) {
        var id = path.contains(":") ? ResourceLocation.parse(path) : ResourceLocation.fromNamespaceAndPath("forgebound", path);
        return new ItemStack(BuiltInRegistries.ITEM.get(id));
    }

    public static Optional<BrowserRecipe> itemProcess(ResourceLocation id, Station station,
            List<ItemStack> material, int count, ItemStack result, List<ItemStack> catalyst, List<Component> details) {
        var items = material.stream().map(stack -> stack.copyWithCount(count)).toList();
        if (items.isEmpty() || station.stack().isEmpty()) return Optional.empty();
        var inputs = new java.util.ArrayList<>(List.of(Ingredient.items(items, false)));
        if (!catalyst.isEmpty()) inputs.add(Ingredient.items(catalyst, true));
        return Optional.of(new BrowserRecipe(id, station, List.copyOf(inputs), List.of(Ingredient.item(result, false)),
                0, 0, false, List.copyOf(details)));
    }

    public record Ingredient(List<ItemStack> items, FluidStack fluid, boolean catalyst) {
        private static final StreamCodec<RegistryFriendlyByteBuf, Ingredient> CODEC = StreamCodec.composite(
                ItemStack.STREAM_CODEC.apply(ByteBufCodecs.list()), Ingredient::items,
                FluidStack.OPTIONAL_STREAM_CODEC, Ingredient::fluid,
                ByteBufCodecs.BOOL, Ingredient::catalyst, Ingredient::new);

        public static Ingredient items(List<ItemStack> items, boolean catalyst) {
            return new Ingredient(items, FluidStack.EMPTY, catalyst);
        }

        static Ingredient item(ItemStack item, boolean catalyst) {
            return items(List.of(item.copy()), catalyst);
        }

        static Ingredient fluid(FluidStack fluid) {
            return new Ingredient(List.of(), fluid.copy(), false);
        }
    }

    private static final StreamCodec<RegistryFriendlyByteBuf, List<Ingredient>> SLOTS =
            Ingredient.CODEC.apply(ByteBufCodecs.list(MAX_INGREDIENTS));
    private static final StreamCodec<RegistryFriendlyByteBuf, List<Component>> DETAILS =
            ComponentSerialization.STREAM_CODEC.apply(ByteBufCodecs.list(MAX_DETAIL_LINES));
    private static final StreamCodec<io.netty.buffer.ByteBuf, Optional<ClassicModifierRecipe.Payment>> PAYMENT = ByteBufCodecs.optional(
            StreamCodec.composite(ByteBufCodecs.STRING_UTF8, ClassicModifierRecipe.Payment::modifier,
                    ByteBufCodecs.VAR_INT, ClassicModifierRecipe.Payment::units, ClassicModifierRecipe.Payment::new));

    public static final StreamCodec<RegistryFriendlyByteBuf, BrowserRecipe> CODEC =
            StreamCodec.ofMember(BrowserRecipe::encode, BrowserRecipe::decode);

    private void encode(RegistryFriendlyByteBuf buf) {
        ResourceLocation.STREAM_CODEC.encode(buf, id);
        buf.writeVarInt(station.ordinal());
        SLOTS.encode(buf, inputs);
        SLOTS.encode(buf, outputs);
        buf.writeVarInt(temperature);
        buf.writeVarInt(coolingTicks);
        buf.writeBoolean(maximumYield);
        DETAILS.encode(buf, details);
        buf.writeVarInt(replacementSlot);
        PAYMENT.encode(buf, modifierPayment);
        buf.writeByte((singleBatchTransfer ? SINGLE_BATCH : 0) | (splitPayment ? SPLIT_PAYMENT : 0)
                | (separatePayment ? SEPARATE_PAYMENT : 0));
    }

    private static BrowserRecipe decode(RegistryFriendlyByteBuf buf) {
        var id = ResourceLocation.STREAM_CODEC.decode(buf);
        var station = Station.values()[buf.readVarInt()];
        var inputs = SLOTS.decode(buf);
        var outputs = SLOTS.decode(buf);
        int temperature = buf.readVarInt();
        int coolingTicks = buf.readVarInt();
        boolean maximumYield = buf.readBoolean();
        var details = DETAILS.decode(buf);
        int replacementSlot = buf.readVarInt();
        var payment = PAYMENT.decode(buf);
        int flags = buf.readUnsignedByte();
        return new BrowserRecipe(id,station,inputs,outputs,temperature,coolingTicks,maximumYield,details,replacementSlot,payment,
                (flags & SINGLE_BATCH) != 0, (flags & SPLIT_PAYMENT) != 0, (flags & SEPARATE_PAYMENT) != 0);
    }
}
