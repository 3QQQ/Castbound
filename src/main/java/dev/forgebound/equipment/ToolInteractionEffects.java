package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import dev.forgebound.compat.mixin.NativeBrushAccess;
import dev.forgebound.material.TraitAction;
import dev.forgebound.material.TraitAction.ToolInteraction;
import net.minecraft.advancements.CriteriaTriggers;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BlockItemStateProperties;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.BrushableBlock;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.entity.BrushableBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.neoforge.common.IShearable;
import net.neoforged.neoforge.common.ItemAbilities;
import net.neoforged.neoforge.common.ItemAbility;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.TriState;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;

@EventBusSubscriber(modid = Forgebound.MOD_ID)
public final class ToolInteractionEffects {
    private static final List<ItemAbility> AXE_INTERACTIONS = List.of(ItemAbilities.AXE_STRIP, ItemAbilities.AXE_SCRAPE, ItemAbilities.AXE_WAX_OFF);
    private static final ThreadLocal<PlayerInteractEvent.RightClickBlock> EXTRA_USE_CHECK = new ThreadLocal<>();
    private static final Set<ResourceLocation> FIELD_TOOLS = ConcurrentHashMap.newKeySet();

    private ToolInteractionEffects() {}

    static boolean has(ItemStack stack, ToolInteraction action) { return MaterialUtilities.interaction(stack,action) > 0; }

    static boolean shear(ItemStack stack) {
        return EquipmentContent.gearKind(stack) == ToolKind.SHEARS || has(stack,ToolInteraction.SHEAR) || has(stack,ToolInteraction.SHEAR_AREA);
    }

    public static boolean permitsUse(ItemStack stack, Player player, InteractionHand hand) {
        int mode = MaterialUtilities.interaction(stack,ToolInteraction.OFFHANDED);
        return mode == 0 || mode == 1 && (player == null || hand != InteractionHand.MAIN_HAND || player.getOffhandItem().isEmpty());
    }

    static boolean supports(ItemStack stack, ItemAbility action) {
        if (action == ItemAbilities.HOE_TILL) return has(stack,ToolInteraction.TILL);
        if (action == ItemAbilities.SHOVEL_FLATTEN) return has(stack,ToolInteraction.PATH);
        if (action == ItemAbilities.AXE_STRIP) return has(stack,ToolInteraction.STRIP);
        if (action == ItemAbilities.FIRESTARTER_LIGHT) return has(stack,ToolInteraction.IGNITE);
        if (action == ItemAbilities.FISHING_ROD_CAST) return MaterialUtilities.canFish(stack);
        if (action == ItemAbilities.BRUSH_BRUSH) return has(stack,ToolInteraction.BRUSH);
        return ItemAbilities.DEFAULT_SHEARS_ACTIONS.contains(action) && shear(stack);
    }

    static boolean handlesBlock(UseOnContext context) {
        var stack = context.getItemInHand();
        var level = context.getLevel();
        var pos = context.getClickedPos();
        var state = level.getBlockState(pos);
        if (canModify(context, state, ItemAbilities.HOE_TILL)
                || context.getClickedFace() != Direction.DOWN && (level.isEmptyBlock(pos.above())
                        && canModify(context, state, ItemAbilities.SHOVEL_FLATTEN) || canModify(context, state, ItemAbilities.SHOVEL_DOUSE))
                || AXE_INTERACTIONS.stream().anyMatch(action -> canModify(context, state, action))
                || canModify(context, state, ItemAbilities.SHEARS_TRIM)) return true;
        if (has(stack,ToolInteraction.BRUSH) && level.getBlockEntity(pos) instanceof BrushableBlockEntity) return true;
        var player = context.getPlayer();
        if (player != null && player.isShiftKeyDown() && has(stack,ToolInteraction.LIGHT)) {
            var placement = lightPlacement(context);
            if (placement.canPlace() && level.getMaxLocalRawBrightness(placement.getClickedPos()) <= EquipmentGlow.DARKNESS) return true;
        }
        return has(stack,ToolInteraction.IGNITE) && (state.getToolModifiedState(context,ItemAbilities.FIRESTARTER_LIGHT,true) != null
                || BaseFireBlock.canBePlacedAt(level,pos.relative(context.getClickedFace()),context.getHorizontalDirection()));
    }

