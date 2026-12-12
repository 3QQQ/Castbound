package dev.forgebound.material;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.storage.loot.BuiltInLootTables;
import net.minecraft.world.level.storage.loot.LootTable;

import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import static dev.forgebound.material.AcquisitionRecipes.Input;
import static dev.forgebound.material.AcquisitionResource.item;
import static net.minecraft.resources.ResourceLocation.withDefaultNamespace;

/** A founded village can supply a companion cat even where no natural rabbits or villages generate. */
final class AcquisitionCatGifts {
    private static final ResourceLocation ZOMBIE_VILLAGER = withDefaultNamespace("zombie_villager");
    private static final ResourceLocation POTION = withDefaultNamespace("potion");
    private static final ResourceLocation SPLASH_POTION = withDefaultNamespace("splash_potion");
    private static final ResourceLocation WEAKNESS = withDefaultNamespace("weakness");
    private static final AcquisitionResource VILLAGER = item("minecraft:villager").state("cured");
    private static final AcquisitionResource HOMES = item("minecraft:villager").state("five_occupied_beds");
    private static final AcquisitionResource TAME_CAT = item("minecraft:cat").state("tamed");
    private static final AcquisitionResource BED = item("minecraft:white_bed");

    private AcquisitionCatGifts() {}

    static void append(MinecraftServer server, Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes) {
        var level = server.overworld();
        var rules = level.getGameRules();
        if (level.getDifficulty() == Difficulty.PEACEFUL || !level.dimensionType().bedWorks()
                || level.dimensionType().hasFixedTime() || !rules.getBoolean(GameRules.RULE_DAYLIGHT)
                || !rules.getBoolean(GameRules.RULE_DOMOBSPAWNING)) return;
        var biomes = new TreeSet<ResourceLocation>();
        level.getChunkSource().getGenerator().getBiomeSource().possibleBiomes()
                .forEach(biome -> biome.unwrapKey().ifPresent(key -> biomes.add(key.location())));
        if (!SigilAcquisitionSites.canSpawn(server.registryAccess(), biomes, ZOMBIE_VILLAGER)) return;
        var ops = server.registryAccess().createSerializationContext(JsonOps.INSTANCE);
        var giftTable = server.reloadableRegistries().getLootTable(BuiltInLootTables.CAT_MORNING_GIFT);
        var table = LootTable.DIRECT_CODEC.encodeStart(ops, giftTable).result()
                .filter(JsonObject.class::isInstance).map(JsonObject.class::cast).orElse(null);
        if (table == null) return;
        var weakness = weakness(server, routes);
        if (weakness == null) return;
        AcquisitionSpecialSupply.add(routes, withDefaultNamespace("sources/village/cure_zombie_villager"), VILLAGER,
                List.of(Input.consume(weakness, 1), Input.consume(item("minecraft:golden_apple"), 1)),
                1, 1, 1, 2, 0, "capture_natural_zombie_villager/splash_weakness/golden_apple");
        AcquisitionSpecialSupply.add(routes, withDefaultNamespace("sources/village/occupied_beds"), HOMES,
                List.of(Input.keep(VILLAGER, 5), Input.keep(BED, 5)), 1, 1, 1, 2, 0, "five_claimed_homes_within_48_blocks");
        var fish = new Input(List.of(item("minecraft:cod"), item("minecraft:salmon")), 1, false, 3);
        AcquisitionSpecialSupply.add(routes, withDefaultNamespace("sources/village/tame_cat"), TAME_CAT, List.of(Input.keep(HOMES, 1), fish),
                1, 1, 1, 2, 0, "natural_village_cat/raw_cod_or_salmon");
        for (var name : List.of("rabbit_hide", "rabbit_foot")) {
            var drop = withDefaultNamespace(name);
            var yield = LootRolls.harvest(table, drop, ItemStack.EMPTY, server.registryAccess());
            if (yield != null) AcquisitionSpecialSupply.add(routes, withDefaultNamespace("sources/cat_gift/" + name), item(drop),
                    List.of(Input.keep(TAME_CAT, 1), Input.keep(BED, 1)), 0, .7 * yield.mean(), 1, 2, 0,
                    "tamed_cat_with_resting_owner/morning_gift_probability_0.7");
        }
    }

    private static AcquisitionResource weakness(MinecraftServer server, Map<AcquisitionResource, List<AcquisitionRecipes.Route>> routes) {
        var plain = PotionContents.createItemStack(Items.POTION, Potions.WEAKNESS);
        var water = PotionContents.createItemStack(Items.POTION, Potions.WATER);
        var splash = PotionContents.createItemStack(Items.SPLASH_POTION, Potions.WEAKNESS);
        var brewing = server.potionBrewing();
        if (!ItemStack.isSameItemSameComponents(brewing.mix(Items.FERMENTED_SPIDER_EYE.getDefaultInstance(), water), plain)
                || !ItemStack.isSameItemSameComponents(brewing.mix(Items.GUNPOWDER.getDefaultInstance(), plain), splash)) return null;
        var regular = AcquisitionPotions.typed(POTION, WEAKNESS, "");
        var thrown = AcquisitionPotions.typed(SPLASH_POTION, WEAKNESS, "");
        var stand = Input.keep(item("minecraft:brewing_stand"), 1);
        var fuel = new Input(List.of(item("minecraft:blaze_powder")), 1, false, 1d / 20);
        AcquisitionSpecialSupply.add(routes, withDefaultNamespace("sources/brewing/weakness"), regular,
                List.of(stand, fuel, Input.consume(item("minecraft:fermented_spider_eye"), 1),
                        Input.consume(AcquisitionPotions.typed(POTION, withDefaultNamespace("water"), ""), 3)),
                3, 3, 1, 2, 0, "vanilla_brewing/three_water_bottles");
        AcquisitionSpecialSupply.add(routes, withDefaultNamespace("sources/brewing/splash_weakness"), thrown,
                List.of(stand, fuel, Input.consume(item("minecraft:gunpowder"), 1), Input.consume(regular, 3)),
                3, 3, 1, 2, 0, "vanilla_brewing/three_weakness_potions");
        return thrown;
    }
}
