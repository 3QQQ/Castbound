package dev.forgebound.compat.mixin;

import dev.forgebound.equipment.LootLuck;
import net.minecraft.core.Holder;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.parameters.LootContextParams;
import net.neoforged.neoforge.event.EventHooks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin(value = EventHooks.class,remap = false)
abstract class LootEnchantmentsMixin {
    // Both NeoForge versions provide the miner here, before the block-loot event is posted.
    @ModifyVariable(method = "getBlockLootEnchantmentLevel",at = @At("HEAD"),ordinal = 0,argsOnly = true)
    private static int forgebound$wornFortune(int rank,ItemStack tool,Holder<Enchantment> enchantment,
                                             int baseRank,LootContext context) {
        return enchantment.is(Enchantments.FORTUNE) ? LootLuck.wornFortune(tool,rank,
                context.getParamOrNull(LootContextParams.THIS_ENTITY)) : rank;
    }

    @ModifyVariable(method = "getEntityLootEnchantmentLevel",at = @At("HEAD"),ordinal = 0,argsOnly = true)
    private static int forgebound$attackLooting(int rank,Holder<Enchantment> enchantment,int baseRank,LootContext context) {
        return enchantment.is(Enchantments.LOOTING) ? LootLuck.attackLooting(enchantment,rank,
                context.getParamOrNull(LootContextParams.DAMAGE_SOURCE)) : rank;
    }
}
