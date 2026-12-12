package dev.forgebound.equipment;

import dev.forgebound.material.MaterialReload;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.SweetBerryBushBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** The core upgrade and farming add-on reserve a seed before delivering the same harvest rewards. */
public final class CropHarvest {
    private static final TagKey<Block> EXCLUDED = TagKey.create(Registries.BLOCK,EquipmentContent.id("manual_harvest_only"));
    private static final TagKey<Block> INTERACTIVE = TagKey.create(Registries.BLOCK,EquipmentContent.id("harvestable_interact"));
    private static final TagKey<Block> COLUMN = TagKey.create(Registries.BLOCK,EquipmentContent.id("harvestable_stackable"));
    private static final ThreadLocal<BlockEvent.BreakEvent> PERMISSION_CHECK = new ThreadLocal<>();

    private record Plan(BlockState replanted,ItemStack seed,boolean ripe,boolean exactSeed) {}

    private CropHarvest() {}

    static boolean supports(ServerLevel level,BlockPos pos) {
        if (!level.hasChunkAt(pos)) return false;
        var state = level.getBlockState(pos);
        return plan(level,pos,state)!=null || automatic(state) && (state.is(INTERACTIVE) || state.is(COLUMN));
    }

    public static boolean isRipe(ServerLevel level,BlockPos pos) {
        if (!level.hasChunkAt(pos)) return false;
        var state = level.getBlockState(pos);
        var plan = plan(level,pos,state);
        if (plan != null) return plan.ripe();
        if (!automatic(state)) return false;
        if (state.is(INTERACTIVE)) return readyForInteraction(state);
        return state.is(COLUMN) && firstCut(level,pos,state)!=null;
    }

    public static InteractionResult harvest(ServerLevel level,ServerPlayer player,ItemStack tool,BlockPos pos) {
        if (!level.hasChunkAt(pos)) return InteractionResult.PASS;
        var state = level.getBlockState(pos);
        var plan = plan(level,pos,state);
        if (plan != null) {
            if (!plan.ripe()) return InteractionResult.PASS;
            return replant(level,player,tool,pos,state,plan.replanted(),plan.seed(),plan.exactSeed())
                    ? InteractionResult.SUCCESS : InteractionResult.FAIL;
        }
        if (!automatic(state)) return InteractionResult.PASS;
        if (state.is(INTERACTIVE)) return interact(level,player,tool,pos,state);
        if (state.is(COLUMN)) return harvestColumn(level,player,tool,pos,state);
        return InteractionResult.PASS;
    }

    @Nullable
    private static Plan plan(ServerLevel level,BlockPos pos,BlockState state) {
        var configured = MaterialReload.cropRules(level.getServer().getResourceManager()).crop(state);
        if (configured != null) return new Plan(state.setValue(configured.age(),configured.replantedAge()),
                configured.seed().getDefaultInstance(),state.getValue(configured.age())>=configured.matureAge(),false);
        if (!automatic(state) || state.is(INTERACTIVE) || state.is(COLUMN)) return null;
        if (state.is(Blocks.NETHER_WART)) return new Plan(state.setValue(NetherWartBlock.AGE,0),
                Items.NETHER_WART.getDefaultInstance(),state.getValue(NetherWartBlock.AGE)==3,true);
        if (!(state.getBlock() instanceof CropBlock crop)) return null;
        var seed = crop.getCloneItemStack(level,pos,state);
        var replanted = crop.getStateForAge(0);
        return seed.isEmpty() || replanted.getBlock()!=crop ? null : new Plan(replanted,seed,crop.isMaxAge(state),true);
    }

    private static boolean automatic(BlockState state) { return !state.is(EXCLUDED) && !state.hasBlockEntity(); }

    private static boolean readyForInteraction(BlockState state) {
        if (state.is(Blocks.SWEET_BERRY_BUSH)) return state.getValue(SweetBerryBushBlock.AGE)>=2;
        return !state.hasProperty(BlockStateProperties.BERRIES) || state.getValue(BlockStateProperties.BERRIES);
    }

    private static InteractionResult interact(ServerLevel level,ServerPlayer player,ItemStack tool,BlockPos pos,BlockState state) {
        if (!readyForInteraction(state)) return InteractionResult.PASS;
        if (!permitted(level,player,pos,state)) return InteractionResult.FAIL;
        var hit = new BlockHitResult(pos.getCenter(),Direction.UP,pos,false);
        var harvest = NativeHarvestDrops.collect(level, item -> item.blockPosition().equals(pos),
                () -> state.useWithoutItem(level, player, hit));
        if (harvest.value().consumesAction()) {
            harvest.reward(player, tool, MaterialRewardTraits.Source.CROP, drop -> Block.popResource(level, pos, drop));
            finishHarvest(player,tool);
            EquipmentContent.spendGearWear(tool,player,1);
        }
        return harvest.value();
    }

