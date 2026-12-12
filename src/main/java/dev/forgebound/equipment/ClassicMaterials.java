package dev.forgebound.equipment;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.SpawnPlacementTypes;
import net.minecraft.world.entity.ai.attributes.DefaultAttributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.monster.Slime;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.entity.EntityAttributeCreationEvent;
import net.neoforged.neoforge.event.entity.RegisterSpawnPlacementsEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.function.Supplier;

public final class ClassicMaterials {
    private static Supplier<EntityType<Slime>> blueSlime;

    private ClassicMaterials() {}

    static void register(IEventBus bus, DeferredRegister<EntityType<?>> entities, DeferredRegister.Items items) {
        blueSlime = entities.register("blue_slime", () -> EntityType.Builder.of(Slime::new, MobCategory.MONSTER)
                .sized(0.52F, 0.52F).clientTrackingRange(10).build("forgebound:blue_slime"));
        items.registerSimpleItem("bacon", new Item.Properties().food(
                new FoodProperties.Builder().nutrition(4).saturationModifier(0.6F).build()));
        items.registerSimpleItem("blue_slime_ball", new Item.Properties().food(
                new FoodProperties.Builder().nutrition(2).saturationModifier(1.0F).build()));
        items.registerSimpleItem("blue_slimy_mud");
        items.registerSimpleItem("blue_slime_crystal");
        bus.addListener(ClassicMaterials::attributes);
        bus.addListener(ClassicMaterials::spawnPlacements);
    }

    static EntityType<Slime> blueSlime() {
        return blueSlime.get();
    }

    private static void attributes(EntityAttributeCreationEvent event) {
        event.put(blueSlime(), DefaultAttributes.getSupplier(EntityType.SLIME));
    }

    private static void spawnPlacements(RegisterSpawnPlacementsEvent event) {
        event.register(blueSlime(), SpawnPlacementTypes.ON_GROUND, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
                (type, level, reason, pos, random) -> level.getDifficulty() != Difficulty.PEACEFUL
                        && Monster.isDarkEnoughToSpawn(level, pos, random) && Mob.checkMobSpawnRules(type, level, reason, pos, random),
                RegisterSpawnPlacementsEvent.Operation.REPLACE);
    }

    static boolean roll(ServerPlayer player, int total, int matchingParts, double chance) {
        if (total == 0 || chance <= 0) return false;
        double points = rewardPoints(matchingParts, chance);
        int roll = player.getRandom().nextInt(100 * total);
        return roll < points && (roll + 1 <= points || player.getRandom().nextDouble() < points - roll);
    }

    static double partWeightedProbability(int total, int matchingParts, double chance) {
        return total <= 0 ? 0 : Math.clamp(rewardPoints(matchingParts, chance) / (100d * total), 0, 1);
    }

    private static double rewardPoints(int matchingParts, double chance) {
        return chance * 100 * matchingParts;
    }
}
