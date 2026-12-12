package dev.forgebound.equipment;

import dev.forgebound.material.TraitAction;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.List;

/** A medal uses the shot's original location, even if its owner has moved since firing. */
final class ProjectileMedals {
    private static final String ORIGIN = "ForgeboundArcheryOrigin";
    private static final String CLAIMED = "ForgeboundArcheryPaid";

    private enum Medal {
        PLATINUM(50,"platinum",Items.GOLD_NUGGET,2), GOLD(40,"gold",Items.GOLD_NUGGET,1),
        IRON(30,"iron",Items.IRON_NUGGET,1), COPPER(20,"copper",Items.IRON_NUGGET,1);

        final int range;
        final TagKey<Item> tag;
        final Item fallback;
        final int count;
        Medal(int range,String type,Item fallback,int count) {
            this.range = range;
            tag = TagKey.create(Registries.ITEM,EquipmentContent.id("archery_medals/" + type));
            this.fallback = fallback;
            this.count = count;
        }

        ItemStack prize() {
            return BuiltInRegistries.ITEM.getTag(tag).stream().flatMap(entries -> entries.stream())
                    .map(Holder::value).filter(item -> item != Items.AIR).findFirst()
                    .map(Item::getDefaultInstance).orElseGet(() -> new ItemStack(fallback,count));
        }
    }

    private ProjectileMedals() {}

    static void record(ServerPlayer shooter,Projectile projectile,List<TriggeredMaterialTraits.Applied> effects) {
        if (!(projectile instanceof AbstractArrow arrow) || arrow.pickup != AbstractArrow.Pickup.ALLOWED
                || effects.stream().noneMatch(action -> action.rule().kind() == TraitAction.Kind.OLYMPIC)) return;
        var origin = new CompoundTag();
        origin.putDouble("x",shooter.getX());
        origin.putDouble("y",shooter.getY());
        origin.putDouble("z",shooter.getZ());
        origin.putUUID("owner",shooter.getUUID());
        projectile.getPersistentData().put(ORIGIN,origin);
    }

    static void award(ServerPlayer shooter,Projectile projectile,LivingEntity target,TriggeredMaterialTraits.Applied action,double luck) {
        var persistent = projectile.getPersistentData();
        if (persistent.getBoolean(CLAIMED) || target.getType().getCategory() != MobCategory.MONSTER) return;
        var origin = persistent.getCompound(ORIGIN);
        if (!origin.hasUUID("owner") || !origin.getUUID("owner").equals(shooter.getUUID())) return;
        double metersSquared = target.distanceToSqr(origin.getDouble("x"),origin.getDouble("y"),origin.getDouble("z"));
        for (var medal : Medal.values()) {
            if (metersSquared <= medal.range * medal.range) continue;
            if (MaterialLuck.roll(shooter.getRandom(),Math.min(1,action.rule().chance()*action.rank()),luck)
                    && target.spawnAtLocation(medal.prize()) != null) {
                persistent.putBoolean(CLAIMED,true);
                shooter.serverLevel().playSound(null,shooter.blockPosition(),SoundEvents.PLAYER_LEVELUP,SoundSource.PLAYERS,.8F,1F);
            }
            return;
        }
    }
}
