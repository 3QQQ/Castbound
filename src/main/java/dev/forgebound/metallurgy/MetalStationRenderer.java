package dev.forgebound.metallurgy;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.renderer.blockentity.BlockEntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;
import net.neoforged.neoforge.fluids.FluidStack;

final class MetalStationRenderer implements BlockEntityRenderer<MetalBlockEntity> {
    MetalStationRenderer(BlockEntityRendererProvider.Context context) {}

    @Override
    public void render(MetalBlockEntity station, float partialTick, PoseStack pose, MultiBufferSource buffers,
                       int light, int overlay) {
        if (station instanceof FoundryController controller) {
            renderChamber(controller.getBlockPos(), controller.chamberBounds(), controller.tank,
                    controller.cellCapacity(), pose, buffers, light);
        } else if (station instanceof CastingChannelBlockEntity channel) {
            renderChannel(channel, pose, buffers, light);
        } else if (station instanceof CastingBlockEntity casting) {
            boolean basin = station.getBlockState().is(MetallurgyContent.BASIN.get());
            float base = basin ? 0.2505F : 0.938F;
            float depth = basin ? 0.749F : 0.06F;
            renderFluid(casting.poured(), pose, buffers, basin ? 0.126F : 0.063F, base,
                    base + depth * casting.fillProgress(), light);
            var item = casting.visibleItem();
            if (!item.isEmpty()) {
                pose.pushPose();
                pose.translate(0.5F, basin ? 0.45F : 0.96F, 0.5F);
                pose.mulPose(Axis.XP.rotationDegrees(90F));
                pose.scale(0.5F, 0.5F, 0.5F);
                Minecraft.getInstance().getItemRenderer().renderStatic(item, ItemDisplayContext.FIXED, light,
                        OverlayTexture.NO_OVERLAY, pose, buffers, station.getLevel(), station.getBlockPos().hashCode());
                pose.popPose();
            }
        } else {
            var tank = station instanceof MelterBlockEntity melter ? melter.tank : ((MetalTankBlockEntity) station).tank;
            renderFluid(tank.getFluid(), pose, buffers, 0.126F, 0.125F,
                    0.125F + (float) tank.getFluidAmount() / tank.getCapacity() * 0.749F, light);
        }
    }

    @Override
    public AABB getRenderBoundingBox(MetalBlockEntity station) {
        var bounds = chamberBounds(station);
        if (bounds.length == 6) return new AABB(bounds[0], bounds[4], bounds[2], bounds[1] + 1, bounds[5] + 1, bounds[3] + 1);
        return BlockEntityRenderer.super.getRenderBoundingBox(station);
    }

    private static int[] chamberBounds(MetalBlockEntity station) {
        return station instanceof FoundryController controller ? controller.chamberBounds() : new int[0];
    }

    private static void renderChamber(BlockPos origin, int[] bounds, SmelteryTank tank, int cellCapacity,
                                      PoseStack pose, MultiBufferSource buffers, int light) {
        if (bounds.length != 6 || tank.isEmpty() || tank.getTankCapacity(0) == 0) return;
        var top = tank.getFluidInTank(tank.getTanks() - 1);
        var extensions = IClientFluidTypeExtensions.of(top.getFluid());
        var texture = extensions.getStillTexture(top);
        if (texture == null) return;
        var sprite = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(texture);
        var vertices = buffers.getBuffer(RenderType.entityTranslucent(InventoryMenu.BLOCK_ATLAS));
        int footprint = (bounds[1] - bounds[0] + 1) * (bounds[3] - bounds[2] + 1);
        float height = Math.clamp((float) tank.volume() / (footprint * cellCapacity),
                0.001F, bounds[5] - bounds[4] + 0.999F);
        float y = bounds[4] - origin.getY() + height;
        int tint = extensions.getTintColor(top);
        for (int x = bounds[0]; x <= bounds[1]; x++) {
            for (int z = bounds[2]; z <= bounds[3]; z++) {
                float drawX = x - origin.getX(), drawZ = z - origin.getZ();
                face(vertices, pose.last(), sprite, tint, light, 0, 1, 0, drawX, y, drawZ,
                        drawX, y, drawZ + 1, drawX + 1, y, drawZ + 1, drawX + 1, y, drawZ);
            }
        }
    }

