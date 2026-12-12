package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.PackData;
import dev.forgebound.material.TraitAction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import org.jetbrains.annotations.Nullable;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;

final class SlimeShots {
    record Behavior(float damage,float speed,int bounces,double pull,boolean magic,Optional<TraitAction> impact) {
        static final Codec<Behavior> CODEC = RecordCodecBuilder.<Behavior>create(fields -> fields.group(
                Codec.floatRange(0,16).optionalFieldOf("damage",2f).forGetter(Behavior::damage),
                Codec.floatRange(.1f,3).optionalFieldOf("speed",1.35f).forGetter(Behavior::speed),
                Codec.intRange(0,3).optionalFieldOf("bounces",1).forGetter(Behavior::bounces),
                Codec.doubleRange(0,1.5).optionalFieldOf("pull",0d).forGetter(Behavior::pull),
                Codec.BOOL.optionalFieldOf("magic",false).forGetter(Behavior::magic),
                TraitAction.CODEC.optionalFieldOf("impact").forGetter(Behavior::impact)
        ).apply(fields,Behavior::new)).validate(Behavior::validate);

        private DataResult<Behavior> validate() {
            if (impact.isEmpty()) return DataResult.success(this);
            var action = impact.orElseThrow();
            boolean usable = switch (action.kind()) {
                case FREEZE, IGNITE, STATUS, AREA_DAMAGE -> action.when() == TraitAction.When.ALWAYS;
                default -> false;
            };
            return usable ? DataResult.success(this) : DataResult.error(() -> "Invalid slime projectile impact action");
        }
    }

    private record Rule(Ingredient ingredient,Behavior behavior) {
        private static final Codec<Rule> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Ingredient.CODEC_NONEMPTY.fieldOf("ingredient").forGetter(Rule::ingredient),
                Behavior.CODEC.fieldOf("projectile").forGetter(Rule::behavior)
        ).apply(fields,Rule::new));
    }

    private record Ammo(int address,ItemStack stack,Behavior behavior) {}
    private static MaterialReload.Extension<List<Rule>> rules;

    private SlimeShots() {}

    static void register() {
        rules = MaterialReload.registerData(EquipmentContent.id("slime_projectiles"),(packs,catalog) ->
                packs.read("forgebound/slime_projectiles",Rule.CODEC).values().stream()
                        .sorted(Comparator.comparingInt((PackData.Entry<Rule> entry) -> entry.priority()).reversed()
                                .thenComparing(PackData.Entry::id)).map(PackData.Entry::value).toList());
    }

    @Nullable
    private static Behavior behavior(ServerLevel level,ItemStack stack) {
        if (stack.isEmpty()) return null;
        var data = rules.get(level.getServer().getResourceManager());
        if (data == null) return null;
        for (var rule : data) if (rule.ingredient().test(stack)) return rule.behavior();
        return null;
    }

    static boolean accepts(ServerLevel level,ItemStack stack) { return behavior(level,stack) != null; }

    @Nullable
    private static Ammo stored(ServerLevel level,ItemStack tool,int start) {
        int slots = GearStorage.limits(tool).slime();
        for (int offset = 0; offset < slots; offset++) {
            int index = Math.floorMod(start+offset,slots);
            int address = GearStorage.Section.SLIME.start+index;
            var stack = GearStorage.get(tool,address);
            var behavior = behavior(level,stack);
            if (behavior != null) return new Ammo(address,stack,behavior);
        }
        return null;
    }

    static boolean cycle(ServerPlayer player) {
        if (!GearStorage.canInteract(player)) return false;
        var held = player.getMainHandItem();
        EquipmentTraitStats.refresh(player.serverLevel(),held);
        int selected = held.getOrDefault(EquipmentContent.SLIME_SELECTION.get(),0);
        var current = stored(player.serverLevel(),held,selected);
        if (current == null) return false;
        var next = stored(player.serverLevel(),held,current.address()-GearStorage.Section.SLIME.start+1);
        int index = next.address()-GearStorage.Section.SLIME.start;
        held.set(EquipmentContent.SLIME_SELECTION.get(),index);
        player.getInventory().setChanged();
        player.displayClientMessage(Component.translatable("tooltip.forgebound.slime_ammo_selected",index+1,next.stack().getHoverName()),true);
        return true;
    }

    static boolean fire(ServerPlayer player,ItemStack tool,InteractionHand hand) {
        if (!GearStorage.canInteract(player) || !MaterialUtilities.hands(tool).slimeLauncher()
                || player.getCooldowns().isOnCooldown(tool.getItem())) return false;
        var level = player.serverLevel();
        var ammo = stored(level,tool,tool.getOrDefault(EquipmentContent.SLIME_SELECTION.get(),0));
        if (ammo == null && hand == InteractionHand.MAIN_HAND) {
            var offhand = player.getOffhandItem();
            var behavior = behavior(level,offhand);
            if (behavior != null) ammo = new Ammo(-1,offhand,behavior);
        }
        if (ammo == null) return false;
        boolean pay = !player.hasInfiniteMaterials();
        ItemStack remainder = null;
        if (pay && ammo.address() >= 0) {
            remainder = ammo.stack().copyWithCount(ammo.stack().getCount()-1);
            if (!GearStorage.replace(tool,ammo.address(),ammo.stack(),remainder)) return false;
        }
        var projectile = new SlimeProjectile(level,player,ammo.stack(),ammo.behavior());
        projectile.shootFromRotation(player,player.getXRot(),player.getYRot(),0,ammo.behavior().speed(),1);
        if (!level.addFreshEntity(projectile)) {
            if (remainder != null && !GearStorage.replace(tool,ammo.address(),remainder,ammo.stack()))
                player.getInventory().placeItemBackInInventory(ammo.stack().copyWithCount(1));
            return false;
        }
        if (pay && ammo.address() < 0) ammo.stack().consume(1,player);
        EquipmentWear.apply(tool,player,1);
        player.getCooldowns().addCooldown(tool.getItem(),8);
        player.getInventory().setChanged();
        level.playSound(null,player.blockPosition(),SoundEvents.SLIME_JUMP,SoundSource.PLAYERS,.6f,1.05f);
        return true;
    }
}