    @Nullable
    private static BlockPos firstCut(ServerLevel level,BlockPos pos,BlockState stalk) {
        if (sameStalk(stalk,level.getBlockState(pos.below()))) return pos;
        var above = pos.above();
        return sameStalk(stalk,level.getBlockState(above)) ? above : null;
    }

    private static boolean sameStalk(BlockState first,BlockState other) {
        if (first.getBlock()==other.getBlock()) return true;
        return (first.is(Blocks.KELP) || first.is(Blocks.KELP_PLANT)) && (other.is(Blocks.KELP) || other.is(Blocks.KELP_PLANT));
    }

    private static InteractionResult harvestColumn(ServerLevel level,ServerPlayer player,ItemStack tool,BlockPos pos,BlockState stalk) {
        var first = firstCut(level,pos,stalk);
        if (first == null) return InteractionResult.PASS;
        var top = first;
        while (sameStalk(stalk,level.getBlockState(top.above()))) top=top.above();
        boolean harvested = false;
        // Work from the top so a denied section never loses its support.
        for (var cell=top;cell.getY()>=first.getY();cell=cell.below()) {
            var state = level.getBlockState(cell);
            if (!EquipmentContent.isWorkingGear(tool) || !sameStalk(stalk,state) || !automatic(state)
                    || !permitted(level,player,cell,state)) break;
            var drops = new ArrayList<>(Block.getDrops(state,level,cell,level.getBlockEntity(cell),player,tool));
            if (!level.destroyBlock(cell,false,player)) break;
            releaseDrops(level,player,tool,cell,drops);
            EquipmentContent.spendGearWear(tool,player,1);
            harvested = true;
            if (player.getMainHandItem()!=tool && player.getOffhandItem()!=tool) break;
        }
        return harvested ? InteractionResult.SUCCESS : InteractionResult.FAIL;
    }

    private static boolean permitted(ServerLevel level,ServerPlayer player,BlockPos pos,BlockState state) {
        if (!level.hasChunkAt(pos) || !level.getWorldBorder().isWithinBounds(pos) || !level.mayInteract(player,pos)
                || player.blockActionRestricted(level,pos,player.gameMode.getGameModeForPlayer())
                || level.getBlockState(pos) != state) return false;
        var event = new BlockEvent.BreakEvent(level,pos,state,player);
        var previous = PERMISSION_CHECK.get();
        PERMISSION_CHECK.set(event);
        try {
            return !NeoForge.EVENT_BUS.post(event).isCanceled() && level.getBlockState(pos) == state;
        } finally {
            if (previous == null) PERMISSION_CHECK.remove();
            else PERMISSION_CHECK.set(previous);
        }
    }

    /** A crop permission check asks subscribers before changing the crop or awarding a harvest. */
    public static boolean isPermissionCheck(BlockEvent.BreakEvent event) { return PERMISSION_CHECK.get() == event; }

    public static boolean replant(ServerLevel level, ServerPlayer player, ItemStack tool, BlockPos pos,
                                  BlockState ripe, BlockState replanted, Item seedItem) {
        return replant(level,player,tool,pos,ripe,replanted,seedItem.getDefaultInstance(),false);
    }

    private static boolean replant(ServerLevel level,ServerPlayer player,ItemStack tool,BlockPos pos,
                                   BlockState ripe,BlockState replanted,ItemStack planting,boolean exactSeed) {
        if (!permitted(level,player,pos,ripe) || exactSeed && !replanted.canSurvive(level,pos)) return false;
        var drops = new ArrayList<>(Block.getDrops(ripe, level, pos, level.getBlockEntity(pos), player, tool));
        var seed = drops.stream().filter(drop -> exactSeed ? ItemStack.isSameItemSameComponents(drop,planting)
                : drop.is(planting.getItem())).findFirst().orElse(ItemStack.EMPTY);
        if (seed.isEmpty()) {
            int slot = player.getInventory().findSlotMatchingItem(planting);
            if (slot >= 0) seed = player.getInventory().getItem(slot);
        }
        if (seed.isEmpty() || !level.setBlock(pos, replanted, Block.UPDATE_ALL)) return false;
        seed.shrink(1);
        releaseDrops(level,player,tool,pos,drops);
        level.levelEvent(2001,pos,Block.getId(ripe));
        EquipmentContent.spendGearWear(tool,player,1);
        return true;
    }

    private static void releaseDrops(ServerLevel level,ServerPlayer player,ItemStack tool,BlockPos pos,List<ItemStack> drops) {
        MaterialRewardTraits.gathered(player,tool,drops,MaterialRewardTraits.Source.CROP);
        finishHarvest(player,tool);
        drops.forEach(drop -> Block.popResource(level,pos,drop));
    }

    private static void finishHarvest(ServerPlayer player,ItemStack tool) {
        if (player.hasInfiniteMaterials()) return;
        ToolHarvestModifiers.advanceLuck(tool,player,true,false);
        MagneticEffect.activate(player,tool);
    }
}
