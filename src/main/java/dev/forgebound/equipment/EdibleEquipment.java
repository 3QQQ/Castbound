package dev.forgebound.equipment;

import dev.forgebound.material.MaterialTraits;
import dev.forgebound.material.TraitAction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectCategory;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

final class EdibleEquipment {
    private record WornMeal(ItemStack gear,TraitAction.Meal meal,List<Holder<MobEffect>> cures) {
        boolean curesEffect() { return !cures.isEmpty(); }
    }

    record MealBonuses(int nutrition,double saturation) {
        static final MealBonuses NONE = new MealBonuses(0,0);

        MealBonuses add(TraitAction action,int rank) {
            return switch (action.kind()) {
                case FOOD_NUTRITION -> new MealBonuses(
                        Math.min(TraitAction.Meal.MAX_NUTRITION,nutrition+(int)action.equippedAmount(rank)),saturation);
                case FOOD_SATURATION -> new MealBonuses(nutrition,
                        Math.min(TraitAction.Meal.MAX_SATURATION,saturation+action.equippedAmount(rank)));
                default -> this;
            };
        }

        TraitAction.Meal apply(TraitAction.Meal meal) {
            if (nutrition == 0 && saturation == 0) return meal;
            return new TraitAction.Meal(Math.min(TraitAction.Meal.MAX_NUTRITION,meal.nutrition()+nutrition),
                    Math.min(TraitAction.Meal.MAX_SATURATION,meal.saturation()+saturation),
                    meal.wear(),meal.ticks(),meal.counterChance(),meal.clearEffect(),meal.cureHarmful());
        }
    }

    private EdibleEquipment() {}

    static MealBonuses bonuses(MaterialTraits rules,Map<ResourceLocation,Integer> levels) {
        var result = MealBonuses.NONE;
        for (var entry : levels.entrySet()) {
            var action = rules.action(entry.getKey()).orElse(null);
            if (action != null) result = result.add(action,entry.getValue());
        }
        return result;
    }

    static boolean acceptsUpgrade(MaterialTraits rules,ItemStack gear,ToolKind kind,TraitUpgradeDefinition upgrade) {
        var grants = upgrade.traits().keySet();
        if (grants.stream().noneMatch(id -> rules.action(id).map(action -> action.kind().adjustsMeal()).orElse(false))) return true;
        if (grants.stream().map(rules::action).flatMap(Optional::stream).anyMatch(action -> isMeal(kind,action))) return true;
        return EquipmentActions.equipmentTraits(rules,gear,EquipmentContent.traitParts(gear),false).keySet().stream()
                .map(rules::action).flatMap(Optional::stream).anyMatch(action -> isMeal(kind,action));
    }

    private static boolean isMeal(ToolKind kind,TraitAction action) {
        return action.kind() == TraitAction.Kind.EDIBLE_STOCK && EquipmentActions.supportsAction(kind,action);
    }

    static boolean start(Player player,InteractionHand hand,ItemStack gear) {
        if (!player.isShiftKeyDown() || player.isUsingItem()) return false;
        var meal = MaterialUtilities.meal(gear).orElse(null);
        if (meal == null || !canEat(player,gear,meal)) return false;
        gear.set(EquipmentContent.EATING_STOCK.get(),true);
        player.startUsingItem(hand);
        return true;
    }

    static void finish(ServerLevel level,Player player,ItemStack gear) {
        EquipmentTraitStats.refresh(level,gear);
        var meal = MaterialUtilities.meal(gear).orElse(null);
        if (meal == null || !canEat(player,gear,meal)) return;
        consume(player,gear,meal,availableCures(player,meal));
    }

    static void afterHurt(ServerPlayer player) {
        if (!player.isAlive() || player.isSpectator() || !player.canEat(false)) return;
        EquipmentActions.armor(player).flatMap(gear -> wornMeals(player,gear))
                .max(Comparator.comparing(WornMeal::curesEffect).thenComparingInt(choice -> choice.meal().nutrition()))
                .ifPresent(choice -> consume(player,choice.gear(),choice.meal(),choice.cures()));
    }

    private static Stream<WornMeal> wornMeals(ServerPlayer player,ItemStack gear) {
        var equipped = TriggeredMaterialTraits.select(player,gear,TraitAction.Trigger.EQUIPPED);
        var bonuses = MealBonuses.NONE;
        for (var action : equipped) bonuses = bonuses.add(action.rule(),action.rank());
        var mealBonuses = bonuses;
        return equipped.stream()
                .filter(action -> action.rule().kind() == TraitAction.Kind.EDIBLE_STOCK)
                .flatMap(action -> {
                    var meal = mealBonuses.apply(action.rule().equipped().meal().orElseThrow());
                    if (!canEat(player,gear,meal) || !MaterialLuck.roll(player,meal.counterChance(action.rank()))) return Stream.empty();
                    return Stream.of(new WornMeal(gear,meal,availableCures(player,meal)));
                });
    }

    private static List<Holder<MobEffect>> availableCures(Player player,TraitAction.Meal meal) {
        var exact = meal.clearEffect().flatMap(BuiltInRegistries.MOB_EFFECT::getHolder).filter(player::hasEffect);
        if (exact.isPresent()) return List.of(exact.get());
        if (!meal.cureHarmful()) return List.of();
        return player.getActiveEffects().stream().map(MobEffectInstance::getEffect)
                .filter(effect -> effect.value().getCategory() == MobEffectCategory.HARMFUL).toList();
    }

    private static void consume(Player player,ItemStack gear,TraitAction.Meal meal,List<Holder<MobEffect>> cures) {
        if (!player.hasInfiniteMaterials()) gear.setDamageValue(gear.getDamageValue()+meal.wear());
        player.getFoodData().eat(new FoodProperties.Builder().nutrition(meal.nutrition())
                .saturationModifier((float)meal.saturation()).build());
        if (!cures.isEmpty()) {
            var effect = cures.size() == 1 ? cures.getFirst() : cures.get(player.getRandom().nextInt(cures.size()));
            player.removeEffect(effect);
        }
    }

    private static boolean canEat(Player player,ItemStack gear,TraitAction.Meal meal) {
        return player.isAlive() && !player.isSpectator() && player.canEat(false)
                && (player.hasInfiniteMaterials() || gear.getMaxDamage()-gear.getDamageValue()>meal.wear());
    }
}
