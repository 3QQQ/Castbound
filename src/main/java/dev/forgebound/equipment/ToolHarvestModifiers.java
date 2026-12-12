package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.storage.loot.parameters.LootContextParam;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

@EventBusSubscriber(modid = Forgebound.MOD_ID)
public final class ToolHarvestModifiers {
    private ToolHarvestModifiers() {}

    static boolean hasSilkTouch(ItemStack tool) {
        return hasStoredSilkTouch(tool) || MaterialUtilities.grantsEnchant(tool,Enchantments.SILK_TOUCH.location());
    }

    static boolean hasStoredSilkTouch(ItemStack tool) {
        return ClassicExtras.get(tool).silky()
                || tool.getTagEnchantments().keySet().stream().anyMatch(enchantment -> enchantment.is(Enchantments.SILK_TOUCH));
    }

    static boolean hasSilkTouch(ItemStack tool,Entity breaker) {
        return hasSilkTouch(tool) || breaker instanceof ServerPlayer player && hasWornSilkTouch(player);
    }

    private static boolean hasWornSilkTouch(ServerPlayer player) {
        return EquipmentActions.armor(player).anyMatch(stack -> MaterialUtilities.grantsEnchant(stack,Enchantments.SILK_TOUCH.location()));
    }

    /** Adds the worn enchantment to a loot-context copy of the harvesting tool. */
    public static Map<LootContextParam<?>,Object> withWornSilkTouch(Map<LootContextParam<?>,Object> parameters) {
        if (!parameters.containsKey(LootContextParams.BLOCK_STATE)
                || !(parameters.get(LootContextParams.THIS_ENTITY) instanceof ServerPlayer player)
                || !(parameters.get(LootContextParams.TOOL) instanceof ItemStack tool) || tool.isEmpty()
                || !hasWornSilkTouch(player) || hasSilkTouch(tool)) return parameters;
        var enchantment = player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SILK_TOUCH);
        var enchanted = tool.copy();
        enchanted.enchant(enchantment,1);
        var context = new HashMap<>(parameters);
        context.put(LootContextParams.TOOL,enchanted);
        return context;
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void advanceOnBreak(BlockEvent.BreakEvent event) {
        if (CropHarvest.isPermissionCheck(event)) return;
        if (event.getPlayer() instanceof ServerPlayer player && !player.hasInfiniteMaterials()) {
            ItemStack tool = player.getMainHandItem();
            if (EquipmentActions.canMineEffectively(tool,event.getState())) {
                advanceLuck(tool, player, true, EquipmentContent.gearKind(tool) == ToolKind.SCYTHE);
            }
        }
    }

    static void advanceLuck(ItemStack tool, ServerPlayer player, boolean harvest, boolean weapon) {
        var modifiers = ClassicModifiers.get(tool);
        if (modifiers.luck().units() == 0 || PickaxeCondition.get(tool).broken() || hasSilkTouch(tool)
                || harvest && hasWornSilkTouch(player)) {
            return;
        }
        var next = modifiers.luck().use(player.getRandom(), harvest, weapon);
        if (!modifiers.luck().equals(next)) {
            tool.set(EquipmentContent.CLASSIC_MODIFIERS.get(), modifiers.withLuck(next));
        }
    }

    /** Replace the real loot once, after Minecraft resolves Fortune and other loot rules. */
    @SubscribeEvent(priority = EventPriority.LOW)
    public static void smeltDrops(BlockDropsEvent event) {
        var tool = event.getTool();
        if (!(event.getBreaker() instanceof ServerPlayer player) || player.hasInfiniteMaterials()
                || !EquipmentActions.canMineEffectively(tool,event.getState())) {
            return;
        }
        var modifiers = ClassicModifiers.get(tool);
        if (!EquipmentActions.canHarvest(tool,event.getState()) || hasSilkTouch(tool,player)) return;
        var plan = MaterialRewardTraits.smelting(player,tool,event.getState());
        if (modifiers.autosmelt()) plan = plan.merge(MaterialRewardTraits.SmeltPlan.ALL);
        var level = event.getLevel();
        double experience = smeltLoot(level, event.getDrops(), plan);
        if (experience > 0) {
            int bonus = (int) Math.min(Integer.MAX_VALUE, Math.floor(experience));
            if (bonus < Integer.MAX_VALUE && level.getRandom().nextDouble() < experience - bonus) {
                bonus++;
            }
            event.setDroppedExperience((int) Math.min(Integer.MAX_VALUE, (long) event.getDroppedExperience() + bonus));
        }
    }

    static double smeltLoot(ServerLevel level, java.util.Collection<ItemEntity> drops, MaterialRewardTraits.SmeltPlan plan) {
        if (!plan.active()) return 0;
        var extraDrops = new ArrayList<ItemEntity>();
        double experience = 0;
        for (ItemEntity drop : drops) {
            var input = new SingleRecipeInput(drop.getItem().copyWithCount(1));
            var recipe = EquipmentSmelting.resolve(level,input);
            if (recipe == null) continue;
            var result = recipe.stack();
            var bonus = plan.bonus(result);
            if (bonus == null) continue;
            int inputs = drop.getItem().getCount();
            long count = (long) inputs * result.getCount();
            if (bonus.extraChance() > 0) {
                long extra = (long) inputs * bonus.extraRolls();
                if (bonus.extraChance() == 1) count += extra;
                else for (long roll = 0; roll < extra; roll++) {
                    if (level.getRandom().nextDouble() < bonus.extraChance()) count++;
                }
            }
            experience += inputs * (double) recipe.experience();
            int maxCount = result.getMaxStackSize();
            int firstCount = (int) Math.min(count, maxCount);
            drop.setItem(result.copyWithCount(firstCount));
            for (long remaining = count - firstCount; remaining > 0; remaining -= maxCount) {
                var split = new ItemEntity(level, drop.getX(), drop.getY(), drop.getZ(),
                        result.copyWithCount((int) Math.min(remaining, maxCount)));
                split.setDefaultPickUpDelay();
                extraDrops.add(split);
            }
        }
        drops.addAll(extraDrops);
        return experience;
    }
}
