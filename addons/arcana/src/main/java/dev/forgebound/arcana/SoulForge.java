package dev.forgebound.arcana;

import com.mojang.serialization.MapCodec;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.EquipmentContent;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.ItemInteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

final class SoulForge extends Block {
    private static final MapCodec<SoulForge> CODEC = simpleCodec(SoulForge::new);

    SoulForge(Properties properties) { super(properties); }

    @Override public MapCodec<SoulForge> codec() { return CODEC; }

    @Override protected ItemInteractionResult useItemOn(ItemStack material, BlockState block, Level level, BlockPos pos,
                                                       Player player, InteractionHand hand, BlockHitResult hit) {
        if (hand != InteractionHand.MAIN_HAND) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        var catalyst = player.getOffhandItem();
        if (material.is(Arcana.ASTRAL.get()) && catalyst.is(Arcana.SOUL_SEAL.get())) {
            if (player instanceof ServerPlayer server && !forge(server, material, catalyst)) return ItemInteractionResult.FAIL;
            return ItemInteractionResult.sidedSuccess(level.isClientSide);
        }
        if (!EquipmentContent.isWorkingGear(material)) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        var kind = EquipmentContent.gearKind(material);
        if (kind.isRanged() || kind.isPlateArmor() || kind.isShield()) return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        var mana = material.get(Arcana.MANA.get());
        if (catalyst.is(Arcana.RUNE.get()) && mana == null) {
            if (!level.isClientSide) {
                catalyst.consume(1, player);
                material.set(Arcana.MANA.get(), 0);
            }
        } else if (catalyst.is(Arcana.DUST.get()) && mana != null && mana <= Arcana.MAX_MANA - 12) {
            if (!level.isClientSide) {
                catalyst.consume(1, player);
                material.set(Arcana.MANA.get(), mana + 12);
            }
        } else return ItemInteractionResult.PASS_TO_DEFAULT_BLOCK_INTERACTION;
        return ItemInteractionResult.sidedSuccess(level.isClientSide);
    }

    private boolean forge(ServerPlayer player, ItemStack material, ItemStack catalyst) {
        if (!player.hasInfiniteMaterials() && player.experienceLevel < 2) {
            player.displayClientMessage(Arcana.text("requires_levels"), true);
            return false;
        }
        var result = ForgeboundApi.catalog(player.serverLevel()).partStack(Arcana.id("soulforged_pickaxe_head"));
        if (result.isEmpty()) return false;
        material.consume(1, player);
        catalyst.consume(1, player);
        if (!player.hasInfiniteMaterials()) player.giveExperienceLevels(-2);
        player.getInventory().placeItemBackInInventory(result.orElseThrow());
        return true;
    }
}
