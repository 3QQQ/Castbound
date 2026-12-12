package dev.forgebound.equipment;

import dev.forgebound.material.FluidUse;
import dev.forgebound.material.TraitAction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.AbstractCandleBlock;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CampfireBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;

import java.util.Map;
import java.util.WeakHashMap;

final class EquipmentBlockEffects {
    private record Step(ServerLevel level,BlockPos pos) {}
    private static final Map<ServerPlayer,Step> STEPS = new WeakHashMap<>();

    private EquipmentBlockEffects() {}

    static void step(ServerPlayer player,ItemStack boots,boolean fire,boolean snow) {
        if ((!fire && !snow) || !player.isAlive() || player.isSpectator() || player.isPassenger()
                || !player.onGround() || player.getAbilities().flying) {
            STEPS.remove(player);
            return;
        }
        var level = player.serverLevel();
        var pos = player.blockPosition();
        var previous = STEPS.get(player);
        if (previous != null && previous.level() == level && previous.pos().equals(pos)) return;
        STEPS.put(player,new Step(level,pos));
        if (previous == null || previous.level() != level || !previous.pos().closerThan(pos,2.1)) return;
        var left = previous.pos();
        if (!level.hasChunkAt(left) || !level.isEmptyBlock(left)) return;
        var output = snow && !level.getBiome(left).is(BiomeTags.SNOW_GOLEM_MELTS)
                ? Blocks.SNOW.defaultBlockState() : fire ? BaseFireBlock.getState(level,left) : null;
        if (output != null && output.canSurvive(level,left)) change(player,boots,left,Direction.UP,output);
    }

    static boolean splash(ServerPlayer player,UseOnContext context,FluidUse.Outcome outcome) {
        var level = player.serverLevel();
        var pos = context.getClickedPos();
        var face = context.getClickedFace();
        var gear = context.getItemInHand();
        if (!allowed(player,gear,pos,face)) return false;
        var state = level.getBlockState(pos);
        if (outcome == FluidUse.Outcome.EXTINGUISH) {
            if (state.getBlock() instanceof BaseFireBlock) return change(player,gear,pos,face,Blocks.AIR.defaultBlockState());
            if (!(state.getBlock() instanceof AbstractCandleBlock || state.getBlock() instanceof CampfireBlock)
                    || !state.getValue(BlockStateProperties.LIT)) return false;
            if (!change(player,gear,pos,face,state.setValue(BlockStateProperties.LIT,false))) return false;
            if (state.getBlock() instanceof CampfireBlock) CampfireBlock.dowse(player,level,pos,state);
            level.levelEvent(1009,pos,0);
            return true;
        }
        if (outcome != FluidUse.Outcome.IGNITE) return false;
        var hit = new BlockHitResult(context.getClickLocation(),face,pos,context.isInside());
        var ignition = new UseOnContext(level,player,context.getHand(),Items.FLINT_AND_STEEL.getDefaultInstance(),hit);
        var lit = state.getToolModifiedState(ignition,ItemAbilities.FIRESTARTER_LIGHT,false);
        if (lit != null) return change(player,gear,pos,face,lit);
        var adjacent = pos.relative(face);
        if (!allowed(player,gear,adjacent,face)
                || !BaseFireBlock.canBePlacedAt(level,adjacent,context.getHorizontalDirection())) return false;
        return change(player,gear,adjacent,face,BaseFireBlock.getState(level,adjacent));
    }

    static void spreadIgnition(ServerPlayer player,UseOnContext context,BlockPos origin) {
        var gear = context.getItemInHand();
        var level = player.serverLevel();
        if (!(level.getBlockState(origin).getBlock() instanceof BaseFireBlock)) return;
        int radius = TriggeredMaterialTraits.select(player,gear,TraitAction.Trigger.EQUIPPED).stream()
                .filter(action -> action.rule().kind() == TraitAction.Kind.FIREPRIMER)
                .mapToInt(action -> (int)action.rule().equippedAmount(action.rank())).max().orElse(0);
        for (int x = -radius; x <= radius; x++) {
            for (int z = -radius; z <= radius; z++) {
                if (x == 0 && z == 0 || Math.abs(x)+Math.abs(z) > radius) continue;
                var pos = origin.offset(x,0,z);
                if (!allowed(player,gear,pos,Direction.UP) || !level.isEmptyBlock(pos)) continue;
                var fire = BaseFireBlock.getState(level,pos);
                if (fire.canSurvive(level,pos)) change(player,gear,pos,Direction.UP,fire);
            }
        }
    }

    private static boolean allowed(ServerPlayer player,ItemStack gear,BlockPos pos,Direction face) {
        var level = player.serverLevel();
        return level.hasChunkAt(pos) && level.getWorldBorder().isWithinBounds(pos)
                && level.mayInteract(player,pos) && player.mayUseItemAt(pos,face,gear);
    }

    static boolean change(ServerPlayer player,ItemStack gear,BlockPos pos,Direction face,BlockState next) {
        var level = player.serverLevel();
        if (!allowed(player,gear,pos,face)) return false;
        // The item placement hook already captures and validates a multi-block operation.
        if (level.captureBlockSnapshots) return level.setBlock(pos,next,Block.UPDATE_ALL);
        var snapshot = BlockSnapshot.create(level.dimension(),level,pos);
        if (!level.setBlock(pos,next,Block.UPDATE_ALL)) return false;
        if (EventHooks.onBlockPlace(player,snapshot,face)) {
            snapshot.restore();
            return false;
        }
        level.gameEvent(GameEvent.BLOCK_PLACE,pos,GameEvent.Context.of(player,next));
        return true;
    }
}
