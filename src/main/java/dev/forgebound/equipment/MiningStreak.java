package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.TraitAction;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Map;
import java.util.UUID;

/** Only confirmed breaks extend the chain. The world clock also expires saved chains. */
record MiningStreak(UUID owner,ResourceLocation dimension,long lastTick,int elapsed,int breaks) {
    static final int GRACE_TICKS = 60;
    private static final int MAX_ELAPSED = 72_000 * 32;
    private static final int MAX_BREAKS = 32;
    static final Codec<MiningStreak> CODEC = RecordCodecBuilder.create(fields -> fields.group(
            UUIDUtil.CODEC.fieldOf("owner").forGetter(MiningStreak::owner),
            ResourceLocation.CODEC.fieldOf("dimension").forGetter(MiningStreak::dimension),
            Codec.LONG.validate(tick -> tick < 0 ? DataResult.error(() -> "Negative mining tick") : DataResult.success(tick))
                    .fieldOf("last_tick").forGetter(MiningStreak::lastTick),
            Codec.intRange(0,MAX_ELAPSED).fieldOf("elapsed").forGetter(MiningStreak::elapsed),
            Codec.intRange(0,MAX_BREAKS).optionalFieldOf("breaks",0).forGetter(MiningStreak::breaks)
    ).apply(fields,MiningStreak::new));

    static void record(ServerPlayer player,ItemStack gear,BlockState state) {
        if (!MaterialUtilities.mining(gear).streak() || player.hasInfiniteMaterials()
                || player.getMainHandItem() != gear || !EquipmentActions.canMineEffectively(gear,state)) return;
        var type = EquipmentContent.MINING_STREAK.get();
        var previous = gear.get(type);
        long now = player.serverLevel().getGameTime();
        boolean continuing = previous != null && previous.active(player);
        int elapsed = continuing
                ? Math.clamp(previous.elapsed + (now - previous.lastTick),0,MAX_ELAPSED) : 0;
        int count = continuing ? Math.min(MAX_BREAKS,previous.breaks+1) : 1;
        var next = new MiningStreak(player.getUUID(),player.level().dimension().location(),now,elapsed,count);
        if (!next.equals(previous)) gear.set(type,next);
    }

    static double bonus(ServerPlayer player,ItemStack gear,Map<ResourceLocation,Integer> active) {
        var streak = gear.get(EquipmentContent.MINING_STREAK.get());
        if (streak == null || !streak.active(player)) return 0;
        var rules = MaterialReload.traitRules(player.server.getResourceManager());
        double total = 0;
        for (var binding : active.entrySet()) {
            var action = rules.action(binding.getKey()).orElse(null);
            if (action == null || action.kind() != TraitAction.Kind.MINING_STREAK) continue;
            int progress = action.scope().countMinedBlocks() ? streak.breaks : streak.elapsed / action.interval();
            int steps = Math.min(action.equipped().miningSteps(),progress);
            total += action.amount() * steps * Math.min(binding.getValue(),action.levelCap());
        }
        return Math.min(2,total);
    }

    private boolean active(ServerPlayer player) {
        long now = player.serverLevel().getGameTime();
        return owner.equals(player.getUUID()) && dimension.equals(player.level().dimension().location())
                && now >= lastTick && now - lastTick <= GRACE_TICKS;
    }
}
