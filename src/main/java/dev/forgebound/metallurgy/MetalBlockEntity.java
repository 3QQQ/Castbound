package dev.forgebound.metallurgy;

import dev.forgebound.StatefulBlockDrops;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;

import java.util.List;

abstract class MetalBlockEntity extends BlockEntity {
    MetalBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    abstract boolean hasContents();

    static int liquidSignal(int amount, int capacity) {
        return capacity > 0 ? (int) (15L * Math.min(amount, capacity) / capacity) : 0;
    }

    static List<ItemStack> preserveContents(List<ItemStack> drops, Block block, LootParams.Builder builder) {
        var entity = builder.getOptionalParameter(LootContextParams.BLOCK_ENTITY);
        if (entity instanceof MetalBlockEntity metal && metal.hasContents()) {
            var tag = metal.saveWithId(builder.getLevel().registryAccess());
            return StatefulBlockDrops.preserveOne(drops, block.asItem(),
                    stack -> stack.set(DataComponents.BLOCK_ENTITY_DATA, CustomData.of(tag)));
        }
        return drops;
    }

    final void contentsChanged() {
        setChanged();
        if (level != null && !level.isClientSide) {
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    @Override
    public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
        return saveWithoutMetadata(registries);
    }

    @Override
    public ClientboundBlockEntityDataPacket getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }
}
