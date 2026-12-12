package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelLayerLocation;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.model.geom.PartPose;
import net.minecraft.client.model.geom.builders.CubeDeformation;
import net.minecraft.client.model.geom.builders.CubeListBuilder;
import net.minecraft.client.model.geom.builders.LayerDefinition;
import net.minecraft.client.model.geom.builders.PartDefinition;
import net.minecraft.client.renderer.item.ItemProperties;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.util.FastColor;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.DyedItemColor;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.lifecycle.FMLClientSetupEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterClientReloadListenersEvent;
import net.neoforged.neoforge.client.extensions.common.IClientItemExtensions;
import net.neoforged.neoforge.client.extensions.common.RegisterClientExtensionsEvent;

@EventBusSubscriber(modid = Forgebound.MOD_ID, value = Dist.CLIENT)
public final class DefenseClient {
    private static final ModelLayerLocation WINGS = new ModelLayerLocation(EquipmentContent.id("travel_wings"), "main");
    private static WingsModel wings;

    private DefenseClient() {}

    public static int shieldHandleColor(ItemStack stack) {
        var wood = EquipmentDecorations.shieldFinish(stack);
        int dye = DyedItemColor.getOrDefault(stack,-1);
        return wood == null ? dye : FastColor.ARGB32.multiply(LinkedEquipmentSprites.shieldFinishColor(wood),dye);
    }

    @SubscribeEvent
    public static void registerArmorSprites(RegisterClientReloadListenersEvent event) {
        ModularArmorItem.linkedSprite = LinkedEquipmentSprites::wearable;
        event.registerReloadListener((net.minecraft.server.packs.resources.ResourceManagerReloadListener) manager -> {
            LinkedEquipmentSprites.clearWearableCache();
            ModularArmorItem.loadSprites(manager);
        });
    }

    @SubscribeEvent
    public static void setup(FMLClientSetupEvent event) {
        event.enqueueWork(() -> {
            ItemProperties.register(EquipmentContent.CREATIVE_SLOT.get(),EquipmentContent.id("creative_slot_kind"),
                    (stack,level,holder,seed) -> CreativeSlotItem.kind(stack).ordinal());
            CreativeSlotNetwork.creativeInventoryOpen = player -> Minecraft.getInstance().player == player
                    && Minecraft.getInstance().screen instanceof CreativeModeInventoryScreen screen && screen.isInventoryOpen();
            ItemProperties.register(EquipmentContent.CREATIVE_SLOT.get(),EquipmentContent.id("creative_slot_kind"),
                    (stack,level,holder,seed) -> CreativeSlotItem.kind(stack).ordinal());
            for (var shield : new String[]{"data_plate_shield", "data_travelers_shield"}) {
                ItemProperties.register(item(shield), EquipmentContent.id("blocking"), (stack, level, holder, seed) ->
                        holder != null && holder.getUseItem() == stack && !PickaxeCondition.get(stack).broken() ? 1F : 0F);
            }
        });
    }

    @SubscribeEvent
    public static void registerLayer(EntityRenderersEvent.RegisterLayerDefinitions event) {
        event.registerLayerDefinition(WINGS, WingsModel::layer);
    }

    @SubscribeEvent
    public static void bakeLayer(EntityRenderersEvent.AddLayers event) {
        wings = new WingsModel(event.getEntityModels().bakeLayer(WINGS));
    }

    @SubscribeEvent
    public static void registerItems(RegisterClientExtensionsEvent event) {
        event.registerItem(new IClientItemExtensions() {
            @Override
            public HumanoidModel<?> getHumanoidArmorModel(LivingEntity wearer, ItemStack item,
                                                          EquipmentSlot slot, HumanoidModel<?> original) {
                if (wings == null) return original;
                wings.pose(wearer);
                return wings;
            }
        }, item("travel_wings"));
    }

    private static Item item(String name) {
        return BuiltInRegistries.ITEM.get(EquipmentContent.id(name));
    }

    // Cuboids and texture coordinates from Tinkers' Construct 1 WingModel.
    private static final class WingsModel extends HumanoidModel<LivingEntity> {
        private final ModelPart rightWing;
        private final ModelPart leftWing;

        private WingsModel(ModelPart root) {
            super(root);
            rightWing = body.getChild("right_wing");
            leftWing = body.getChild("left_wing");
        }

        static LayerDefinition layer() {
            var mesh = HumanoidModel.createMesh(new CubeDeformation(0.25F), 0);
            var root = mesh.getRoot();
            for (var name : new String[]{"head", "hat", "left_arm", "right_arm", "left_leg", "right_leg"}) {
                root.addOrReplaceChild(name, CubeListBuilder.create(), PartPose.ZERO);
            }
            var body = root.getChild("body");
            side(body, "right_wing", false);
            side(body, "left_wing", true);
            return LayerDefinition.create(mesh, 64, 32);
        }

        private static void side(PartDefinition body, String name, boolean left) {
            int direction = left ? 1 : -1;
            float sixthTurn = Mth.PI / 6F;
            var wing = body.addOrReplaceChild(name, CubeListBuilder.create().texOffs(left ? 42 : 0, 9)
                    .addBox(-0.5F, -1, 0, 1, 2, 10), PartPose.offsetAndRotation(direction, 1, 0, sixthTurn, direction * sixthTurn, 0));
            float[] pivotY = {-1, 0, 0.3F, 0.3F, 0.1F};
            float[] pivotZ = {10, 7.8F, 6.3F, 5.1F, 4F};
            for (int feather = 0; feather < pivotZ.length; feather++) {
                int u = left ? 58 - feather * 6 : feather * 6;
                int height = feather < 3 ? 9 : 11 - feather;
                wing.addOrReplaceChild("feather" + feather, CubeListBuilder.create().texOffs(u, 21)
                        .addBox(0, 0, feather == 0 ? -2 : -1, 1, height, 2),
                        PartPose.offsetAndRotation(-0.502F - feather * 0.002F, pivotY[feather], pivotZ[feather],
                                (3 - feather) * Mth.PI / 18F, 0, 0));
            }
        }

        void pose(LivingEntity wearer) {
            float angle = Mth.sin(wearer.tickCount / 17F);
            float spread = wearer.isInWater() ? 0.8F : 0.6F;
            float tilt = Mth.PI / 6F + angle / 15F + (wearer.isShiftKeyDown() ? 0.4F : 0);
            rightWing.xRot = leftWing.xRot = tilt;
            rightWing.yRot = angle / 15F - spread;
            leftWing.yRot = -rightWing.yRot;
            rightWing.zRot = angle / 15F - 0.3F;
            leftWing.zRot = -rightWing.zRot;
        }
    }
}
