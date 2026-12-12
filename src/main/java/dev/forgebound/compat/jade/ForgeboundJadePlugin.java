package dev.forgebound.compat.jade;

import dev.forgebound.equipment.EquipmentInspection;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import snownee.jade.api.BlockAccessor;
import snownee.jade.api.IBlockComponentProvider;
import snownee.jade.api.IServerDataProvider;
import snownee.jade.api.ITooltip;
import snownee.jade.api.IWailaClientRegistration;
import snownee.jade.api.IWailaCommonRegistration;
import snownee.jade.api.IWailaPlugin;
import snownee.jade.api.WailaPlugin;
import snownee.jade.api.config.IPluginConfig;

@WailaPlugin
public final class ForgeboundJadePlugin implements IWailaPlugin {
    @Override public void register(IWailaCommonRegistration registration) {
        registration.registerBlockDataProvider(Probe.INSTANCE,Block.class);
    }

    @Override public void registerClient(IWailaClientRegistration registration) {
        registration.registerBlockComponent(Probe.INSTANCE,Block.class);
    }

    enum Probe implements IBlockComponentProvider, IServerDataProvider<BlockAccessor> {
        INSTANCE;

        private static final ResourceLocation ID = ResourceLocation.fromNamespaceAndPath("forgebound","surveying");
        private static final String DATA = "ForgeboundInspection";

        @Override public ResourceLocation getUid() { return ID; }

        @Override public boolean shouldRequestData(BlockAccessor accessor) {
            return !accessor.isFakeBlock() && EquipmentInspection.equipped(accessor.getPlayer());
        }

        @Override public void appendServerData(CompoundTag data,BlockAccessor accessor) {
            if (!(accessor.getPlayer() instanceof ServerPlayer player) || accessor.isFakeBlock()
                    || accessor.getLevel() != player.serverLevel()) return;
            EquipmentInspection.inspect(player,accessor.getPosition())
                    .flatMap(sample -> EquipmentInspection.Sample.CODEC.encodeStart(NbtOps.INSTANCE,sample).result())
                    .ifPresent(encoded -> data.put(DATA,encoded));
        }

        @Override public void appendTooltip(ITooltip tooltip,BlockAccessor accessor,IPluginConfig config) {
            if (!shouldRequestData(accessor)) return;
            var data = accessor.getServerData();
            if (!data.contains(DATA) || !accessor.verifyData(data)) return;
            EquipmentInspection.Sample.CODEC.parse(NbtOps.INSTANCE,data.get(DATA)).result()
                    .ifPresent(sample -> tooltip.addAll(sample.tooltip(accessor.tickRate())));
        }
    }
}