    private static boolean canModify(UseOnContext context, BlockState state, ItemAbility action) {
        return context.getItemInHand().canPerformAction(action) && state.getToolModifiedState(context, action, true) != null;
    }

    static InteractionResult useOn(ModularToolItem tool, UseOnContext context) {
        var stack = context.getItemInHand();
        var level = context.getLevel();
        var pos = context.getClickedPos();
        var player = context.getPlayer();
        if (stack.canPerformAction(ItemAbilities.HOE_TILL)) {
            var result = transform(tool, context, ItemAbilities.HOE_TILL, SoundEvents.HOE_TILL);
            if (result.consumesAction()) return transformArea(context,result,Direction.Axis.Y,
                    next -> canModify(next,ItemAbilities.HOE_TILL),
                    next -> transform(tool,next,ItemAbilities.HOE_TILL,SoundEvents.HOE_TILL));
        }
        if (stack.canPerformAction(ItemAbilities.SHOVEL_FLATTEN) || stack.canPerformAction(ItemAbilities.SHOVEL_DOUSE)) {
            boolean path = canFlatten(context);
            var result = Items.IRON_SHOVEL.useOn(context);
            if (result != InteractionResult.PASS) return path ? transformArea(context,result,Direction.Axis.Y,
                    ToolInteractionEffects::canFlatten,Items.IRON_SHOVEL::useOn) : result;
        }
        if (AXE_INTERACTIONS.stream().anyMatch(stack::canPerformAction)) {
            var action = AXE_INTERACTIONS.stream().filter(candidate -> canModify(context,candidate)).findFirst().orElse(null);
            var result = Items.IRON_AXE.useOn(context);
            if (result != InteractionResult.PASS) return action == null ? result
                    : transformArea(context,result,context.getClickedFace().getAxis(),next -> canModify(next,action),Items.IRON_AXE::useOn);
        }
        if (shear(stack)) {
            var result = transform(tool, context, ItemAbilities.SHEARS_TRIM, null);
            if (result.consumesAction()) return transformArea(context,result,context.getClickedFace().getAxis(),
                    next -> canModify(next,ItemAbilities.SHEARS_TRIM), next -> transform(tool,next,ItemAbilities.SHEARS_TRIM,null));
        }
        if (player != null && has(stack,ToolInteraction.BRUSH) && level.getBlockEntity(pos) instanceof BrushableBlockEntity) {
            stack.set(EquipmentContent.BRUSHING.get(), true);
            player.startUsingItem(context.getHand());
            return InteractionResult.CONSUME;
        }
        if (player != null && player.isShiftKeyDown() && has(stack,ToolInteraction.LIGHT)) {
            var result = placeLight(tool, context);
            if (result != InteractionResult.PASS) return result;
        }
        if (!has(stack,ToolInteraction.IGNITE)) return InteractionResult.PASS;
        var fire = pos.relative(context.getClickedFace());
        boolean open = level.isEmptyBlock(fire);
        var result = Items.FLINT_AND_STEEL.useOn(context);
        if (open && result.consumesAction() && player instanceof ServerPlayer server)
            EquipmentBlockEffects.spreadIgnition(server,context,fire);
        return result;
    }

    private static boolean canModify(UseOnContext context,ItemAbility action) {
        return canModify(context,context.getLevel().getBlockState(context.getClickedPos()),action);
    }

    private static boolean canFlatten(UseOnContext context) {
        return context.getClickedFace()!=Direction.DOWN && context.getLevel().isEmptyBlock(context.getClickedPos().above())
                && canModify(context,ItemAbilities.SHOVEL_FLATTEN);
    }

