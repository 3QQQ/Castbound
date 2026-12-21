package dev.forgebound.equipment;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.event.EventHooks;
import org.jetbrains.annotations.Nullable;

import java.util.List;

final class ToolAreaMining {
    private static final ThreadLocal<Boolean> MINING = ThreadLocal.withInitial(() -> false);
    private static final ThreadLocal<ThrownHit> THROWN = new ThreadLocal<>();

    record ThrownHit(ServerPlayer player, BlockPos pos, Direction face, Direction.Axis facing, BlockPos origin,
                     boolean submerged, boolean fins) {
        float waterMultiplier() { return submerged && !fins ? .2F : 1F; }
    }

    private ToolAreaMining() {}

    static boolean isExtraBreak() {
        return MINING.get();
    }

    @Nullable
    static ThrownHit thrown(Player player) {
        var hit = THROWN.get();
        return hit != null && hit.player() == player ? hit : null;
    }

    static boolean mineThrown(ServerPlayer player,ModularProjectile projectile,BlockHitResult hit,int ticks) {
        if (ticks<=0 || THROWN.get()!=null || !player.isAlive() || player.isSpectator() || player.hasInfiniteMaterials()) return false;
        var level = player.serverLevel();
        var tool = projectile.carriedItem();
        EquipmentTraitStats.refresh(level,tool);
        var pos = hit.getBlockPos();
        if (!ToolTreeHarvest.loaded(level,pos) || !level.mayInteract(player,pos)) return false;
        var state = level.getBlockState(pos);
        var kind = EquipmentContent.gearKind(tool);
        float hardness = state.getDestroySpeed(level,pos);
        if (state.isAir() || kind==null || !areaTarget(tool,state,kind) || hardness<0) return false;

        var inventory = player.getInventory();
        int slot = inventory.selected;
        var held = inventory.getItem(slot);
        var velocity = projectile.getDeltaMovement();
        var direction = velocity.horizontalDistanceSqr() < 1e-6 ? projectile.getDirection().getAxis()
                : Math.abs(velocity.x) > Math.abs(velocity.z) ? Direction.Axis.X : Direction.Axis.Z;
        var origin = projectile.blockPosition();
        boolean submerged = projectile.isInWater() || level.getFluidState(origin).is(FluidTags.WATER);
        inventory.setItem(slot,tool);
        THROWN.set(new ThrownHit(player,pos,hit.getDirection(),direction,origin,submerged,projectile.getWaterInertia() >= 1));
        try {
            // Keep the native break-speed and harvest hooks, using the projectile's surroundings for flight.
            return state.canHarvestBlock(level,pos,player) && progress(tool,player,pos,state)*ticks>=1
                    && player.gameMode.destroyBlock(pos);
        } finally {
            THROWN.remove();
            var replacement = inventory.getItem(slot);
            inventory.setItem(slot,held);
            if (replacement!=tool && replacement!=held && !replacement.isEmpty()) inventory.placeItemBackInInventory(replacement);
            inventory.setChanged();
        }
    }

    private static float progress(ItemStack tool,ServerPlayer player,BlockPos pos,BlockState state) {
        var level = player.serverLevel();
        var hit = thrown(player);
        if (hit == null) return state.getDestroyProgress(player,level,pos);
        float hardness = state.getDestroySpeed(level,pos);
        if (hardness == 0) return 1;
        float speed = EventHooks.getBreakSpeed(player,state,tool.getDestroySpeed(state)*hit.waterMultiplier(),pos);
        return hardness > 0 && Float.isFinite(speed) ? Math.max(0,speed) / hardness / 30F : 0;
    }

    // Tinkers' Construct 1 AOEHarvestTool uses a radius-one plane perpendicular
    // to the hit face for both hammer and excavator. Minecraft supplies the box iterator.
    static Iterable<BlockPos> plane(BlockPos center, Direction.Axis face) {
        return plane(center, face, Direction.Axis.Z, 1, 1);
    }

    static Iterable<BlockPos> interactionPlane(ItemStack tool,BlockPos center,Direction.Axis normal,Direction.Axis facing) {
        var kind = EquipmentContent.gearKind(tool);
        int base = kind != null && kind.hasAreaMining() ? 1 : 0;
        var expanded = MaterialUtilities.mining(tool);
        if (MiningModes.precision(tool,expanded)) return List.of(center);
        return plane(center,normal,facing,base + expanded.width(),base + expanded.height());
    }

    private static Iterable<BlockPos> plane(BlockPos center, Direction.Axis face, Direction.Axis forward, int width, int height) {
        var heightAxis = face == Direction.Axis.Y ? forward : Direction.Axis.Y;
        return box(center, planeRadius(Direction.Axis.X, face, heightAxis, width, height),
                planeRadius(Direction.Axis.Y, face, heightAxis, width, height),
                planeRadius(Direction.Axis.Z, face, heightAxis, width, height));
    }

