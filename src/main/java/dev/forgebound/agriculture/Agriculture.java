package dev.forgebound.agriculture;

import java.util.List;
import dev.forgebound.equipment.WorkshopWork;
import net.neoforged.neoforge.common.NeoForge;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.CropHarvest;
import dev.forgebound.equipment.ResolvedBlockUseEvent;
import dev.forgebound.equipment.ToolInteractionEffects;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.registries.DeferredRegister;

@EventBusSubscriber(modid = dev.forgebound.Forgebound.MOD_ID)
public final class Agriculture {
    static final String ID = "forgebound_agriculture";
    private static final int FIELD_RADIUS_UNLOCK = 4;
    private static final ResourceLocation HOE = id("field_hoe");
    private static final ResourceLocation SICKLE = id("harvest_sickle");
    private static final DeferredRegister.DataComponents COMPONENTS = DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, ID);
    private static final Supplier<DataComponentType<Integer>> PRACTICE = COMPONENTS.registerComponentType("crop_practice",
            builder -> builder.persistent(com.mojang.serialization.Codec.intRange(0, FIELD_RADIUS_UNLOCK))
                    .networkSynchronized(ByteBufCodecs.VAR_INT));

    private Agriculture() {}

    public static void register(IEventBus bus) {
        ForgeboundApi.requireCompatible(1, 3);
        ForgeboundApi.registerWorkshopContent(ID, 80);
        ForgeboundApi.registerEquipmentInformation(id("information"), Agriculture::information, Agriculture::reference);
        ToolInteractionEffects.registerFieldTool(HOE);
        ToolInteractionEffects.registerFieldTool(SICKLE);
        COMPONENTS.register(bus);
        ForgeboundApi.registerPartSprite(id("field_hoe_head"), ResourceLocation.withDefaultNamespace("item/iron_hoe"));
        ForgeboundApi.registerPartSprite(id("harvest_sickle_head"),
                ResourceLocation.fromNamespaceAndPath("forgebound", "item/parts/copper_scythe_head"));
    }

    static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(ID, path); }

    // Our field tools reserve seed stock and carry equipment rewards. Handle their crop action before general right-click harvesting.
    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void harvest(ResolvedBlockUseEvent use) {
        var event = use.interaction();
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer player) || event.getHand() != InteractionHand.MAIN_HAND
                || player.isSpectator() || event.getUseItem() == TriState.FALSE || event.getUseBlock() == TriState.FALSE
                || !EquipmentContent.isWorkingGear(event.getItemStack())) return;
        var stack = event.getItemStack();
        if (!ToolInteractionEffects.permitsUse(stack, player, event.getHand())) return;
        var tool = EquipmentContent.gearDefinition(stack);
        if (!HOE.equals(tool) && !SICKLE.equals(tool)) return;
        var level = player.serverLevel();
        BlockPos center = event.getPos();
        if (!CropHarvest.isRipe(level,center)) return;
        int practice = stack.getOrDefault(PRACTICE.get(), 0);
        boolean area = practice >= FIELD_RADIUS_UNLOCK && player.isShiftKeyDown();
        var plan = NeoForge.EVENT_BUS.post(new WorkshopWork.Field(player, stack, center, trained(stack), area));
        var result = CropHarvest.harvest(level,player,stack,center);
        if (result == InteractionResult.PASS) return;
        if (result != InteractionResult.SUCCESS) {
            event.setCancellationResult(InteractionResult.FAIL);
            event.setCanceled(true);
            return;
        }
        int harvested = 1;
        if (area) {
            // Keep the hoe along the row the player is facing. Every extra crop uses
            // the core's own reach, permission, seed reservation and wear checks.
            var direction = plan.direction();
            Iterable<BlockPos> cells = SICKLE.equals(tool)
                    ? BlockPos.betweenClosed(center.offset(-1,0,-1), center.offset(1,0,1))
                    : List.of(center.relative(direction.getOpposite()), center.relative(direction));
            harvested += ToolInteractionEffects.harvestNeighbors(player, stack, event, cells, plan::allows);
        }
        int next = Math.min(FIELD_RADIUS_UNLOCK, practice + harvested);
        if (!stack.isEmpty() && practice != next) {
            stack.set(PRACTICE.get(), next);
            if (next == FIELD_RADIUS_UNLOCK)
                player.displayClientMessage(Component.translatable(ID + ".unlocked", areaName(tool)), true);
        }
        plan.complete(harvested);
        if (area) player.displayClientMessage(Component.translatable(ID + ".collected", harvested), true);
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }

    public static boolean trained(ItemStack stack) {
        return stack.getOrDefault(PRACTICE.get(), 0) >= FIELD_RADIUS_UNLOCK;
    }

    private static List<Component> information(ItemStack stack) {
        var gear = EquipmentContent.gearDefinition(stack);
        var lines = new java.util.ArrayList<>(reference(gear));
        if (SICKLE.equals(gear) || HOE.equals(gear)) {
            lines.add(Component.translatable(ID + ".practice", stack.getOrDefault(PRACTICE.get(), 0), FIELD_RADIUS_UNLOCK, areaName(gear)));
        }
        return lines;
    }

    private static Component areaName(ResourceLocation gear) {
        return Component.translatable(ID + (HOE.equals(gear) ? ".row" : ".square"));
    }

    private static List<Component> reference(ResourceLocation gear) {
        return HOE.equals(gear) || SICKLE.equals(gear) ? List.of(Component.translatable(ID + ".harvest")) : List.of();
    }
}
