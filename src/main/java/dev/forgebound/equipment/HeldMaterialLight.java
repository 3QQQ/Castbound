package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

/** A replaceable vanilla light source shared by everyone holding luminous equipment in the same cell. */
@EventBusSubscriber(modid = Forgebound.MOD_ID)
public final class HeldMaterialLight extends LightBlock {
    private static final BooleanProperty CAVE = BooleanProperty.create("cave");
    private static final Map<ServerLevel, Map<BlockPos,Integer>> ACTIVE = new WeakHashMap<>();
    private static final net.minecraft.resources.ResourceLocation LUMINOUS = EquipmentContent.id("luminous");

    HeldMaterialLight() {
        super(Properties.ofFullCopy(Blocks.LIGHT).replaceable().noLootTable());
        registerDefaultState(defaultBlockState().setValue(CAVE, false));
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(CAVE);
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return Shapes.empty();
    }

    @SubscribeEvent public static void follow(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level) || level.getGameTime() % 4 != 0) return;
        if (level.players().isEmpty() && !ACTIVE.containsKey(level)) return;
        var wanted = new HashMap<BlockPos,Integer>();
        for (var player : level.players()) {
            if (!player.isAlive() || player.isSpectator()) continue;
            int light = brightness(player);
            if (light <= 0) continue;
            var pos = anchor(level, player);
            if (pos != null) wanted.merge(pos, light, Math::max);
        }
        var previous = ACTIVE.get(level);
        if (previous != null) {
            for (var pos : previous.keySet()) {
                if (!wanted.containsKey(pos) && level.hasChunkAt(pos)) restore(level, pos, level.getBlockState(pos));
            }
        }
        if (wanted.isEmpty()) { ACTIVE.remove(level); return; }
        ACTIVE.put(level, wanted);
        wanted.forEach((pos, light) -> {
            var original = level.getBlockState(pos);
            var state = original;
            var block = EquipmentContent.HELD_LIGHT.get();
            if (!state.is(block)) {
                state = block.defaultBlockState().setValue(CAVE, state.is(Blocks.CAVE_AIR))
                        .setValue(WATERLOGGED, state.is(Blocks.WATER));
            }
            var next = state.setValue(LEVEL, light);
            if (original != next) level.setBlock(pos, next, Block.UPDATE_CLIENTS);
        });
    }

    private static int brightness(ServerPlayer player) {
        double strength = Math.max(StockTraits.effect(player, player.getMainHandItem(), LUMINOUS, "held_light"),
                StockTraits.effect(player, player.getOffhandItem(), LUMINOUS, "held_light"));
        strength = Math.max(strength, Math.max(EquippedMaterialTraits.heldLight(player,player.getMainHandItem()),
                EquippedMaterialTraits.heldLight(player,player.getOffhandItem())));
        strength = Math.max(strength, EquippedMaterialTraits.heldLight(player,
                player.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD)));
        return lightLevel(strength);
    }

    static int lightLevel(double strength) {
        return Math.clamp(Math.round(strength), 0, 15);
    }

    @org.jetbrains.annotations.Nullable
    private static BlockPos anchor(ServerLevel level, ServerPlayer player) {
        var eyes = BlockPos.containing(player.getEyePosition());
        if (available(level, eyes)) return eyes;
        if (available(level, player.blockPosition())) return player.blockPosition();
        for (var side : Direction.values()) {
            var next = eyes.relative(side);
            if (available(level, next)) return next;
        }
        return null;
    }

    private static boolean available(ServerLevel level, BlockPos pos) {
        if (level.isOutsideBuildHeight(pos) || !level.hasChunkAt(pos)) return false;
        var state = level.getBlockState(pos);
        return state.is(Blocks.AIR) || state.is(Blocks.CAVE_AIR) || state.is(EquipmentContent.HELD_LIGHT.get())
                || state.is(Blocks.WATER) && state.getFluidState().isSource();
    }

    @Override protected void onPlace(BlockState state, net.minecraft.world.level.Level level, BlockPos pos, BlockState old, boolean moved) {
        super.onPlace(state, level, pos, old, moved);
        if (!level.isClientSide) level.scheduleTick(pos, this, 20);
    }

    @Override protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (ACTIVE.getOrDefault(level, Map.of()).containsKey(pos)) level.scheduleTick(pos, this, 20);
        else restore(level, pos, state);
    }

    private static void restore(ServerLevel level, BlockPos pos, BlockState state) {
        if (!state.is(EquipmentContent.HELD_LIGHT.get())) return;
        var original = state.getValue(WATERLOGGED) ? Blocks.WATER : state.getValue(CAVE) ? Blocks.CAVE_AIR : Blocks.AIR;
        level.setBlock(pos, original.defaultBlockState(), Block.UPDATE_ALL);
    }
}
