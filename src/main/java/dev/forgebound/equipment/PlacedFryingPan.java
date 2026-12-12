package dev.forgebound.equipment;

import dev.forgebound.processing.BlockInventoryDrops;
import com.mojang.serialization.MapCodec;
import dev.forgebound.Forgebound;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.FurnaceMenu;
import net.minecraft.world.inventory.SimpleContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

final class PlacedFryingPan extends BaseEntityBlock {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Forgebound.MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, Forgebound.MOD_ID);
    private static final Supplier<PlacedFryingPan> BLOCK = BLOCKS.register("placed_frying_pan",
            () -> new PlacedFryingPan(BlockBehaviour.Properties.of().strength(1F)));
    private static final Supplier<BlockEntityType<Pan>> TYPE = ENTITIES.register("placed_frying_pan",
            () -> BlockEntityType.Builder.of(Pan::new, BLOCK.get()).build(null));
    private static final VoxelShape SHAPE = box(1, 0, 1, 15, 3, 15);

    private PlacedFryingPan(Properties properties) { super(properties); }

    static void register(IEventBus bus) {
        BLOCKS.register(bus);
        ENTITIES.register(bus);
    }

    static InteractionResult place(UseOnContext context) {
        return PlacedEquipment.place(context, BLOCK.get().defaultBlockState());
    }

    @Override protected MapCodec<? extends BaseEntityBlock> codec() { return simpleCodec(PlacedFryingPan::new); }
    @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.MODEL; }
    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) { return SHAPE; }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new Pan(pos, state); }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide ? null : createTickerHelper(type, TYPE.get(), (world, pos, block, pan) -> pan.cook());
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (player instanceof ServerPlayer user && level.getBlockEntity(pos) instanceof Pan pan) {
            user.openMenu(new SimpleMenuProvider((id, inventory, owner) -> new FurnaceMenu(id, inventory, pan.items, pan.data),
                    Component.translatable("container.forgebound.frying_pan")));
        }
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    @Override
    protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        if (BlockInventoryDrops.onRemoval(level, state, next) && level.getBlockEntity(pos) instanceof Pan pan) {
            if (!pan.tool.isEmpty()) Containers.dropItemStack(level, pos.getX(), pos.getY(), pos.getZ(), pan.tool);
            Containers.dropContents(level, pos, pan.items);
        }
        super.onRemove(state, level, pos, next, moving);
    }

    private static final class Pan extends BlockEntity implements PlacedEquipment {
        @Override public void receive(ItemStack tool, Player placer) {
            this.tool = tool;
            setChanged();
        }

        private static final int COOK_TIME = 1000;
        private static final int FOOD = 0, FUEL = 1, OUTPUT = 2;
        private final SimpleContainer items = new SimpleContainer(3) {
            @Override public void setChanged() { super.setChanged(); Pan.this.setChanged(); }
            @Override public boolean stillValid(Player player) {
                return !isRemoved() && player.distanceToSqr(worldPosition.getCenter()) <= 64;
            }
        };
        private final SimpleContainerData data = new SimpleContainerData(4);
        private ItemStack tool = ItemStack.EMPTY;
        private ItemStack cooking = ItemStack.EMPTY;
        private ItemStack batchOutput = ItemStack.EMPTY;
        private int fuel;
        private int fuelCapacity;
        private int progress;

        Pan(BlockPos pos, BlockState state) { super(TYPE.get(), pos, state); }

        private void cook() {
            if (tool.isEmpty() || !(level instanceof ServerLevel server)) return;
            var input = items.getItem(FOOD);
            if (!ItemStack.isSameItemSameComponents(input, cooking)) {
                cooking = input.copyWithCount(1);
                progress = 0;
                batchOutput = ItemStack.EMPTY;
            }
            var output = batchOutput;
            if (output.isEmpty() && !input.isEmpty()) {
                var recipe = EquipmentSmelting.resolve(server,new SingleRecipeInput(input));
                if (recipe != null && recipe.stack().has(DataComponents.FOOD)) output = recipe.stack();
            }
            var stored = items.getItem(OUTPUT);
            boolean canCook = !output.isEmpty() && output.isItemEnabled(server.enabledFeatures())
                    && output.getCount() <= output.getMaxStackSize() && (stored.isEmpty()
                    || ItemStack.isSameItemSameComponents(stored, output)
                    && stored.getCount() + output.getCount() <= stored.getMaxStackSize());
            if (canCook && fuel == 0) light();
            if (canCook && fuel > 0) {
                if (batchOutput.isEmpty()) batchOutput = output.copy();
                if (++progress >= COOK_TIME) {
                    if (stored.isEmpty()) items.setItem(OUTPUT, output.copy());
                    else stored.grow(output.getCount());
                    input.shrink(1);
                    progress = 0;
                    batchOutput = ItemStack.EMPTY;
                }
            } else {
                progress = 0;
                batchOutput = ItemStack.EMPTY;
            }
            if (fuel > 0) fuel--;
            syncProgress();
        }

        private void light() {
            var stack = items.getItem(FUEL);
            int burn = stack.getBurnTime(RecipeType.SMELTING);
            if (burn <= 0) return;
            fuel = fuelCapacity = (int) Math.min(Integer.MAX_VALUE, (long) burn * 5 / 2);
            var remainder = stack.getCraftingRemainingItem();
            stack.shrink(1);
            if (stack.isEmpty()) items.setItem(FUEL, remainder);
            else if (!remainder.isEmpty()) Containers.dropItemStack(level, worldPosition.getX(), worldPosition.getY(), worldPosition.getZ(), remainder);
        }

        private void syncProgress() {
            int burnGauge = fuel > 0 ? Math.max(1, (int) ((long) fuel * 1000 / Math.max(1, fuelCapacity))) : 0;
            if (fuel > 0 || data.get(0) != burnGauge || data.get(2) != progress) setChanged();
            data.set(0, burnGauge);
            data.set(1, 1000);
            data.set(2, progress);
            data.set(3, COOK_TIME);
        }

        @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            tag.put("tool", tool.saveOptional(registries));
            tag.put("cooking", cooking.saveOptional(registries));
            tag.put("batch_output",batchOutput.saveOptional(registries));
            for (int index = 0; index < items.getContainerSize(); index++) tag.put("slot" + index, items.getItem(index).saveOptional(registries));
            tag.putInt("fuel", fuel);
            tag.putInt("fuel_capacity", fuelCapacity);
            tag.putInt("progress", progress);
        }

        @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            tool = ItemStack.parseOptional(registries, tag.getCompound("tool"));
            cooking = ItemStack.parseOptional(registries, tag.getCompound("cooking"));
            batchOutput = ItemStack.parseOptional(registries,tag.getCompound("batch_output"));
            for (int index = 0; index < items.getContainerSize(); index++) items.setItem(index, ItemStack.parseOptional(registries, tag.getCompound("slot" + index)));
            fuel = tag.getInt("fuel");
            fuelCapacity = tag.getInt("fuel_capacity");
            progress = tag.getInt("progress");
            syncProgress();
        }
    }
}
