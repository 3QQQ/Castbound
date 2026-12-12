package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import dev.forgebound.compat.mixin.MaterialFurnaceAccess;
import dev.forgebound.material.TraitAction;
import dev.forgebound.processing.HeatingWork;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.item.BoneMealItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BonemealableBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import java.util.stream.Stream;

@EventBusSubscriber(modid = Forgebound.MOD_ID)
public final class MaterialAuras {
    private record HeatPulse(long tick, int applied) {}
    private static final Map<BlockEntity,HeatPulse> HEATING = new WeakHashMap<>();
    private MaterialAuras() {}

    @SubscribeEvent public static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        long time = player.serverLevel().getGameTime();
        var due = new EnumMap<TraitAction.AuraEffect,TriggeredMaterialTraits.Applied>(TraitAction.AuraEffect.class);
        EquippedMaterialTraits.active(player,TraitAction.Kind.AURA).filter(action->time % action.intervalTicks() == 0).forEach(action->{
            var effect = action.rule().aura().orElseThrow().effect();
            if (effect.periodic()) due.merge(effect,action,MaterialAuras::stronger);
        });
        due.forEach((effect,action)->apply(player,effect,action));
    }

    @SubscribeEvent public static void acquireTarget(LivingChangeTargetEvent event) {
        if (!(event.getNewAboutToBeSetTarget() instanceof ServerPlayer target)
                || !(event.getEntity() instanceof Mob mob) || mob.getType().getCategory() != MobCategory.MONSTER
                || mob.getTarget() == target || mob.getLastHurtByMob() == target && mob.tickCount-mob.getLastHurtByMobTimestamp() < 100) return;
        double distance = mob.distanceToSqr(target);
        if (EquippedMaterialTraits.active(target,TraitAction.Kind.AURA)
                .filter(action->action.rule().aura().orElseThrow().effect() == TraitAction.AuraEffect.CALM_MOBS)
                .anyMatch(action->{
                    double radius = action.area().radius();
                    return distance > radius * radius;
                })) {
            event.setCanceled(true);
        }
    }

    private static TriggeredMaterialTraits.Applied stronger(TriggeredMaterialTraits.Applied current, TriggeredMaterialTraits.Applied candidate) {
        double currentAmount = current.amount();
        double candidateAmount = candidate.amount();
        if (candidateAmount != currentAmount) return candidateAmount > currentAmount ? candidate : current;
        var first = current.area();
        var second = candidate.area();
        if (second.targets() != first.targets()) return second.targets() > first.targets() ? candidate : current;
        return second.radius() > first.radius() ? candidate : current;
    }

    private static void apply(ServerPlayer player, TraitAction.AuraEffect effect, TriggeredMaterialTraits.Applied action) {
        var area = action.area();
        double amount = action.amount();
        if (effect.usesAmount() && amount <= 0) return;
        switch (effect) {
            case GROW_CROPS -> aroundBlocks(player,area,state->state.is(BlockTags.CROPS),pos->grow(player,pos));
            case HEAT_FURNACES -> aroundBlocks(player,area,MaterialAuras::lit,pos->heat(player,pos,(int)amount));
            case HEAL_ANIMALS -> animals(player,area,animal->animal.getHealth() < animal.getMaxHealth())
                    .limit(area.targets()).forEach(animal->animal.heal((float)amount));
            case ATTRACT_ANIMALS -> animals(player,area,animal->animal.distanceToSqr(player) > 4
                    && animal.getTarget() == null && !animal.isVehicle() && !animal.isPassenger())
                    .filter(animal->animal.getNavigation().moveTo(player,.85)).limit(area.targets()).forEach(animal->animal.getLookControl().setLookAt(player));
            case CALM_MOBS -> { }
        }
    }

    private static Stream<Animal> animals(ServerPlayer player, TraitAction.Area area, Predicate<Animal> eligible) {
        double radius = area.radius();
        var animals = player.serverLevel().getEntitiesOfClass(Animal.class,player.getBoundingBox().inflate(radius),animal->
                animal.isAlive() && animal.distanceToSqr(player) <= radius*radius && player.hasLineOfSight(animal)
                        && (!(animal instanceof OwnableEntity pet) || pet.getOwnerUUID() == null || player.getUUID().equals(pet.getOwnerUUID()))
                        && eligible.test(animal));
        return animals.stream().sorted(Comparator.comparingDouble((Animal animal)->animal.distanceToSqr(player)).thenComparingInt(Entity::getId));
    }

    private static void aroundBlocks(ServerPlayer player, TraitAction.Area area, Predicate<BlockState> possible, Predicate<BlockPos> apply) {
        var level = player.serverLevel();
        var origin = player.blockPosition();
        int range = (int)Math.ceil(area.radius());
        double squared = area.radius()*area.radius();
        var candidates = new ArrayList<BlockPos>();
        for (var pos : BlockPos.betweenClosed(origin.offset(-range,-range,-range),origin.offset(range,range,range))) {
            if (origin.distSqr(pos) <= squared && level.hasChunkAt(pos) && possible.test(level.getBlockState(pos))
                    && level.mayInteract(player,pos)) candidates.add(pos.immutable());
        }
        candidates.sort(Comparator.comparingDouble(origin::distSqr));
        int applied = 0;
        for (var pos : candidates) if (apply.test(pos) && ++applied >= area.targets()) break;
    }

    private static boolean grow(ServerPlayer player, BlockPos pos) {
        var level = player.serverLevel();
        var state = level.getBlockState(pos);
        if (!state.is(BlockTags.CROPS) || !(state.getBlock() instanceof BonemealableBlock crop)
                || !crop.isValidBonemealTarget(level,pos,state)) return false;
        var powder = new ItemStack(Items.BONE_MEAL);
        if (!player.mayUseItemAt(pos,Direction.UP,powder) || !BoneMealItem.applyBonemeal(powder,level,pos,player)) return false;
        if (state == level.getBlockState(pos)) return false;
        level.levelEvent(1505,pos,0);
        return true;
    }

    private static boolean heat(ServerPlayer player, BlockPos pos, int amount) {
        var level = player.serverLevel();
        var state = level.getBlockState(pos);
        if (!lit(state)) return false;
        var machine = level.getBlockEntity(pos);
        if (machine == null) return false;
        long time = level.getGameTime();
        var prior = HEATING.get(machine);
        int remaining = prior != null && prior.tick() == time ? amount-prior.applied() : amount;
        if (remaining <= 0) return true;
        if (machine instanceof HeatingWork heater) {
            if (!heater.advanceHeating(remaining)) return false;
        } else {
            if (!(machine instanceof AbstractFurnaceBlockEntity) || !(machine instanceof MaterialFurnaceAccess furnace)) return false;
            int progress = furnace.forgebound$cookingProgress();
            int ceiling = furnace.forgebound$cookingTime()-1;
            if (progress <= 0 || progress >= ceiling) return false;
            furnace.forgebound$cookingProgress(Math.min(ceiling,progress+remaining));
            machine.setChanged();
        }
        HEATING.put(machine,new HeatPulse(time,amount));
        return true;
    }

    private static boolean lit(BlockState state) {
        return state.hasProperty(BlockStateProperties.LIT) && state.getValue(BlockStateProperties.LIT);
    }
}
