package dev.forgebound.equipment;

import dev.forgebound.Forgebound;
import dev.forgebound.material.TraitAction;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.item.ItemStack;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.CriticalHitEvent;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.WeakHashMap;

@EventBusSubscriber(modid = Forgebound.MOD_ID)
final class LifeDrain {
    private static final String PAID = "ForgeboundPaidLifeDrain", OWNER = "ForgeboundLifeDrainOwner";
    private static final Map<ServerPlayer,CriticalStrike> CRITICAL = new WeakHashMap<>();

    private record CriticalStrike(UUID target,ItemStack gear,long tick) {}

    record Shot(Map<ResourceLocation,TriggeredMaterialTraits.Applied> effects,int wear) {
        static final Shot NONE = new Shot(Map.of(),0);

        boolean paid() { return !effects.isEmpty(); }

        void arm(Player user,ItemStack gear,Projectile projectile,boolean primary) {
            if (!paid()) return;
            var data = projectile.getPersistentData();
            var levels = new CompoundTag();
            effects.forEach((id,effect) -> levels.putInt(id.toString(),effect.rank()));
            data.put(PAID,levels);
            data.putUUID(OWNER,user.getUUID());
            TriggeredMaterialTraits.captureFundedDrain(projectile, effects.values());
            if (primary) EquipmentWear.apply(gear,user,wear);
        }
    }

    private LifeDrain() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void markCritical(CriticalHitEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        if (event.isVanillaCritical() && event.isCriticalHit() && event.getTarget() instanceof LivingEntity target
                && EquipmentActions.meleeTool(player.getMainHandItem())) {
            CRITICAL.put(player,new CriticalStrike(target.getUUID(),player.getMainHandItem(),player.serverLevel().getGameTime()));
        } else {
            CRITICAL.remove(player);
        }
    }

    static boolean takeCritical(ServerPlayer player,LivingEntity target,EquipmentActions.Attack attack) {
        if (attack.ranged()) return false;
        var strike = CRITICAL.remove(player);
        return strike != null && strike.target().equals(target.getUUID()) && strike.gear()==attack.gear()
                && strike.tick()==player.serverLevel().getGameTime();
    }

    static Shot prepare(Player user,ItemStack gear,int reservedWear) {
        if (!(user instanceof ServerPlayer player) || player.hasInfiniteMaterials() || gear.getMaxDamage()<=0) return Shot.NONE;
        var paid = new TreeMap<ResourceLocation,TriggeredMaterialTraits.Applied>();
        int budget = gear.isDamageableItem() ? gear.getMaxDamage()-gear.getDamageValue()-reservedWear : Integer.MAX_VALUE;
        int total = 0;
        for (var action : TriggeredMaterialTraits.select(player,gear,TraitAction.Trigger.HIT)) {
            if (action.rule().kind()!=TraitAction.Kind.DRAIN_HEALTH || action.id().isEmpty() || action.amount() <= 0) continue;
            int wear = cost(action.rule(),action.rank());
            if (wear<=0 || wear>budget-total) continue;
            paid.put(action.id().orElseThrow(),action);
            total += wear;
        }
        return paid.isEmpty() ? Shot.NONE : new Shot(Map.copyOf(paid),total);
    }

    static void hit(ServerPlayer player,LivingEntity target,EquipmentActions.Attack attack,
                    float damage,TriggeredMaterialTraits.Applied action,boolean critical) {
        boolean fishing = attack.projectile() instanceof ModularFishingHook;
        // A hook charges wear on the equipped casting tool after damage is dealt.
        apply(player,target,attack.gear(),fishing ? null : attack.projectile(),damage,action,critical || fishing);
    }

    private static void apply(ServerPlayer player,LivingEntity target,ItemStack gear,@Nullable Projectile projectile,
                              float damage,TriggeredMaterialTraits.Applied action,boolean critical) {
        var rule = action.rule();
        var drain = rule.combat().drain();
        if ((projectile==null && drain.meleeCritical() && !critical)
                || drain.excludedTargets().filter(id -> target.getType().is(TagKey.create(Registries.ENTITY_TYPE,id))).isPresent()) return;
        int rank = action.rank();
        int wear = cost(rule,rank);
        if (wear>0 && projectile!=null) {
            var data = projectile.getPersistentData();
            if (action.id().isEmpty() || !data.hasUUID(OWNER) || !data.getUUID(OWNER).equals(player.getUUID())) return;
            rank = Math.min(rank,data.getCompound(PAID).getInt(action.id().orElseThrow().toString()));
            if (rank<=0) return;
            wear = 0;
        }
        if (wear>0 && (!EquipmentContent.isWorkingGear(gear)
                || gear.isDamageableItem() && gear.getMaxDamage()-gear.getDamageValue()<wear)) return;
        double fraction = action.amount() * rank / action.rank();
        float amount = (float)Math.min(rule.combat().health()*rank, damage*fraction);
        float before = player.getHealth();
        if (amount<=0 || before>=player.getMaxHealth()) return;
        player.heal(amount);
        if (wear>0 && player.getHealth()>before) EquipmentWear.apply(gear,player,wear);
    }

    private static int cost(TraitAction rule,int rank) { return Math.min(64,rule.combat().drain().wearPerLevel()*rank); }
}