    private static void renderFluid(FluidStack fluid, PoseStack pose, MultiBufferSource buffers, float inset,
                                    float bottom, float top, int light) {
        renderFluid(fluid, pose, buffers, inset, inset, 1 - inset, 1 - inset, bottom, top, light);
    }

    private static void renderChannel(CastingChannelBlockEntity channel, PoseStack pose, MultiBufferSource buffers, int light) {
        var state = channel.getBlockState();
        var center = channel.fluid(null);
        float y = 0.5005F;
        renderFluid(center.getFluid(), pose, buffers, 0.376F, 0.376F, 0.624F, 0.624F,
                CastingChannelBlock.connected(state, Direction.DOWN) ? 0.126F : 0.5F,
                y + 0.124F * center.getFluidAmount() / center.getCapacity(), light);
        for (var side : CastingChannelBlockEntity.LATERAL) {
            if (!CastingChannelBlock.connected(state, side)) continue;
            var arm = channel.fluid(side);
            float top = y + 0.124F * arm.getFluidAmount() / arm.getCapacity();
            switch (side) {
                case NORTH -> renderFluid(arm.getFluid(), pose, buffers, 0.376F, 0, 0.624F, 0.376F, 0.5F, top, light);
                case SOUTH -> renderFluid(arm.getFluid(), pose, buffers, 0.376F, 0.624F, 0.624F, 1, 0.5F, top, light);
                case WEST -> renderFluid(arm.getFluid(), pose, buffers, 0, 0.376F, 0.376F, 0.624F, 0.5F, top, light);
                case EAST -> renderFluid(arm.getFluid(), pose, buffers, 0.624F, 0.376F, 1, 0.624F, 0.5F, top, light);
                default -> {}
            }
        }
    }

    private static void renderFluid(FluidStack fluid, PoseStack pose, MultiBufferSource buffers, float minX, float minZ,
                                    float maxX, float maxZ, float bottom, float top, int light) {
        if (fluid.isEmpty()) return;
        var extensions = IClientFluidTypeExtensions.of(fluid.getFluid());
        var texture = extensions.getStillTexture(fluid);
        if (texture == null) return;
        var sprite = Minecraft.getInstance().getTextureAtlas(InventoryMenu.BLOCK_ATLAS).apply(texture);
        var vertices = buffers.getBuffer(RenderType.entityTranslucent(InventoryMenu.BLOCK_ATLAS));
        var matrix = pose.last();
        int tint = extensions.getTintColor(fluid);
        face(vertices, matrix, sprite, tint, light, 0, 1, 0,
                minX, top, minZ, minX, top, maxZ, maxX, top, maxZ, maxX, top, minZ);
        face(vertices, matrix, sprite, tint, light, 0, 0, -1,
                minX, bottom, minZ, minX, top, minZ, maxX, top, minZ, maxX, bottom, minZ);
        face(vertices, matrix, sprite, tint, light, 0, 0, 1,
                maxX, bottom, maxZ, maxX, top, maxZ, minX, top, maxZ, minX, bottom, maxZ);
        face(vertices, matrix, sprite, tint, light, -1, 0, 0,
                minX, bottom, maxZ, minX, top, maxZ, minX, top, minZ, minX, bottom, minZ);
        face(vertices, matrix, sprite, tint, light, 1, 0, 0,
                maxX, bottom, minZ, maxX, top, minZ, maxX, top, maxZ, maxX, bottom, maxZ);
    }

    private static void face(VertexConsumer out, PoseStack.Pose pose, TextureAtlasSprite sprite, int tint, int light,
                             float nx, float ny, float nz, float... positions) {
        for (int i = 0; i < 4; i++) {
            int p = i * 3;
            out.addVertex(pose, positions[p], positions[p + 1], positions[p + 2]).setColor(tint)
                    .setUv(i < 2 ? sprite.getU0() : sprite.getU1(), i == 0 || i == 3 ? sprite.getV1() : sprite.getV0())
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(light).setNormal(pose, nx, ny, nz);
        }
    }
}
