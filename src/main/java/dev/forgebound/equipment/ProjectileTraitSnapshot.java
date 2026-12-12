package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.projectile.ItemSupplier;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;

import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

/** Native traits and ordinary ammunition as they were at launch. */
public record ProjectileTraitSnapshot(Map<ResourceLocation,Integer> levels, ItemStack ammunition,
                                     Map<ResourceLocation,Integer> hitDurations) {
    private static final String DATA = "ForgeboundProjectileTraitSnapshot";
    private static final Codec<ProjectileTraitSnapshot> CODEC = RecordCodecBuilder.create(fields -> fields.group(
            Codec.unboundedMap(ResourceLocation.CODEC,Codec.intRange(1,Integer.MAX_VALUE))
                    .optionalFieldOf("traits",Map.of()).forGetter(ProjectileTraitSnapshot::levels),
            ItemStack.OPTIONAL_CODEC.optionalFieldOf("ammunition",ItemStack.EMPTY).forGetter(ProjectileTraitSnapshot::ammunition),
            Codec.unboundedMap(ResourceLocation.CODEC,Codec.intRange(0,Integer.MAX_VALUE))
                    .optionalFieldOf("hit_durations",Map.of()).forGetter(ProjectileTraitSnapshot::hitDurations)
    ).apply(fields,ProjectileTraitSnapshot::new));

    public ProjectileTraitSnapshot {
        levels = java.util.Collections.unmodifiableMap(new TreeMap<>(levels));
        hitDurations = Map.copyOf(hitDurations);
    }

    public ProjectileTraitSnapshot(Map<ResourceLocation,Integer> levels,ItemStack ammunition) {
        this(levels,ammunition,Map.of());
    }

    static void capture(ServerLevel level,Projectile projectile,ItemStack launcher,ItemStack ammo,
                        Map<ResourceLocation,Integer> launcherTraits,Map<ResourceLocation,Integer> ammoTraits) {
        var traits = new TreeMap<>(launcherTraits);
        ammoTraits.forEach((id,rank) -> traits.merge(id,rank,Math::max));
        var snapshot = new ProjectileTraitSnapshot(traits,projectile instanceof ItemSupplier || traits.isEmpty()
                ? ItemStack.EMPTY : ammo.copyWithCount(1),StockTraits.hitDurations(level,launcher,ammo,launcherTraits,ammoTraits));
        var ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        CODEC.encodeStart(ops,snapshot).result().ifPresent(tag -> projectile.getPersistentData().put(DATA,tag));
    }

    public static Optional<ProjectileTraitSnapshot> read(ServerLevel level,Projectile projectile) {
        var tag = projectile.getPersistentData().get(DATA);
        return tag == null ? Optional.empty() : CODEC.parse(level.registryAccess().createSerializationContext(NbtOps.INSTANCE),tag).result();
    }
}