    private static int planeRadius(Direction.Axis axis, Direction.Axis normal, Direction.Axis heightAxis, int width, int height) {
        if (axis == normal) return 0;
        return axis == heightAxis ? height : width;
    }

    private static Iterable<BlockPos> box(BlockPos center, int x, int y, int z) {
        return BlockPos.betweenClosed(center.offset(-x, -y, -z), center.offset(x, y, z));
    }

    static float centerProgress(ItemStack tool, ServerPlayer player, BlockPos center, BlockState state,
                                ToolKind kind, MaterialUtilities.Mining mining) {
        if (isExtraBreak() || player.getMainHandItem() != tool || MiningModes.precision(tool,mining)
                || !kind.hasAreaMining() && !mining.followFace() && !(mining.treeFell() && state.is(BlockTags.LOGS))
                || !areaTarget(tool, state, kind)) return 0;
        return progress(tool,player,center,state);
    }

    static void mineNeighbors(ItemStack tool, ServerPlayer player, BlockPos center, BlockState state, ToolKind kind,
                              MaterialUtilities.Mining mining, float centerProgress) {
        if (!canContinue(player, tool)) return;
        Direction face = kind.hasPlanarMining() || mining.followFace() ? hitFace(player, center) : null;
        var hit = thrown(player);
        var facing = hit == null ? player.getDirection().getAxis() : hit.facing();
        var tree = !player.isShiftKeyDown() && (kind == ToolKind.LUMBER_AXE || mining.treeFell())
                ? ToolTreeHarvest.findTree(player.serverLevel(), center, state.getBlock()) : null;
        int width = 1 + mining.width();
        int height = 1 + mining.height();
        Iterable<BlockPos> positions = tree != null ? tree : switch (kind) {
            case LUMBER_AXE, SCYTHE, BATTLEAXE -> box(center, width, height, width);
            case HAMMER, EXCAVATOR -> face == null ? List.of()
                    : plane(center, face.getAxis(), facing, width, height);
            default -> List.of();
        };
        float minimumProgress = tree != null || kind == ToolKind.SCYTHE ? 0 : centerProgress / 10.0F;
        var plan = new WorkshopWork.Area(player, tool, center, state);
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(plan);
        int broken = 0;
        MINING.set(true);
        try {
            for (BlockPos candidate : positions) {
                if (!canContinue(player, tool)) return;
                if (!candidate.equals(center) && plan.allows(candidate)
                        && mineOne(tool, player, candidate, kind, minimumProgress, null)) broken++;
            }
            if (mining.followFace() && face != null && canContinue(player, tool) && plan.allows(center.relative(face.getOpposite()))) {
                if (mineOne(tool, player, center.relative(face.getOpposite()), kind, centerProgress / 10.0F, state.getBlock())) broken++;
            }
        } finally {
            MINING.remove();
            plan.complete(broken);
        }
    }

    private static boolean canContinue(ServerPlayer player, ItemStack tool) {
        return player.getMainHandItem() == tool && EquipmentContent.isWorkingGear(tool);
    }

    @Nullable
    private static Direction hitFace(ServerPlayer player, BlockPos center) {
        var thrown = thrown(player);
        if (thrown!=null && thrown.pos().equals(center)) return thrown.face();
        return player.pick(player.blockInteractionRange(), 1.0F, false) instanceof BlockHitResult hit
                && hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK && center.equals(hit.getBlockPos())
                ? hit.getDirection() : null;
    }

    private static boolean mineOne(ItemStack tool, ServerPlayer player, BlockPos pos, ToolKind kind,
                                float minimumProgress, @Nullable Block sameBlock) {
        var level = player.serverLevel();
        if (!ToolTreeHarvest.loaded(level, pos) || !level.mayInteract(player, pos)) return false;
        var target = level.getBlockState(pos);
        if (!target.isAir() && (sameBlock == null || target.is(sameBlock)) && target.getDestroySpeed(level, pos) >= 0
                && areaTarget(tool, target, kind) && target.canHarvestBlock(level, pos, player)
                && (minimumProgress == 0 || progress(tool,player,pos,target) >= minimumProgress)) {
            return player.gameMode.destroyBlock(pos.immutable());
        }
        return false;
    }

    private static boolean areaTarget(ItemStack stack, BlockState state, ToolKind kind) {
        if (!EquipmentActions.canMineEffectively(stack, state)) return false;
        var tool = stack.get(net.minecraft.core.component.DataComponents.TOOL);
        // The scythe cuts wool with a blade, but only sweeps its configured plant group.
        return kind != ToolKind.SCYTHE || !ToolDefinition.hasBladeMining(tool)
                || tool.rules().stream().skip(1).anyMatch(rule -> rule.correctForDrops().orElse(false)
                && rule.blocks().contains(state.getBlock().builtInRegistryHolder()));
    }
}
