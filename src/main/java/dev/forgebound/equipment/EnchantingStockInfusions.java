package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.Forgebound;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.PackData;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.common.util.TriState;

import java.util.List;
import java.util.Map;

/** Converts a held ingredient using a block's native enchanting power. */
@EventBusSubscriber(modid = Forgebound.MOD_ID)
final class EnchantingStockInfusions {
    private static final MaterialReload.Extension<Map<ResourceLocation,PackData.Entry<Rule>>> DATA = MaterialReload.registerData(
            EquipmentContent.id("enchanting_stock_infusions"),(packs,catalog) -> PackData.byTarget(
                    packs.read("forgebound/enchanting_stock_infusions",Rule.CODEC).values(),Rule::input));

    private EnchantingStockInfusions() {}

    record Rule(ResourceLocation input,ResourceLocation result,int levels,float minimumPower,boolean enabled) {
        private static final Codec<Rule> CODEC = RecordCodecBuilder.<Rule>create(fields -> fields.group(
                ResourceLocation.CODEC.fieldOf("input").forGetter(Rule::input),
                ResourceLocation.CODEC.fieldOf("result").forGetter(Rule::result),
                Codec.intRange(1,1000).fieldOf("levels").forGetter(Rule::levels),
                Codec.floatRange(.01F,64).optionalFieldOf("minimum_power",1F).forGetter(Rule::minimumPower),
                Codec.BOOL.optionalFieldOf("enabled",true).forGetter(Rule::enabled)
        ).apply(fields,Rule::new)).validate(rule -> rule.input.equals(rule.result)
                ? DataResult.error(() -> "Stock infusion must change the held item") : DataResult.success(rule));

        Item output() { return BuiltInRegistries.ITEM.get(result); }

        boolean available() { return enabled && output() != Items.AIR && BuiltInRegistries.ITEM.get(input) != Items.AIR; }

        Component detail() {
            return Component.translatable("recipe.forgebound.enchanting_stock_infusion",output().getDefaultInstance().getHoverName(),
                    BuiltInRegistries.ITEM.get(input).getDefaultInstance().getHoverName(),minimumPower,levels);
        }
    }

    static List<Rule> active(ResourceManager resources) {
        var rules = DATA.get(resources);
        if (rules == null) return List.of();
        return rules.values().stream().map(PackData.Entry::value).filter(Rule::available).toList();
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void infuse(ResolvedBlockUseEvent use) {
        var event = use.interaction();
        if (event.isCanceled() || !(event.getEntity() instanceof ServerPlayer player) || player.isSpectator()
                || event.getUseItem() == TriState.FALSE || event.getUseBlock() == TriState.FALSE) return;
        var held = event.getItemStack();
        if (held.isEmpty()) return;
        var table = DATA.get(player.getServer().getResourceManager());
        if (table == null || table.isEmpty()) return;
        var entry = table.get(BuiltInRegistries.ITEM.getKey(held.getItem()));
        if (entry == null || !entry.value().available()) return;
        var rule = entry.value();
        var level = player.serverLevel();
        var pos = event.getPos();
        if (!level.hasChunkAt(pos) || !level.getWorldBorder().isWithinBounds(pos)
                || !level.mayInteract(player,pos) || level.getBlockState(pos).getEnchantPowerBonus(level,pos) < rule.minimumPower()) return;
        if (player.experienceLevel < rule.levels()) {
            player.displayClientMessage(Component.translatable("message.forgebound.enchanting_stock_levels",rule.levels()),true);
            return;
        }
        player.giveExperienceLevels(-rule.levels());
        var result = rule.output().getDefaultInstance();
        held.shrink(1);
        if (held.isEmpty()) player.setItemInHand(event.getHand(),result);
        else player.getInventory().placeItemBackInInventory(result);
        level.playSound(null,pos,SoundEvents.EXPERIENCE_ORB_PICKUP,SoundSource.PLAYERS,1,1);
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);
    }
}
