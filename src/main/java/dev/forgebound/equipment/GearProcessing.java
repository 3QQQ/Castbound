package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.material.TraitAction;
import dev.forgebound.metallurgy.MetallurgyContent;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;
import net.neoforged.neoforge.fluids.capability.IFluidHandlerItem;

import java.util.Collection;
import java.util.List;

final class GearProcessing {
    record Progress(ResourceLocation recipe,int used,ItemStack stock,ItemStack output) {
        static final Codec<Progress> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                ResourceLocation.CODEC.fieldOf("recipe").forGetter(Progress::recipe),
                Codec.intRange(0,64).fieldOf("used").forGetter(Progress::used),
                ItemStack.OPTIONAL_CODEC.optionalFieldOf("stock",ItemStack.EMPTY).forGetter(Progress::stock),
                ItemStack.OPTIONAL_CODEC.optionalFieldOf("output",ItemStack.EMPTY).forGetter(Progress::output)
        ).apply(fields,Progress::new));

        boolean matches(ItemStack input) {
            return !output.isEmpty() && ItemStack.isSameItemSameComponents(stock,input);
        }

        Progress charge(int count) { return new Progress(recipe,count,stock,output); }
    }

    private GearProcessing() {}

    static void advanceSmelting(ServerPlayer player,ItemStack tool) {
        var world = player.serverLevel();
        var input = GearStorage.get(tool,GearStorage.Section.SMELTING_INPUT.start);
        var key = EquipmentContent.GEAR_SMELTING.get();
        var previous = tool.get(key);
        if (input.isEmpty()) {
            if (previous != null) tool.remove(key);
            return;
        }
        var stock = input.copyWithCount(1);
        var batch = previous;
        if (batch == null || !batch.matches(stock)) {
            var recipe = EquipmentSmelting.resolve(world,new SingleRecipeInput(stock));
            if (recipe == null) {
                if (previous != null) tool.remove(key);
                return;
            }
            // Older saves only recorded the recipe ID and use count.
            int retained = previous != null && previous.stock().isEmpty() && previous.recipe().equals(recipe.recipe()) ? previous.used() : 0;
            batch = new Progress(recipe.recipe(),retained,stock,recipe.stack());
        }
        int used = batch.used()+1;
        int required = GearStorage.limits(tool).smeltingUses();
        if (used < required) {
            tool.set(key,batch.charge(used));
            return;
        }
        var result = batch.output();
        var output = GearStorage.get(tool,GearStorage.Section.SMELTING_OUTPUT.start);
        if (result.isEmpty() || !result.isItemEnabled(world.enabledFeatures()) || result.getCount() > result.getMaxStackSize()
                || !output.isEmpty() && (!ItemStack.isSameItemSameComponents(result,output)
                        || output.getCount()+result.getCount() > output.getMaxStackSize())) {
            tool.set(key,batch.charge(Math.max(0,required-1)));
            return;
        }
        var cooked = result.copyWithCount(result.getCount()+output.getCount());
        GearStorage.store(tool,List.of(new GearStorage.Cell(GearStorage.Section.SMELTING_INPUT,0,true),
                        new GearStorage.Cell(GearStorage.Section.SMELTING_OUTPUT,0,true)),
                List.of(input.copyWithCount(input.getCount()-1),cooked));
        tool.remove(key);
        player.getInventory().setChanged();
    }

    static boolean meltHit(ServerPlayer player,ItemStack tool,LivingEntity target,float damage,TriggeredMaterialTraits.Applied action) {
        var tank = EquipmentTank.handler(tool);
        if (tank == null || !(target.level() instanceof ServerLevel level)) return false;
        var nativeYield = MetallurgyContent.livingMelt(level,target);
        if (nativeYield.isEmpty()) return false;
        int amount = (int)(nativeYield.getAmount()*Math.min(1,action.amount())*Math.min(1,damage/5));
        if (amount <= 0 || fillBatches(tool,tank,nativeYield.copyWithAmount(amount),1) == 0) return false;
        player.getInventory().setChanged();
        return true;
    }

    static void meltDrops(LivingEntity victim, DamageSource source, Collection<ItemEntity> drops) {
        var attack = EquipmentActions.playerAttack(source);
        if (attack == null || !(attack.attacker() instanceof ServerPlayer player) || player.hasInfiniteMaterials()
                || !(victim.level() instanceof ServerLevel level)) return;
        var tool = attack.weaponState();
        if (!EquipmentContent.isWorkingGear(tool)) return;
        double luck = MaterialLuck.attack(player,attack.projectile());
        if (TriggeredMaterialTraits.hitRules(player,attack).stream()
                .noneMatch(action -> action.rule().kind() == TraitAction.Kind.GEAR_MELTING && action.rolls(player,luck))) return;
        var tank = EquipmentTank.handler(tool);
        if (tank == null) return;
        boolean changed = false;
        for (var entries = drops.iterator(); entries.hasNext();) {
            var drop = entries.next();
            var item = drop.getItem();
            var recipe = MetallurgyContent.activeMelting(level,item.copyWithCount(1)).map(entry -> entry.value()).orElse(null);
            if (recipe == null || !MetallurgyContent.canHeatInFoundry(recipe.temperature())) continue;
            int melted = fillBatches(tool,tank,recipe.fluid(),item.getCount());
            if (melted == 0) continue;
            if (melted == item.getCount()) entries.remove();
            else drop.setItem(item.copyWithCount(item.getCount()-melted));
            changed = true;
        }
        if (changed) {
            attack.syncWeaponState();
            player.getInventory().setChanged();
        }
    }

    private static int fillBatches(ItemStack tool,IFluidHandlerItem tank,FluidStack batch,int count) {
        if (batch.isEmpty() || count <= 0) return 0;
        var offered = batch.copyWithAmount((int)Math.min(Integer.MAX_VALUE,(long)batch.getAmount()*count));
        int fit = tank.fill(offered,FluidAction.SIMULATE)/batch.getAmount();
        if (fit <= 0) return 0;
        var before = tool.get(EquipmentContent.TANK_FLUID.get());
        var transfer = batch.copyWithAmount(fit*batch.getAmount());
        if (tank.fill(transfer,FluidAction.EXECUTE) == transfer.getAmount()) return fit;
        EquipmentFluidEffects.restore(tool,before);
        return 0;
    }
}
