package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.Forgebound;
import dev.forgebound.material.TraitAction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;

@EventBusSubscriber(modid = Forgebound.MOD_ID)
final class BlastMining {
    record Profile(double hardnessRate,double blend,double loss) {
        static final Profile NONE = new Profile(0,0,0);
        static final Codec<Profile> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.doubleRange(0,4).fieldOf("hardness_rate").forGetter(Profile::hardnessRate),
                Codec.doubleRange(0,1).fieldOf("blend").forGetter(Profile::blend),
                Codec.doubleRange(0,1).fieldOf("loss").forGetter(Profile::loss)
        ).apply(fields,Profile::new));

        Profile with(TraitAction action,int level) {
            int rank = Math.min(level,action.levelCap());
            double rate = Math.min(4,action.amount()*rank);
            double weight = rank/(double)action.levelCap();
            return rate*weight > hardnessRate*blend
                    ? new Profile(rate,weight,Math.min(1,action.chance()*rank)) : this;
        }
    }

    private BlastMining() {}

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void speed(PlayerEvent.BreakSpeed event) {
        var player = event.getEntity();
        var gear = player.getMainHandItem();
        var blast = MaterialUtilities.mining(gear).blast();
        if (blast.blend()==0 || event.getNewSpeed()<=0 || !Float.isFinite(event.getNewSpeed())
                || event.getState().hasBlockEntity() || event.getPosition().isEmpty()) return;
        float hardness = event.getState().getDestroySpeed(player.level(),event.getPosition().orElseThrow());
        if (hardness<=0 || !Float.isFinite(hardness)) return;

        float normal = Math.max(.1F,gear.getDestroySpeed(event.getState()));
        double environment = event.getNewSpeed()/normal;
        double target = ratedSpeed(gear,event.getState(),normal)*hardness*blast.hardnessRate()*environment;
        event.setNewSpeed((float)Math.clamp(event.getNewSpeed()*(1-blast.blend()) + target*blast.blend(),0,1_000_000));
    }

    private static float ratedSpeed(ItemStack gear,BlockState state,float normal) {
        if (gear.isCorrectToolForDrops(state)) return normal;
        var tool = gear.get(DataComponents.TOOL);
        if (tool == null) return normal;
        float highest = normal;
        for (var rule : tool.rules()) {
            if (rule.correctForDrops().orElse(false) && rule.speed().isPresent()) highest = Math.max(highest,rule.speed().get());
        }
        return Math.max(normal,ClassicWearTraits.miningSpeed(gear,highest));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void drops(BlockDropsEvent event) {
        if (!(event.getBreaker() instanceof ServerPlayer player) || player.hasInfiniteMaterials()
                || event.getBlockEntity()!=null || event.getState().hasBlockEntity()) return;
        var blast = MaterialUtilities.mining(event.getTool()).blast();
        if (blast.blend()==0) return;
        if (blast.loss()>=1) event.getDrops().clear();
        else if (blast.loss()>0) event.getDrops().removeIf(drop -> player.getRandom().nextDouble() < blast.loss());
    }

    static void acceptedDrops(BlockDropsEvent event) {
        if (!(event.getBreaker() instanceof ServerPlayer player) || player.hasInfiniteMaterials()
                || event.getBlockEntity()!=null || event.getState().hasBlockEntity() || ToolAreaMining.isExtraBreak()
                || MaterialUtilities.mining(event.getTool()).blast().blend()==0) return;
        var hit = event.getPos().getCenter();
        event.getLevel().sendParticles(ParticleTypes.POOF,hit.x,hit.y,hit.z,3,.12,.12,.12,.02);
    }
}