    private static InteractionResult transformArea(UseOnContext context, InteractionResult result, Direction.Axis normal,
                                                    Predicate<UseOnContext> matches, Function<UseOnContext,InteractionResult> transform) {
        if (!result.consumesAction() || !(context.getLevel() instanceof ServerLevel level)
                || !(context.getPlayer() instanceof ServerPlayer player)) return result;
        var stack = context.getItemInHand();
        var hand = context.getHand();
        var origin = context.getClickedPos();
        WorkshopWork.Finish.post(player,stack,origin,WorkshopWork.Finish.Task.SURFACE);
        if (player.isShiftKeyDown()) return result;
        var hit = new BlockHitResult(context.getClickLocation(),context.getClickedFace(),origin,context.isInside());
        var plan = NeoForge.EVENT_BUS.post(new WorkshopWork.Area(player,stack,origin,level.getBlockState(origin)));
        for (var offset : ToolAreaMining.interactionPlane(stack,origin,normal,player.getDirection().getAxis())) {
            if (!sameWorkingTool(player,hand,stack)) break;
            if (offset.equals(origin) || !plan.allows(offset) || !canUseOn(level,player,stack,offset,hit.getDirection())) continue;
            var target = offsetHit(hit,offset.immutable());
            var use = new UseOnContext(player,hand,target);
            if (matches.test(use) && allowExtraUse(player,hand,stack,target,false)) transform.apply(use);
        }
        return result;
    }

    private static boolean sameWorkingTool(Player player,InteractionHand hand,ItemStack stack) {
        return player.getItemInHand(hand)==stack && EquipmentContent.isWorkingGear(stack);
    }

    private static BlockHitResult offsetHit(BlockHitResult hit,BlockPos pos) {
        var from = hit.getBlockPos();
        var location = hit.getLocation().add(pos.getX()-from.getX(),pos.getY()-from.getY(),pos.getZ()-from.getZ());
        return new BlockHitResult(location,hit.getDirection(),pos,hit.isInside());
    }

    private static boolean allowExtraUse(Player player,InteractionHand hand,ItemStack stack,BlockHitResult hit,boolean needsBlockUse) {
        var event = new PlayerInteractEvent.RightClickBlock(player,hand,hit.getBlockPos(),hit);
        var previous = EXTRA_USE_CHECK.get();
        EXTRA_USE_CHECK.set(event);
        try {
            NeoForge.EVENT_BUS.post(event);
            return !event.isCanceled() && event.getUseItem()!=TriState.FALSE
                    && (!needsBlockUse || event.getUseBlock()!=TriState.FALSE) && sameWorkingTool(player,hand,stack);
        } finally {
            if (previous == null) EXTRA_USE_CHECK.remove();
            else EXTRA_USE_CHECK.set(previous);
        }
    }

    public static boolean isExtraUseCheck(PlayerInteractEvent.RightClickBlock event) { return EXTRA_USE_CHECK.get()==event; }

