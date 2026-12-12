package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.material.MaterialTraits;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.BucketPickup;
import net.minecraft.world.level.block.LiquidBlockContainer;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.FluidType;
import net.neoforged.neoforge.fluids.FluidUtil;
import net.neoforged.neoforge.fluids.SimpleFluidContent;
import net.neoforged.neoforge.fluids.capability.IFluidHandlerItem;
import net.neoforged.neoforge.fluids.capability.templates.FluidHandlerItemStack;
import net.neoforged.neoforge.server.ServerLifecycleHooks;
import org.jetbrains.annotations.Nullable;

import java.util.List;
import java.util.Map;

/** An equipment tank uses NeoForge's normal item fluid handler and bucket operations. */
final class EquipmentTank {
    static final int MAX_CAPACITY = 128000;
    private static final int BUCKET = FluidType.BUCKET_VOLUME;

    record Profile(int capacity,boolean bucketing) {
        static final Profile NONE = new Profile(0,false);
        static final Codec<Profile> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.intRange(0,MAX_CAPACITY).optionalFieldOf("capacity",0).forGetter(Profile::capacity),
                Codec.BOOL.optionalFieldOf("bucketing",false).forGetter(Profile::bucketing)
        ).apply(fields,Profile::new));
    }

    private EquipmentTank() {}

    static boolean refresh(ItemStack gear,MaterialTraits rules,List<ForgeboundApi.Part> parts,Map<ResourceLocation,Integer> active) {
        int capacity = 0;
        boolean canBucket = false;
        for (var entry : active.entrySet()) {
            var action = rules.action(entry.getKey()).orElse(null);
            if (action == null) continue;
            switch (action.kind()) {
                case FLUID_CAPACITY -> {
                    var fitted = EquipmentActions.actionStat(rules,gear,parts,entry.getKey(),action.reserve().capacityStat());
                    capacity = Math.min(MAX_CAPACITY,capacity+action.fluidCapacity(entry.getValue(),fitted));
                }
                case BUCKETING -> canBucket = true;
                default -> {}
            }
        }
        var next = new Profile(capacity,canBucket);
        if (next.equals(profile(gear))) return false;
        if (next.equals(Profile.NONE)) gear.remove(EquipmentContent.TANK_PROFILE.get());
        else gear.set(EquipmentContent.TANK_PROFILE.get(),next);
        return true;
    }

    private static Profile profile(ItemStack tool) { return tool.getOrDefault(EquipmentContent.TANK_PROFILE.get(),Profile.NONE); }

    static boolean bucketing(ItemStack tool) { return profile(tool).bucketing() && EquipmentContent.isWorkingGear(tool); }

    private static FluidStack stored(ItemStack gear) {
        return gear.getOrDefault(EquipmentContent.TANK_FLUID.get(),SimpleFluidContent.EMPTY).copy();
    }

    static boolean hasFluid(ItemStack gear) {
        return !gear.getOrDefault(EquipmentContent.TANK_FLUID.get(),SimpleFluidContent.EMPTY).isEmpty();
    }

    static boolean returnReserved(ItemStack gear,FluidStack dose,int paidLimit,IFluidHandlerItem.FluidAction action) {
        if (gear.getCount() != 1 || dose.isEmpty()) return false;
        var current = stored(gear);
        if (!current.isEmpty() && !FluidStack.isSameFluidSameComponents(current,dose)) return false;
        long amount = (long)current.getAmount() + dose.getAmount();
        // A return restores an earlier withdrawal, including liquid from a larger tank profile.
        if (amount > Math.max(liveProfile(gear).capacity(),paidLimit)) return false;
        if (action.execute()) gear.set(EquipmentContent.TANK_FLUID.get(),SimpleFluidContent.copyOf(dose.copyWithAmount((int)amount)));
        return true;
    }

    @Nullable
    static IFluidHandlerItem handler(ItemStack gear) {
        int capacity = liveProfile(gear).capacity();
        return gear.getCount() != 1 || capacity == 0 && stored(gear).isEmpty() ? null : new TankAccess(gear,capacity);
    }

    private static Profile liveProfile(ItemStack gear) {
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server != null && server.isSameThread() && server.overworld() != null)
            EquipmentTraitStats.refresh(server.overworld(),gear);
        return profile(gear);
    }

    private static final class TankAccess extends FluidHandlerItemStack {
        private TankAccess(ItemStack stack,int capacity) { super(EquipmentContent.TANK_FLUID,stack,capacity); }

        @Override public int getTankCapacity(int tank) { return liveProfile(container).capacity(); }

        @Override public int fill(FluidStack resource,FluidAction action) {
            capacity = getTankCapacity(0);
            if (capacity <= getFluid().getAmount()) return 0;
            return super.fill(resource,action);
        }
    }

    static void append(ItemStack gear,List<Component> lines) {
        var contents = stored(gear);
        int capacity = profile(gear).capacity();
        if (contents.isEmpty()) {
            if (capacity > 0) lines.add(Component.translatable("tooltip.forgebound.equipment_tank_capacity",capacity));
        } else {
            var label = contents.getAmount() > capacity ? "tooltip.forgebound.equipment_tank.overflow" : "tooltip.forgebound.equipment_tank";
            lines.add(Component.translatable(label,contents.getHoverName(),contents.getAmount(),capacity));
        }
    }

    /** Native fluid containers can transfer directly to the same tank used by machines. */
    static boolean transferInventory(ItemStack gear,ItemStack container,Slot slot,ClickAction click,Player player,
                                     @Nullable SlotAccess cursor) {
        if (click != ClickAction.SECONDARY || gear == container || gear.getCount() != 1 || container.getCount() != 1
                || !slot.mayPickup(player) || !slot.allowModification(player)) return false;
        var staged = gear.copy();
        var tank = handler(staged);
        if (tank == null || FluidUtil.getFluidHandler(container).isEmpty()) return false;
        boolean fillContainerFirst = cursor == null;
        var result = fillContainerFirst ? FluidUtil.tryFillContainer(container,tank,Integer.MAX_VALUE,null,true)
                : FluidUtil.tryEmptyContainer(container,tank,Integer.MAX_VALUE,null,true);
        if (!result.isSuccess()) result = fillContainerFirst ? FluidUtil.tryEmptyContainer(container,tank,Integer.MAX_VALUE,null,true)
                : FluidUtil.tryFillContainer(container,tank,Integer.MAX_VALUE,null,true);
        if (!result.isSuccess() || player.level().isClientSide) return true;
        var transformed = result.getResult();
        if (cursor == null) {
            if (!slot.mayPlace(transformed) || transformed.getCount() > slot.getMaxStackSize(transformed)) return true;
            slot.set(transformed);
        } else if (!cursor.set(transformed)) return true;
        var contents = staged.get(EquipmentContent.TANK_FLUID.get());
        if (contents == null) gear.remove(EquipmentContent.TANK_FLUID.get());
        else gear.set(EquipmentContent.TANK_FLUID.get(),contents);
        slot.setChanged();
        return true;
    }

    static boolean interact(UseOnContext context) {
        var player = context.getPlayer();
        var tool = context.getItemInHand();
        if (player == null || !bucketing(tool)) return false;
        var pos = context.getClickedPos();
        return player.isShiftKeyDown()
                ? pour(player,context.getHand(),tool,pos,context.getClickedFace())
                : pickup(player,tool,pos,context.getClickedFace());
    }

    static boolean pickup(Player player,ItemStack tool,BlockHitResult hit) {
        return hit.getType() == HitResult.Type.BLOCK && pickup(player,tool,hit.getBlockPos(),hit.getDirection());
    }

    private static boolean pickup(Player player,ItemStack tool,BlockPos pos,Direction side) {
        var level = player.level();
        var tank = handler(tool);
        if (tank == null || !allowed(player,pos,side,tool)) return false;
        var block = level.getBlockState(pos);
        if (block.getBlock() instanceof BucketPickup) {
            var source = block.getFluidState();
            if (!source.isSource() || tank.fill(new FluidStack(source.getType(),BUCKET),IFluidHandlerItem.FluidAction.SIMULATE) != BUCKET)
                return false;
        } else if (FluidUtil.getFluidHandler(level,pos,side).isEmpty()) return false;
        if (level.isClientSide) return true;
        var result = FluidUtil.tryPickUpFluid(tool,player,level,pos,side);
        if (!result.isSuccess()) return false;
        var contents = result.getResult().get(EquipmentContent.TANK_FLUID.get());
        if (contents == null) tool.remove(EquipmentContent.TANK_FLUID.get());
        else tool.set(EquipmentContent.TANK_FLUID.get(),contents);
        player.getInventory().setChanged();
        return true;
    }

    private static boolean pour(Player player,InteractionHand hand,ItemStack tool,BlockPos clicked,Direction side) {
        var tank = handler(tool);
        if (tank == null) return false;
        var batch = tank.drain(BUCKET,IFluidHandlerItem.FluidAction.SIMULATE);
        if (batch.getAmount() != BUCKET) return false;
        var level = player.level();
        var state = level.getBlockState(clicked);
        boolean canWaterlog = state.getBlock() instanceof LiquidBlockContainer target
                && target.canPlaceLiquid(player,level,clicked,state,batch.getFluid());
        var pos = canWaterlog ? clicked : clicked.relative(side);
        if (!allowed(player,pos,side,tool) || level.getFluidState(pos).isSource()
                || !batch.getFluidType().canBePlacedInLevel(level,pos,batch)) return false;
        if (level.isClientSide) return true;
        if (!FluidUtil.tryPlaceFluid(player,level,hand,pos,tank,batch)) return false;
        player.getInventory().setChanged();
        return true;
    }

    private static boolean allowed(Player player,BlockPos pos,Direction face,ItemStack tool) {
        return player.level().hasChunkAt(pos) && player.level().mayInteract(player,pos) && player.mayUseItemAt(pos,face,tool);
    }
}
