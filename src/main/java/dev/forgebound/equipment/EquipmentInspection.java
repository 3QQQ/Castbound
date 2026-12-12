package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.MaterialTraits;
import dev.forgebound.material.TraitAction;
import dev.forgebound.processing.ProcessReadout;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** An equipment trait that exposes the player's mining calculation and an existing machine readout. */
public final class EquipmentInspection {
    private static final ResourceLocation TRAIT = EquipmentContent.id("block_inspection");

    private EquipmentInspection() {}

    public record Sample(int breakTicks, boolean harvestable, Optional<ProcessReadout> process) {
        public static final Codec<Sample> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.INT.fieldOf("break_ticks").forGetter(Sample::breakTicks),
                Codec.BOOL.fieldOf("harvestable").forGetter(Sample::harvestable),
                ProcessReadout.CODEC.optionalFieldOf("process").forGetter(Sample::process)
        ).apply(fields,Sample::new));

        public List<Component> tooltip(float tickRate) {
            var lines = new ArrayList<Component>();
            if (breakTicks > 0) {
                lines.add(Component.translatable("tooltip.forgebound.inspection.break_time",
                        EquipmentStats.number(breakTicks / (double)Math.max(1,tickRate))));
                if (!harvestable) lines.add(Component.translatable("tooltip.forgebound.inspection.harvest_tool"));
            }
            process.ifPresent(status -> lines.addAll(status.tooltip()));
            return lines;
        }
    }

    public static boolean equipped(Player player) {
        return !player.isSpectator() && (hasProbe(player,player.getMainHandItem(),false)
                || hasProbe(player,player.getOffhandItem(),false) || hasProbe(player,player.getItemBySlot(EquipmentSlot.HEAD),true));
    }

    static boolean supports(ToolKind kind) {
        return kind == ToolKind.PLATE_HELMET || !kind.isPlateArmor() && !kind.hasReserve();
    }

    static boolean enabled(MaterialTraits rules,Map<ResourceLocation,Integer> active) {
        return active.keySet().stream().anyMatch(id -> rules.action(id).map(action -> action.kind() == TraitAction.Kind.BLOCK_INSPECTION)
                .orElseGet(() -> TRAIT.equals(id)));
    }

    private static boolean hasProbe(Player player,ItemStack stack,boolean worn) {
        var kind = EquipmentContent.gearKind(stack);
        if (kind == null || (worn ? kind != ToolKind.PLATE_HELMET : kind.isPlateArmor() || kind.hasReserve())
                || !EquipmentContent.isWorkingGear(stack)) return false;
        if (player instanceof ServerPlayer server) {
            var rules = MaterialReload.traitRules(server.server.getResourceManager());
            return enabled(rules,EquipmentActions.equipmentTraits(rules,stack,EquipmentContent.traitParts(stack),false));
        }
        var summary = stack.get(EquipmentContent.EQUIPMENT_TRAITS.get());
        return summary != null && summary.inspectsBlocks();
    }

    public static Optional<Sample> inspect(ServerPlayer player,BlockPos pos) {
        var level = player.serverLevel();
        if (!level.hasChunkAt(pos) || !player.canInteractWithBlock(pos,0) || !equipped(player)) return Optional.empty();
        var state = level.getBlockState(pos);
        if (state.isAir()) return Optional.empty();
        float progress = state.getDestroyProgress(player,level,pos);
        int ticks = progress > 0 && Float.isFinite(progress) ? (int)Math.min(Integer.MAX_VALUE,Math.ceil(1D/progress)) : 0;
        boolean harvestable = !state.requiresCorrectToolForDrops() || player.hasCorrectToolForDrops(state);
        var process = level.getBlockEntity(pos) instanceof ProcessReadout.Source machine
                ? Optional.ofNullable(machine.processReadout()) : Optional.<ProcessReadout>empty();
        return ticks == 0 && process.isEmpty() ? Optional.empty() : Optional.of(new Sample(ticks,harvestable,process));
    }
}