    private static InteractionResult transform(ModularToolItem tool, UseOnContext context, ItemAbility action, SoundEvent sound) {
        var level = context.getLevel();
        var pos = context.getClickedPos();
        var original = level.getBlockState(pos);
        var changed = original.getToolModifiedState(context, action, false);
        if (changed == null || changed == original) return InteractionResult.PASS;
        var player = context.getPlayer();
        if (!level.isClientSide) {
            if (action == ItemAbilities.HOE_TILL && changed.is(Blocks.FARMLAND) && player instanceof ServerPlayer server) {
                changed = TriggeredMaterialTraits.select(server,context.getItemInHand(),TraitAction.Trigger.USE).stream()
                        .filter(effect -> effect.rule().kind() == TraitAction.Kind.TILL_RESULT)
                        .flatMap(effect -> effect.rule().scope().tilledBlock().stream())
                        .flatMap(id -> BuiltInRegistries.BLOCK.getOptional(id).stream())
                        .map(Block::defaultBlockState).findFirst().orElse(changed);
            }
            if (changed == original || !level.setBlock(pos,changed,Block.UPDATE_ALL_IMMEDIATE)) return InteractionResult.PASS;
            level.gameEvent(GameEvent.BLOCK_CHANGE,pos,GameEvent.Context.of(player,changed));
            if (action != ItemAbilities.HOE_TILL && player instanceof ServerPlayer server) {
                CriteriaTriggers.ITEM_USED_ON_BLOCK.trigger(server, pos, context.getItemInHand());
            }
            if (player != null) tool.applyWear(context.getItemInHand(), player, 1);
        }
        if (sound != null) level.playSound(player,pos,sound,SoundSource.BLOCKS,1F,1F);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    private static InteractionResult placeLight(ModularToolItem tool, UseOnContext context) {
        var placement = lightPlacement(context);
        if (context.getLevel().getMaxLocalRawBrightness(placement.getClickedPos()) > EquipmentGlow.DARKNESS) return InteractionResult.PASS;
        var result = ((BlockItem)Items.LIGHT).place(placement);
        if (result.consumesAction() && !context.getLevel().isClientSide) tool.applyWear(context.getItemInHand(),context.getPlayer(),1);
        return result;
    }

    private static BlockPlaceContext lightPlacement(UseOnContext context) {
        var light = new ItemStack(Items.LIGHT);
        light.set(DataComponents.BLOCK_STATE, BlockItemStateProperties.EMPTY.with(LightBlock.LEVEL, EquipmentGlow.LIGHT_LEVEL));
        var hit = new BlockHitResult(context.getClickLocation(),context.getClickedFace(),context.getClickedPos(),context.isInside());
        return new BlockPlaceContext(context.getLevel(),context.getPlayer(),context.getHand(),light,hit);
    }

    static InteractionResult shear(ModularToolItem tool, ItemStack stack, Player player, LivingEntity target, InteractionHand hand) {
        if (!shearOne(tool,stack,player,target)) return InteractionResult.PASS;
        WorkshopWork.Finish.post(player,stack,target.blockPosition(),WorkshopWork.Finish.Task.SHEAR);
        if (!target.level().isClientSide && has(stack,ToolInteraction.SHEAR_AREA)) {
            var neighbors = target.level().getEntitiesOfClass(LivingEntity.class,target.getBoundingBox().inflate(2),
                    other -> other != target && other != player && other instanceof IShearable);
            int remaining = 4;
            for (var neighbor : neighbors) {
                if (remaining == 0 || !sameWorkingTool(player,hand,stack)) break;
                if (!target.level().mayInteract(player,neighbor.blockPosition())
                        || NeoForge.EVENT_BUS.post(new PlayerInteractEvent.EntityInteract(player,hand,neighbor)).isCanceled()) continue;
                if (!sameWorkingTool(player,hand,stack)) break;
                if (shearOne(tool,stack,player,neighbor)) remaining--;
            }
        }
        return InteractionResult.sidedSuccess(target.level().isClientSide);
    }

    private static boolean shearOne(ModularToolItem tool, ItemStack stack, Player player, LivingEntity target) {
        if (!(target instanceof IShearable shearable)) return false;
        var level = target.level();
        var pos = target.blockPosition();
        if (!level.mayInteract(player,pos)) return false;
        if (!shearable.isShearable(player,stack,level,pos)) return false;
        var drops = shearable.onSheared(player,stack,level,pos);
        if (!level.isClientSide) {
            if (player instanceof ServerPlayer server) {
                var recolored = recolorShearedWool(server, stack, drops);
                var area = target.getBoundingBox().inflate(1);
                var harvest = NativeHarvestDrops.collect(server.serverLevel(), item -> area.contains(item.position()), () -> {
                    recolored.forEach(drop -> shearable.spawnShearedDrop(level, pos, drop));
                    return null;
                });
                harvest.reward(server, stack, MaterialRewardTraits.Source.SHEARING,
                        drop -> shearable.spawnShearedDrop(level, pos, drop));
                if (!server.hasInfiniteMaterials()) {
                    ToolHarvestModifiers.advanceLuck(stack, server, true, false);
                    if (!harvest.drops().isEmpty()) MagneticEffect.activate(server, stack);
                }
            } else {
                drops.forEach(drop -> shearable.spawnShearedDrop(level, pos, drop));
            }
            tool.applyWear(stack,player,1);
        }
        target.gameEvent(GameEvent.SHEAR,player);
        return true;
    }

    private static List<ItemStack> recolorShearedWool(ServerPlayer player, ItemStack stack, List<ItemStack> drops) {
        if (drops.stream().noneMatch(drop -> drop.is(ItemTags.WOOL))) return drops;
        var palette = TriggeredMaterialTraits.select(player, stack, TraitAction.Trigger.EQUIPPED).stream()
                .filter(action -> action.rule().kind() == TraitAction.Kind.SHEAR_RECOLOR)
                .map(action -> TagKey.create(Registries.ITEM, action.rule().combat().shearedWoolPalette().orElseThrow()))
                .flatMap(tag -> BuiltInRegistries.ITEM.getTag(tag).stream().flatMap(values -> values.stream()))
                .map(holder -> holder.value()).filter(item -> item != Items.AIR).distinct().toList();
        if (palette.isEmpty()) return drops;
        return drops.stream().map(drop -> drop.is(ItemTags.WOOL)
                ? drop.transmuteCopy(palette.get(player.getRandom().nextInt(palette.size()))) : drop).toList();
    }

    public static boolean handlesCropHarvest(Player candidate, InteractionHand hand, BlockPos pos) {
        return handlesCropHarvest(candidate,hand,pos,true);
    }

    public static void registerFieldTool(ResourceLocation gear) { FIELD_TOOLS.add(gear); }

    private static boolean handlesCropHarvest(Player candidate,InteractionHand hand,BlockPos pos,boolean includeFieldTools) {
        if (!(candidate instanceof ServerPlayer player) || player.isSpectator()) return false;
        var tool = player.getItemInHand(hand);
        var level = player.serverLevel();
        if (!EquipmentContent.isWorkingGear(tool) || !CropHarvest.supports(level,pos)) return false;
        EquipmentTraitStats.refresh(level,tool);
        if (!permitsUse(tool,player,hand)) return false;
        var id = EquipmentContent.gearDefinition(tool);
        if (includeFieldTools && hand == InteractionHand.MAIN_HAND && id != null && FIELD_TOOLS.contains(id)
                && CropHarvest.isRipe(level,pos)) return true;
        return !player.isShiftKeyDown() && has(tool,ToolInteraction.HARVEST);
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void harvest(ResolvedBlockUseEvent use) {
        var event = use.interaction();
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer player) || event.getUseItem() == TriState.FALSE
                || event.getUseBlock() == TriState.FALSE
                || !handlesCropHarvest(player,event.getHand(),event.getPos(),false)) return;
        var tool = event.getItemStack();
        var level = player.serverLevel();
        var center = event.getPos();
        var result = CropHarvest.harvest(level,player,tool,center);
        if (result != InteractionResult.FAIL && harvestNeighbors(player,tool,event,
                ToolAreaMining.interactionPlane(tool,center,Direction.Axis.Y,player.getDirection().getAxis())) > 0) result = InteractionResult.SUCCESS;
        if (result != InteractionResult.PASS) {
            event.setCancellationResult(result);
            event.setCanceled(true);
        }
    }

