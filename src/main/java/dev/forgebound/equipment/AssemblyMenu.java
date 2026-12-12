package dev.forgebound.equipment;

import dev.forgebound.compat.recipes.BrowserRecipe;
import dev.forgebound.equipment.ToolPartDefinition.Role;
import dev.forgebound.equipment.WorkshopOperation.Status;
import dev.forgebound.material.MaterialReload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.DataSlot;
import net.minecraft.world.inventory.ItemCombinerMenu;
import net.minecraft.world.inventory.ItemCombinerMenuSlotDefinition;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public final class AssemblyMenu extends ItemCombinerMenu {
    public static final int BASE_SLOT = ToolAssembly.BASE_SLOT;
    public static final int PART_SLOT = ToolAssembly.PART_SLOT;
    public static final int BINDING_SLOT = ToolAssembly.BINDING_SLOT;
    public static final int EXTRA_SLOT = ToolAssembly.EXTRA_SLOT;
    public static final int RESULT_SLOT = 4;
    public static final int MODIFIER_EQUIPMENT_CELL = 4;
    private static final int MODIFIER_INPUTS = 8;
    private static final int PLAYER_START = RESULT_SLOT + 1;
    private static final int PLAYER_END = PLAYER_START + 36;
    private static final int SHARED_PAYMENT_INPUTS = RESULT_SLOT - PART_SLOT;
    static final int WARHAMMER_BUTTON = 3;
    static final int SWAP_SLOT_BUTTON = 4;
    static final int SWAP_AUTO_BUTTON = 8;
    static final int REMOVE_PREVIOUS = 9;
    static final int REMOVE_NEXT = 10;
    static final int TOOL_BUTTON_START = 16;
    private boolean warhammerMode;
    private boolean throwingKnifeMode;

    private static final int LAYOUT_DATA_INDEX = 1;
    private static final int ASSEMBLY_KIND_DATA_INDEX = 2;
    private static final int FORGE_DATA_INDEX = 3;
    private static final int MANUAL_KIND_DATA_INDEX = 4;
    private static final int SWAP_SLOT_DATA_INDEX = 6;

    private final DataSlot status = DataSlot.standalone();
    private final DataSlot layout = DataSlot.standalone();
    private final DataSlot assemblyKind = DataSlot.standalone();
    private final DataSlot forge = DataSlot.standalone();
    private final DataSlot manualKind = DataSlot.standalone();
    private final DataSlot swapSlot = DataSlot.standalone();
    private final ModifierAvailability modifiers = new ModifierAvailability();
    private final ModifierRemoval.Selection removal = new ModifierRemoval.Selection();
    private final WorkshopResultSync resultSync = new WorkshopResultSync(RESULT_SLOT);
    private final WorkshopLinks workshopLinks;
    private final SimpleContainer additionalPayments = new SimpleContainer(MODIFIER_INPUTS - SHARED_PAYMENT_INPUTS);
    private final List<Slot> paymentSlots;
    private StationLayout selectedLayout;
    private ToolKind selectedKind;
    private ItemStack swapBase = ItemStack.EMPTY;
    private WorkshopOperation shownOperation;
    private boolean updatingInputs;
    private int lastRefreshTick = Integer.MIN_VALUE;

    public AssemblyMenu(int id, Inventory inventory) {
        this(id, inventory, ContainerLevelAccess.NULL, false);
    }

    AssemblyMenu(int id, Inventory inventory, ContainerLevelAccess access, boolean forge) {
        super(EquipmentContent.ASSEMBLY_MENU.get(), id, inventory, access);
        addDataSlot(status);
        addDataSlot(layout);
        addDataSlot(assemblyKind);
        this.forge.set(forge ? 1 : 0);
        addDataSlot(this.forge);
        addDataSlot(manualKind);
        workshopLinks = new WorkshopLinks(inventory.player, access);
        addDataSlot(workshopLinks.mask());
        swapSlot.set(-1);
        addDataSlot(swapSlot);
        addDataSlots(modifiers);
        addDataSlot(removal);
        var payments = new ArrayList<>(slots.subList(PART_SLOT, EXTRA_SLOT + 1));
        for (int index = 0; index < additionalPayments.getContainerSize(); index++) {
            payments.add(addSlot(new Slot(additionalPayments, index, -999, -999) {
                @Override public boolean isActive() { return activeLayout() == StationLayout.REPAIR; }
                @Override public boolean mayPlace(ItemStack stack) { return isActive() && isServiceItem(stack); }
            }));
        }
        paymentSlots = List.copyOf(payments);
        additionalPayments.addListener(ignored -> createResult());
    }

    @Override
    protected ItemCombinerMenuSlotDefinition createInputSlotDefinitions() {
        return ItemCombinerMenuSlotDefinition.create()
                .withSlot(BASE_SLOT, 53, 22, stack -> isTool(stack)
                        || (activeLayout() != StationLayout.REPAIR && hasRole(stack, Role.HEAD)))
                .withSlot(PART_SLOT, 15, 60, stack -> switch (activeLayout()) {
                    case ASSEMBLE -> usingSelectedKind() ? acceptsSelectedPart(stack, PART_SLOT)
                            : hasRole(stack, Role.HANDLE) || forge() && hasRole(stack, Role.TOUGH_HANDLE)
                            || acceptsRangedSlot(stack, PART_SLOT)
                            || assemblyKind() == ToolKind.ARROW && hasRole(stack, Role.TOUGH_HANDLE)
                            || assemblyKind() == ToolKind.SHEARS && hasRole(stack, Role.HEAD);
                    case SWAP -> acceptsReplacement(stack);
                    case REPAIR -> isServiceItem(stack);
                })
                .withSlot(BINDING_SLOT, 33, 42, stack -> switch (activeLayout()) {
                    case ASSEMBLE -> usingSelectedKind() ? acceptsSelectedPart(stack, BINDING_SLOT)
                            : assemblyKind().requiresBinding() && hasRole(stack, Role.BINDING)
                            || acceptsRangedSlot(stack, BINDING_SLOT)
                            || canAddMattockHead() && hasRole(stack, Role.HEAD)
                            || forge() && (assemblyKind() == ToolKind.LUMBER_AXE || assemblyKind() == ToolKind.BATTLEAXE)
                                && hasRole(stack, Role.HEAD)
                            || forge() && assemblyKind().roles().size() == 4 && hasRole(stack, assemblyKind().roles().get(2));
                    case SWAP -> false;
                    case REPAIR -> isServiceItem(stack);
                })
                .withSlot(EXTRA_SLOT, -999, -999, stack -> switch (activeLayout()) {
                    case ASSEMBLE -> forge() && (usingSelectedKind() ? acceptsSelectedPart(stack, EXTRA_SLOT)
                            : assemblyKind().roles().size() == 4 && hasRole(stack, assemblyKind().roles().get(3))
                            || assemblyKind() == ToolKind.SHORTBOW && hasRole(stack, Role.PLATE));
                    case SWAP -> forge() && assemblyKind().roles().size() == 4 && hasRole(stack, assemblyKind().roles().get(3));
                    case REPAIR -> isServiceItem(stack);
                })
                .withResultSlot(RESULT_SLOT, 114, 38)
                .build();
    }

    private boolean isPart(ItemStack stack) {
        return inputRole(stack) != null;
    }

    private static boolean isTool(ItemStack stack) {
        return EquipmentContent.gearKind(stack) != null;
    }

    private boolean isServiceItem(ItemStack stack) {
        if (stack.isEmpty() || isTool(stack)) return false;
        if (player.level().getRecipeManager().getAllRecipesFor(PartStationContent.MODIFIER_RECIPE.get()).stream()
                .anyMatch(holder -> holder.value().acceptsServicePayment(stack))) return true;
        if (isPart(stack)) return false;
        if (PickaxeRepair.isRepairMaterial(stack)) return true;
        var tool = inputSlots.getItem(BASE_SLOT);
        if (!isTool(tool)) return false;
        return !(player instanceof ServerPlayer user)
                || ToolMaintenance.repairSources(user.serverLevel(),tool).stream().anyMatch(source -> source.units(user.serverLevel(),stack) > 0);
    }

    private boolean hasRole(ItemStack stack, Role role) {
        return inputRole(stack) == role;
    }

    private Role inputRole(ItemStack stack) {
        return activeLayout() == StationLayout.REPAIR ? ToolPart.roleOf(stack) : ToolPart.roleOf(stack, assemblyKind());
    }

    private boolean acceptsReplacement(ItemStack stack) {
        int slot = selectedSwapSlot();
        var roles = assemblyKind().roles();
        return slot == -1 ? isPart(stack) : slot < roles.size() && inputRole(stack) == roles.get(slot);
    }

    private boolean acceptsSelectedPart(ItemStack stack, int slot) {
        var roles = assemblyKind().roles();
        return slot < roles.size() && hasRole(stack, roles.get(slot));
    }

    private boolean usingSelectedKind() {
        return player instanceof ServerPlayer ? selectedKind != null : hasSelectedKind();
    }

    private boolean canAddMattockHead() {
        return assemblyKind() == ToolKind.HATCHET || assemblyKind() == ToolKind.MATTOCK;
    }

    private boolean acceptsRangedSlot(ItemStack stack, int slot) {
        var kind = assemblyKind();
        return kind.isRanged() && slot < kind.roles().size() && hasRole(stack, kind.roles().get(slot));
    }

    @Override
    protected boolean isValidBlock(BlockState state) {
        return state.is(forge() ? EquipmentContent.FORGE.get() : EquipmentContent.BENCH.get());
    }

    Status status() {
        return Status.byId(status.get());
    }

    StationLayout layout() {
        return StationLayout.byId(layout.get());
    }

    ToolKind assemblyKind() {
        return ToolKind.byNetworkId(assemblyKind.get());
    }

    boolean forge() {
        return forge.get() == 1;
    }

    WorkshopLinks workshopLinks() { return workshopLinks; }

    boolean hasSelectedKind() {
        return manualKind.get() == 1;
    }

    public int selectedSwapSlot() { return swapSlot.get(); }

    public static net.minecraft.world.inventory.MenuType<AssemblyMenu> registeredType() { return EquipmentContent.ASSEMBLY_MENU.get(); }
    public List<Slot> recipeSupplySlots() { return slots.subList(PLAYER_START, PLAYER_END); }

    List<Slot> maintenancePayments() { return paymentSlots; }

    public record RecipePosition(int x, int y) {}

    public static List<RecipePosition> recipeAssemblyLayout(ToolKind kind) {
        return java.util.stream.IntStream.range(0,kind.roles().size()).mapToObj(slot->{
            var position = StationLayout.assemblyPosition(kind,slot);
            return new RecipePosition(position.x(),position.y());
        }).toList();
    }

    public List<Slot> assemblyRecipeSlots(ToolKind kind) {
        if (kind == null || activeLayout() != StationLayout.ASSEMBLE || !usingSelectedKind()
                || assemblyKind() != kind || !canSelectKind(kind)) return List.of();
        return slots.subList(BASE_SLOT,BASE_SLOT+kind.roles().size());
    }

    public List<Slot> assemblyRecipeSlots() { return assemblyRecipeSlots(assemblyKind()); }

    public List<Slot> assemblyRecipeSlots(BrowserRecipe recipe) {
        var slots = assemblyRecipeSlots(EquipmentContent.gearKind(recipe.assemblySample()));
        if (slots.isEmpty()) return slots;
        return assemblyRecipeStatus(recipe) == Status.READY ? slots : List.of();
    }

    public Optional<Component> assemblyRecipeWarning(BrowserRecipe recipe) {
        if (assemblyRecipeSlots(EquipmentContent.gearKind(recipe.assemblySample())).isEmpty()) return Optional.empty();
        var status = assemblyRecipeStatus(recipe);
        return status.blocked() ? Optional.of(status.warning()) : Optional.empty();
    }

    private Status assemblyRecipeStatus(BrowserRecipe recipe) {
        var sample = recipe.assemblySample();
        if (player instanceof ServerPlayer user && access != ContainerLevelAccess.NULL) {
            return EffectiveAssemblyCatalog.publishedSample(user.serverLevel(), sample)
                    .filter(row -> row.viewerId().equals(recipe.id())).map(this::assemblyStatus).orElse(Status.MISMATCH);
        }
        return player.level().isClientSide() ? ClientWorkshopInfo.assemblyStatus(recipe.id(), sample) : Status.INPUT;
    }

    Status assemblyStatus(EffectiveAssemblyCatalog.Recipe recipe) {
        if (!(player instanceof ServerPlayer user) || assemblyRecipeSlots(recipe.tool().kind()).isEmpty()) return Status.INPUT;
        var operation = ToolAssembly.plan(user, ToolAssembly.fullInput(recipe.inputs()), selection());
        return operation.ready() && !recipe.id().equals(EquipmentContent.gearDefinition(operation.output()))
                ? Status.MISMATCH : operation.status();
    }

    public List<Slot> modifierRecipeSlots(int count) {
        if (activeLayout() != StationLayout.REPAIR || !isTool(getSlot(BASE_SLOT).getItem())) return List.of();
        return WorkshopInventoryMenu.selectPaymentSlots(paymentSlots,count);
    }

    public static int modifierMaterialCell(int input) {
        return input < MODIFIER_EQUIPMENT_CELL ? input : input + 1;
    }

    public List<Slot> modifierRecipeSlots(BrowserRecipe recipe) {
        var slots = modifierRecipeSlots(recipe.inputs().size());
        if (slots.isEmpty()) return slots;
        refreshModifiers(getSlot(BASE_SLOT).getItem());
        return modifiers.allows(recipe) ? slots : List.of();
    }

    public Optional<Component> modifierRecipeWarning(BrowserRecipe recipe) {
        if (activeLayout() != StationLayout.REPAIR || !isTool(getSlot(BASE_SLOT).getItem())) {
            return Optional.of(recipe.modifierEquipmentHint());
        }
        if (modifierRecipeSlots(recipe.inputs().size()).isEmpty()) return Optional.empty();
        refreshModifiers(getSlot(BASE_SLOT).getItem());
        return modifiers.warning(recipe);
    }

    private void refreshModifiers(ItemStack tool) {
        if (access != ContainerLevelAccess.NULL) modifiers.refresh(player, this, tool);
    }

    public List<BrowserRecipe> modifierPaymentLayouts(BrowserRecipe recipe) {
        refreshModifiers(getSlot(BASE_SLOT).getItem());
        return modifiers.paymentLayouts(recipe);
    }

    public Optional<ClassicModifierRecipe> modifierDefinition(BrowserRecipe recipe) {
        return recipe.modifierDefinition(player.level().getRecipeManager());
    }

    public List<ClassicModifierRecipe> modifierDefinitions() {
        return player.level().getRecipeManager().getAllRecipesFor(PartStationContent.MODIFIER_RECIPE.get()).stream()
                .map(net.minecraft.world.item.crafting.RecipeHolder::value).toList();
    }

    void setTraitUpgradeOffers(java.util.Map<ResourceLocation,Integer> values,ModifierRepairInputs inputs,ModifierSeparateInputs separate) {
        modifiers.setTraitOffers(values,inputs,separate);
    }

    Optional<Component> servicePreview() { return modifiers.servicePreview(); }

    boolean removingUpgrade() { return removal.active(); }
    int removalCount() { return removal.size(inputSlots.getItem(BASE_SLOT)); }
    Component removalLabel() { return removal.label(inputSlots.getItem(BASE_SLOT)); }

    void setServicePreview(Optional<Component> preview) { modifiers.setServicePreview(preview); }

    public List<Slot> repairRecipeSlots(ResourceLocation recipe,ItemStack example,ItemStack stock) {
        return repairRecipeStatus(recipe, example, stock) == Status.READY
                ? modifierRecipeSlots(1) : List.of();
    }

    public List<Slot> replacementRecipeSlots(ResourceLocation recipe,ItemStack example,ItemStack replacement,int slot) {
        return replacementRecipeStatus(recipe, example, replacement, slot) == Status.READY ? List.of(getSlot(PART_SLOT)) : List.of();
    }

    public Optional<Component> maintenanceWarning(ResourceLocation recipe,ItemStack example,ItemStack stock,int slot) {
        var status = slot < 0 ? repairRecipeStatus(recipe, example, stock) : replacementRecipeStatus(recipe, example, stock, slot);
        return status.blocked() ? Optional.of(status.warning()) : Optional.empty();
    }

    private Status repairRecipeStatus(ResourceLocation recipe, ItemStack example, ItemStack stock) {
        if (modifierRecipeSlots(1).isEmpty()) return Status.INPUT;
        return MaintenanceCatalog.repairStatus(player, recipe, getSlot(BASE_SLOT).getItem(), example, stock);
    }

    private Status replacementRecipeStatus(ResourceLocation recipe, ItemStack example, ItemStack replacement, int slot) {
        if (activeLayout() != StationLayout.SWAP || selectedSwapSlot() != slot || slot < 0
                || getSlot(BINDING_SLOT).hasItem() || getSlot(EXTRA_SLOT).hasItem()) return Status.INPUT;
        if (!forge() && assemblyKind().requiresForge()) return Status.FORGE_REQUIRED;
        return MaintenanceCatalog.replacementStatus(player, recipe, getSlot(BASE_SLOT).getItem(), example, replacement, slot);
    }

    boolean canSelectKind(ToolKind kind) {
        if (kind.requiresForge() && !forge()) return false;
        var roles = kind.roles();
        for (int slot = BASE_SLOT; slot <= EXTRA_SLOT; slot++) {
            var stack = getSlot(slot).getItem();
            if (!stack.isEmpty() && (slot >= roles.size() || ToolPart.roleOf(stack,kind) != roles.get(slot))) return false;
        }
        return true;
    }

    @Override
    public boolean clickMenuButton(Player user, int buttonId) {
        if (!(user instanceof ServerPlayer serverPlayer) || user != player || !stillValid(user)) return false;
        if (WorkshopLinks.isNavigation(buttonId)) return workshopLinks.open(user, buttonId);
        if (buttonId == REMOVE_PREVIOUS || buttonId == REMOVE_NEXT) {
            if (activeLayout() != StationLayout.REPAIR) return false;
            createResult();
            if (!removal.cycle(inputSlots.getItem(BASE_SLOT),buttonId == REMOVE_PREVIOUS ? -1 : 1)) return false;
            createResult();
            return true;
        }
        if (buttonId >= SWAP_SLOT_BUTTON && buttonId <= SWAP_AUTO_BUTTON) {
            if (activeLayout() != StationLayout.SWAP) return false;
            var fitted = EquippedToolParts.get(getSlot(BASE_SLOT).getItem());
            int target = buttonId == SWAP_AUTO_BUTTON ? -1 : buttonId-SWAP_SLOT_BUTTON;
            if (fitted == null || target >= fitted.ids().size() || assemblyKind().requiresForge() && !forge()) return false;
            swapSlot.set(target);
            createResult();
            return true;
        }
        if (buttonId >= TOOL_BUTTON_START) {
            var requested = ToolKind.byNetworkId(buttonId - TOOL_BUTTON_START);
            if (requested == null || !canSelectKind(requested)) return false;
            selectedLayout = StationLayout.ASSEMBLE;
            selectedKind = requested;
            createResult();
            return true;
        }
        if (buttonId == WARHAMMER_BUTTON
                && activeLayout() == StationLayout.ASSEMBLE && inputSlots.getItem(BINDING_SLOT).isEmpty()
                && (assemblyKind() == ToolKind.DAGGER || assemblyKind() == ToolKind.THROWING_KNIFE)) {
            var resources = serverPlayer.server.getResourceManager();
            var head = ToolPart.fromInput(resources, inputSlots.getItem(BASE_SLOT));
            if (head == null || MaterialReload.throwingKnifeForBlade(resources, head.id()) == null) return false;
            throwingKnifeMode = !throwingKnifeMode;
            createResult();
            return true;
        }
        if (buttonId == WARHAMMER_BUTTON
                && forge() && activeLayout() == StationLayout.ASSEMBLE
                && (assemblyKind() == ToolKind.HAMMER || assemblyKind() == ToolKind.WARHAMMER)) {
            var resources = serverPlayer.server.getResourceManager();
            var head = ToolPart.fromInput(resources, inputSlots.getItem(BASE_SLOT));
            if (head == null || MaterialReload.warhammerForHead(resources, head.id()) == null) return false;
            warhammerMode = !warhammerMode;
            createResult();
            return true;
        }
        StationLayout requested = StationLayout.byId(buttonId);
        if (requested == null) {
            return false;
        }
        selectedLayout = requested;
        selectedKind = null;
        createResult();
        return true;
    }

    @Override
    public void setData(int index, int value) {
        if ((index == LAYOUT_DATA_INDEX && StationLayout.byId(value) == null)
                || (index == ASSEMBLY_KIND_DATA_INDEX && ToolKind.byNetworkId(value) == null)
                || (index == SWAP_SLOT_DATA_INDEX && (value < -1 || value > EXTRA_SLOT))) {
            return;
        }
        super.setData(index, value);
        if (index == LAYOUT_DATA_INDEX || index == ASSEMBLY_KIND_DATA_INDEX || index == FORGE_DATA_INDEX
                || index == MANUAL_KIND_DATA_INDEX) {
            layout().moveInputs(this);
        }
    }

    @Override
    public void createResult() {
        if (!updatingInputs && player instanceof ServerPlayer serverPlayer) {
            StationLayout active = activeLayout();
            if (active != StationLayout.REPAIR) returnAdditionalPayments(serverPlayer);
            var current = active == StationLayout.SWAP ? inputSlots.getItem(BASE_SLOT) : ItemStack.EMPTY;
            if (swapBase != current) {
                swapBase = current;
                swapSlot.set(-1);
            }
            layout.set(active.ordinal());
            manualKind.set(selectedKind == null ? 0 : 1);
            assemblyKind.set(assemblyKind(serverPlayer).ordinal());
            active.moveInputs(this);
            publish(plan(serverPlayer));
        }
    }

    private ToolKind assemblyKind(ServerPlayer user) {
        var resources = user.server.getResourceManager();
        var base = inputSlots.getItem(BASE_SLOT);
        var kind = EquipmentContent.gearKind(base);
        if (kind != null) return kind;
        if (selectedKind != null) return selectedKind;
        var head = ToolPart.fromInput(resources, base);
        if (head == null) {
            return ToolKind.PICKAXE;
        }
        var id = ToolAssembly.definition(resources, inputStacks(), head, selection());
        return id == null ? ToolKind.PICKAXE : MaterialReload.tool(resources, id).kind();
    }

    private StationLayout detectLayout() {
        return ToolAssembly.layoutFor(inputSlots.getItem(BASE_SLOT));
    }

    private StationLayout activeLayout() {
        if (player instanceof ServerPlayer) {
            return selectedLayout != null ? selectedLayout : detectLayout();
        }
        return layout();
    }

    @Override
    public void broadcastChanges() {
        if (player instanceof ServerPlayer serverPlayer && serverPlayer.tickCount % 10 == 0
                && serverPlayer.tickCount != lastRefreshTick && (!inputSlots.isEmpty() || !additionalPayments.isEmpty())) {
            lastRefreshTick = serverPlayer.tickCount;
            createResult();
        }
        refreshModifiers(activeLayout() == StationLayout.REPAIR ? inputSlots.getItem(BASE_SLOT) : ItemStack.EMPTY);
        int before = resultSync.beforeBroadcast(this);
        super.broadcastChanges();
        resultSync.afterBroadcast(this, before);
    }

    @Override public void sendAllDataToRemote() {
        resultSync.published();
        super.sendAllDataToRemote();
    }

    public boolean acceptsResultClick(int clientState) {
        if (resultSync.isCurrent(this,clientState)) return true;
        createResult();
        refreshModifiers(activeLayout() == StationLayout.REPAIR ? inputSlots.getItem(BASE_SLOT) : ItemStack.EMPTY);
        broadcastFullState();
        return false;
    }

    private void publish(WorkshopOperation operation) {
        if ((operation.ready() || shownOperation != null && shownOperation.ready())
                && !operation.sameSettlement(shownOperation)) resultSync.changed();
        shownOperation = operation;
        status.set(operation.status().ordinal());
        setServicePreview(operation.servicePreview());
        if (!ItemStack.matches(operation.output(), resultSlots.getItem(0))) {
            resultSlots.setItem(0, operation.output().copy());
        }
    }

    @Override
    protected boolean mayPickup(Player user, boolean hasItem) {
        if (!hasItem || !(user instanceof ServerPlayer serverPlayer)) {
            return hasItem;
        }
        WorkshopOperation fresh = plan(serverPlayer);
        if (!fresh.sameSettlement(shownOperation) || !ItemStack.matches(resultSlots.getItem(0), fresh.output())) {
            publish(fresh);
            return false;
        }
        return fresh.status() == Status.READY;
    }

    @Override
    public ItemStack quickMoveStack(Player user, int slot) {
        if (user != player || slot < 0 || slot >= slots.size() || !stillValid(user)) return ItemStack.EMPTY;
        if (slot == RESULT_SLOT && !mayPickup(user, getSlot(slot).hasItem())) {
            return ItemStack.EMPTY;
        }
        var source = getSlot(slot);
        if (slot >= PLAYER_START && slot < PLAYER_END && activeLayout() == StationLayout.REPAIR && isServiceItem(source.getItem())) {
            return source.mayPickup(user) ? quickMovePayment(user, source) : ItemStack.EMPTY;
        }
        if (slot < PLAYER_END) {
            return super.quickMoveStack(user, slot);
        }
        if (!source.hasItem() || !source.mayPickup(user)) return ItemStack.EMPTY;
        var stack = source.getItem();
        var original = stack.copy();
        if (!moveItemStackTo(stack, PLAYER_START, PLAYER_END, true)) return ItemStack.EMPTY;
        WorkshopInventoryMenu.finishSlot(source, stack);
        source.onTake(user, stack);
        return original;
    }

    private ItemStack quickMovePayment(Player user, Slot source) {
        var stock = source.getItem();
        var original = stock.copy();
        updatingInputs = true;
        try {
            // The player inventory splits the menu indices of the eight payment slots.
            for (var payment : paymentSlots) {
                var staged = payment.getItem();
                if (ItemStack.isSameItemSameComponents(staged, stock) && staged.getCount() < payment.getMaxStackSize(stock)) {
                    payment.safeInsert(stock);
                    if (stock.isEmpty()) break;
                }
            }
            if (!stock.isEmpty()) {
                for (var payment : paymentSlots) {
                    if (payment.hasItem() || !payment.mayPlace(stock)) continue;
                    payment.safeInsert(stock);
                    break;
                }
            }
            if (stock.getCount() == original.getCount()) return ItemStack.EMPTY;
            WorkshopInventoryMenu.finishSlot(source, stock);
            source.onTake(user, stock);
        } finally {
            updatingInputs = false;
        }
        createResult();
        return original;
    }

    @Override
    public void removed(Player user) {
        access.execute((level, pos) -> returnAdditionalPayments(user));
        super.removed(user);
    }

    private void returnAdditionalPayments(Player user) {
        if (additionalPayments.isEmpty()) return;
        updatingInputs = true;
        try {
            clearContainer(user, additionalPayments);
        } finally {
            updatingInputs = false;
        }
    }

    @Override
    protected boolean canMoveIntoInputSlots(ItemStack stack) {
        if (isTool(stack)) {
            return inputSlots.getItem(BASE_SLOT).isEmpty();
        }
        return activeLayout() == StationLayout.REPAIR ? isServiceItem(stack) : isPart(stack);
    }

    @Override
    public int getSlotToQuickMoveTo(ItemStack stack) {
        if (activeLayout() == StationLayout.REPAIR && isServiceItem(stack)) {
            return PART_SLOT;
        }
        var role = inputRole(stack);
        if (role == null) {
            return BASE_SLOT;
        }
        if (activeLayout() == StationLayout.SWAP) {
            return PART_SLOT;
        }
        var kind = assemblyKind();
        if (usingSelectedKind() || kind.isRanged()) {
            for (int slot = 0; slot < kind.roles().size(); slot++) {
                if (kind.roles().get(slot) == role && inputSlots.getItem(slot).isEmpty() && getSlot(slot).mayPlace(stack)) return slot;
            }
            if (kind == ToolKind.SHORTBOW && forge() && role == Role.PLATE) return EXTRA_SLOT;
        }
        return switch (role) {
            case HEAD -> inputSlots.getItem(BASE_SLOT).isEmpty() ? BASE_SLOT
                    : assemblyKind() == ToolKind.SHEARS ? PART_SLOT
                    : canAddMattockHead() || forge() && (assemblyKind() == ToolKind.LUMBER_AXE || assemblyKind() == ToolKind.BATTLEAXE)
                        ? BINDING_SLOT : BASE_SLOT;
            case HANDLE -> PART_SLOT;
            case TOUGH_HANDLE -> assemblyKind().roles().size() == 4 && assemblyKind().roles().get(3) == Role.TOUGH_HANDLE
                    && !inputSlots.getItem(PART_SLOT).isEmpty()
                    ? EXTRA_SLOT : PART_SLOT;
            case BINDING -> BINDING_SLOT;
            case PLATE -> inputSlots.getItem(BINDING_SLOT).isEmpty() ? BINDING_SLOT : EXTRA_SLOT;
            case TOUGH_BINDING -> assemblyKind() == ToolKind.SCYTHE ? BINDING_SLOT : EXTRA_SLOT;
            case LIMB -> BINDING_SLOT;
            case GRIP -> EXTRA_SLOT;
            case STRING, FLETCHING -> PART_SLOT;
        };
    }

    @Override
    public boolean canTakeItemForPickAll(ItemStack stack, Slot slot) {
        return slot.container != resultSlots && super.canTakeItemForPickAll(stack, slot);
    }

    @Override
    protected void onTake(Player user, ItemStack taken) {
        if (!(user instanceof ServerPlayer serverPlayer)) {
            return;
        }
        WorkshopOperation operation = plan(serverPlayer);
        if (operation.status() != Status.READY) {
            throw new IllegalStateException("Forgebound assembly changed after the result was validated");
        }
        ItemStack base = inputSlots.getItem(BASE_SLOT);
        boolean assembling = hasRole(base, Role.HEAD);
        boolean repairing = activeLayout() == StationLayout.REPAIR;
        ItemStack baseRemainder = operation.returned().isEmpty()
                ? base.copyWithCount(base.getCount() - 1) : operation.returned();
        updatingInputs = true;
        try {
            inputSlots.setItem(BASE_SLOT, baseRemainder);
            if (repairing) {
                for (int index=0; index<paymentSlots.size(); index++) {
                    var slot = paymentSlots.get(index);
                    operation.spendPayment(slot.container,slot.getContainerSlot(),index,serverPlayer);
                }
            } else {
                WorkshopOperation.spendIngredient(inputSlots,PART_SLOT,serverPlayer);
                if (assembling) WorkshopOperation.spendIngredient(inputSlots,BINDING_SLOT,serverPlayer);
                WorkshopOperation.spendIngredient(inputSlots,EXTRA_SLOT,serverPlayer);
            }
        } finally {
            updatingInputs = false;
        }
        operation.finish(serverPlayer);
        createResult();
    }

    private WorkshopOperation plan(ServerPlayer user) {
        var input = inputStacks();
        var current = selection();
        if (current.layout() == StationLayout.REPAIR) {
            var operation = removal.plan(user.serverLevel(),input.getFirst(),input.subList(PART_SLOT,input.size()));
            if (operation != null) return operation;
        } else removal.clear();
        return ToolAssembly.plan(user,input,current);
    }

    private List<ItemStack> inputStacks() {
        var base = inputSlots.getItem(BASE_SLOT);
        if (activeLayout() != StationLayout.REPAIR) {
            return List.of(base,inputSlots.getItem(PART_SLOT),inputSlots.getItem(BINDING_SLOT),inputSlots.getItem(EXTRA_SLOT));
        }
        var service = new ArrayList<ItemStack>(MODIFIER_INPUTS + 1);
        service.add(base);
        for (var slot : paymentSlots) service.add(slot.getItem());
        return service;
    }

    private ToolAssembly.Selection selection() {
        return new ToolAssembly.Selection(activeLayout(),selectedKind,forge(),warhammerMode,throwingKnifeMode,selectedSwapSlot());
    }
}
