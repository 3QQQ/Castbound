package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.material.MaterialReload;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.common.util.BlockSnapshot;
import net.neoforged.neoforge.event.EventHooks;

import java.util.HashMap;
import java.util.Map;

public final class Chiseling {
    private Chiseling() {}

    public record Profile(Map<ResourceLocation, ResourceLocation> blocks, boolean custom) {
        public static final Codec<Profile> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.unboundedMap(ResourceLocation.CODEC, ResourceLocation.CODEC).fieldOf("blocks").forGetter(Profile::blocks),
                Codec.BOOL.optionalFieldOf("custom", false).forGetter(Profile::custom)
        ).apply(fields, Profile::new));
    }

    public static Map<Block, Block> compile(Map<ResourceLocation, Profile> profiles) {
        var defaults = new HashMap<Block, Block>();
        var custom = new HashMap<Block, Block>();
        profiles.forEach((owner, profile) -> profile.blocks().forEach((from, to) -> {
            var input = BuiltInRegistries.BLOCK.getOptional(from).orElseThrow(() -> new IllegalArgumentException("Unknown chisel input " + from));
            var output = BuiltInRegistries.BLOCK.getOptional(to).orElseThrow(() -> new IllegalArgumentException("Unknown chisel output " + to));
            if (input == output || input.defaultBlockState().hasBlockEntity() || output.defaultBlockState().hasBlockEntity()
                    || input.defaultBlockState().isAir() || output.defaultBlockState().isAir()) {
                throw new IllegalArgumentException(owner + ": invalid chiseling transformation " + from + " to " + to);
            }
            var previous = (profile.custom() ? custom : defaults).putIfAbsent(input, output);
            if (previous != null && previous != output) throw new IllegalArgumentException(owner + ": ambiguous chiseling input " + from);
        }));
        defaults.putAll(custom);
        return Map.copyOf(defaults);
    }

    static void carve(ModularToolItem item, ItemStack tool, ServerLevel level, Player player) {
        var target = player.pick(player.blockInteractionRange(), 1F, false);
        if (!(target instanceof BlockHitResult hit) || target.getType() != HitResult.Type.BLOCK) return;
        var pos = hit.getBlockPos();
        if (!level.mayInteract(player, pos) || !player.mayUseItemAt(pos, hit.getDirection(), tool)) return;
        var before = level.getBlockState(pos);
        if (before.hasBlockEntity()) return;
        var block = MaterialReload.chiselResult(level.getServer().getResourceManager(), before.getBlock());
        if (block == null || !block.defaultBlockState().canSurvive(level, pos)) return;
        if (player instanceof net.minecraft.server.level.ServerPlayer server &&
                !net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new WorkshopWork.Carve(server,tool,pos,before,block)).allowed()) return;
        var snapshot = BlockSnapshot.create(level.dimension(), level, pos);
        if (!level.setBlock(pos, block.defaultBlockState(), Block.UPDATE_ALL)) return;
        if (EventHooks.onBlockPlace(player, snapshot, hit.getDirection())) {
            snapshot.restore();
            return;
        }
        level.levelEvent(2001, pos, Block.getId(before));
        item.applyWear(tool, player, 1);
        WorkshopWork.Finish.post(player,tool,pos,WorkshopWork.Finish.Task.CARVE);
    }
}