    public static int harvestNeighbors(ServerPlayer player,ItemStack tool,PlayerInteractEvent.RightClickBlock event,Iterable<BlockPos> neighbors) {
        return harvestNeighbors(player,tool,event,neighbors,pos -> true);
    }

    public static int harvestNeighbors(ServerPlayer player,ItemStack tool,PlayerInteractEvent.RightClickBlock event,
                                       Iterable<BlockPos> neighbors,java.util.function.Predicate<BlockPos> allowed) {
        var level = player.serverLevel();
        var hand = event.getHand();
        var hit = event.getHitVec();
        int cut = 0;
        for (var candidate : neighbors) {
            if (!sameWorkingTool(player,hand,tool)) break;
            if (candidate.equals(event.getPos()) || !canUseOn(level,player,tool,candidate,hit.getDirection())
                    || !CropHarvest.isRipe(level,candidate) || !allowed.test(candidate)) continue;
            var pos = candidate.immutable();
            if (allowExtraUse(player,hand,tool,offsetHit(hit,pos),true) && CropHarvest.harvest(level,player,tool,pos).consumesAction()) cut++;
        }
        return cut;
    }

    static void brushTick(Level level,Player player,ItemStack stack,int remaining) {
        var hand = player.getUsedItemHand();
        var brush = Items.BRUSH;
        boolean stroke = (brush.getUseDuration(stack,player) - remaining + 1) % 10 == 5;
        var hit = stroke && level instanceof ServerLevel ? ((NativeBrushAccess)brush).forgebound$brushHit(player) : null;
        if (hit instanceof BlockHitResult block && level instanceof ServerLevel server
                && !canUseOn(server,player,stack,block.getBlockPos(),block.getDirection())) {
            player.stopUsingItem();
            return;
        }
        brush.onUseTick(level,player,stack,remaining);
        if (!(hit instanceof BlockHitResult block) || !(level instanceof ServerLevel server)
                || !(player instanceof ServerPlayer owner) || !player.isUsingItem()) return;
        var origin = block.getBlockPos();
        var face = block.getDirection();
        for (var candidate : ToolAreaMining.interactionPlane(stack,origin,face.getAxis(),player.getDirection().getAxis())) {
            if (player.getItemInHand(hand) != stack || !EquipmentContent.isWorkingGear(stack)) break;
            if (candidate.equals(origin) || !canUseOn(server,player,stack,candidate,face)
                    || !(level.getBlockEntity(candidate) instanceof BrushableBlockEntity archaeology)) continue;
            var pos = candidate.immutable();
            if (!allowExtraUse(player,hand,stack,offsetHit(block,pos),false) || level.getBlockEntity(pos) != archaeology) continue;
            if (level.getBlockState(pos).getBlock() instanceof BrushableBlock material)
                level.playSound(null,pos,material.getBrushSound(),SoundSource.BLOCKS);
            if (archaeology.brush(level.getGameTime(),owner,face)) EquipmentContent.spendGearWear(stack,owner,1);
        }
    }

    private static boolean canUseOn(ServerLevel level,Player player,ItemStack tool,BlockPos pos,Direction face) {
        return level.hasChunkAt(pos) && level.getWorldBorder().isWithinBounds(pos) && level.mayInteract(player,pos)
                && player.mayUseItemAt(pos,face,tool);
    }

    static void exchange(BlockDropsEvent event) {
        if (!(event.getBreaker() instanceof ServerPlayer player) || player.isSpectator()) return;
        var tool = event.getTool();
        if (!has(tool,ToolInteraction.EXCHANGE) || !permitsUse(tool,player,InteractionHand.MAIN_HAND)) return;
        var stock = player.getOffhandItem();
        if (!(stock.getItem() instanceof BlockItem) || player.getCooldowns().isOnCooldown(stock.getItem())) return;
        var level = player.serverLevel();
        var pos = event.getPos();
        if (!level.getBlockState(pos).isAir() || !level.mayInteract(player,pos)) return;
        var hit = new BlockHitResult(pos.getCenter(), Direction.UP, pos, false);
        player.gameMode.useItemOn(player, level, stock, InteractionHand.OFF_HAND, hit);
    }
}
