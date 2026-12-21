package dev.forgebound.equipment;

import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.TraitAction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.ArrowItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ChargedProjectiles;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.minecraft.util.Unit;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Predicate;

final class RangedUse {
    private static final ResourceKey<DamageType> SHOOTER_DAMAGE = ResourceKey.create(Registries.DAMAGE_TYPE,EquipmentContent.id("prickly_shot"));
    private static final int BALLISTA_WEAR = 3;
    private static final float REFERENCE_BOW_LAUNCH_SPEED = 3F;
    private static final Map<ItemStack,Windup> WINDUPS = new WeakHashMap<>();
    private static final Set<ItemStack> FIRING_CROSSBOWS = Collections.newSetFromMap(new IdentityHashMap<>());
    private RangedUse() {}

    private record Windup(UUID holder, ResourceKey<Level> dimension, InteractionHand hand, int slot,
                          UUID revision, long lastHeldTick) {
        boolean current(ItemStack stack, ServerLevel level, Player player) {
            long gap = level.getGameTime() - lastHeldTick;
            return holder.equals(player.getUUID()) && dimension.equals(level.dimension())
                    && player.isAlive() && !player.isSpectator() && player.getItemInHand(hand) == stack
                    && (hand == InteractionHand.OFF_HAND || slot == player.getInventory().selected)
                    && ToolInteractionEffects.permitsUse(stack,player,hand) && gap >= 0 && gap <= 1
                    && revision.equals(MaterialReload.revision(level.getServer().getResourceManager()));
        }

        Windup heldAt(long tick) { return new Windup(holder,dimension,hand,slot,revision,tick); }
    }

    private record Shot(boolean fired,double shooterDamage) {
        static final Shot NONE = new Shot(false,0);
    }

    private static final class ShotCommit {
        private boolean spawned;
    }

    private record Ammunition(ItemStack stack,int address,boolean equipment,int extraWear) {
        Ammunition(ItemStack stack) { this(stack,-1,false,0); }
        Ammunition(GearStorage.StoredRound stored) { this(stored.stack(),stored.address(),false,0); }
        boolean isEmpty() { return stack.isEmpty(); }
        boolean stored() { return address >= 0; }
    }

    static InteractionResultHolder<ItemStack> use(ModularToolItem item, Level level, Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (level instanceof ServerLevel server) EquipmentTraitStats.refresh(server, stack);
        var kind = item.kind();
        var stats = RangedStats.effective(stack);
        if (stats == null || !EquipmentContent.isWorkingGear(stack)) return InteractionResultHolder.fail(stack);
        if (kind == ToolKind.SHURIKEN && available(stack)) {
            if (level instanceof ServerLevel server && throwRound(server,player,stack,stats.velocity(),stats.spread(),false)) {
                player.getCooldowns().addCooldown(item, 2);
            }
        } else if (kind == ToolKind.JAVELIN && available(stack)) {
            startWindup(stack, player, hand, stats);
        } else if (kind == ToolKind.THROWING_KNIFE && available(stack)) {
            return EquipmentUseTime.start(player,hand,stack) ? InteractionResultHolder.consume(stack) : InteractionResultHolder.fail(stack);
        } else if (kind.isLauncher()) {
            if (kind == ToolKind.CROSSBOW) {
                if (!useCrossbow(item, stack, level, player, hand, stats)) return InteractionResultHolder.fail(stack);
            } else {
                boolean hasAmmo = !ammunition(player, stack, kind).isEmpty();
                var override = EventHooks.onArrowNock(stack, level, player, hand, hasAmmo);
                if (override != null) return override;
                if (!hasAmmo) return InteractionResultHolder.fail(stack);
                return EquipmentUseTime.start(player,hand,stack) ? InteractionResultHolder.consume(stack) : InteractionResultHolder.fail(stack);
            }
        } else return InteractionResultHolder.pass(stack);
        return InteractionResultHolder.sidedSuccess(stack, level.isClientSide);
    }

    private static boolean useCrossbow(ModularToolItem item, ItemStack bow, Level level, Player player, InteractionHand hand,
                                       RangedStats stats) {
        if (!level.isClientSide && FIRING_CROSSBOWS.contains(bow)) return false;
        var charged = bow.getOrDefault(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.EMPTY);
        boolean leftFire = hand == InteractionHand.MAIN_HAND && RangedTraitEffects.get(bow).sinistral();
        if (player.isShiftKeyDown() && (bow.has(EquipmentContent.RANGED_WINDUP.get()) || !charged.isEmpty())) {
            if (!level.isClientSide) unloadCrossbow(player, bow, charged);
            return true;
        }
        if (leftFire && player.isShiftKeyDown()) return false;
        if (leftFire && !charged.isEmpty()) return true;
        if (!charged.isEmpty() && level instanceof ServerLevel server) {
            if (!dischargeCrossbow(item,server,player,bow,charged,stats)) return false;
            if (CrossbowCharge.loaded(bow)) return true;
        }
        if (player.isAlive() && EquipmentContent.isWorkingGear(bow)
                && (level.isClientSide && player.hasInfiniteMaterials() || !ammunition(player, bow, ToolKind.CROSSBOW).isEmpty())) {
            startWindup(bow, player, hand, stats);
            return true;
        }
        return !charged.isEmpty();
    }

    private static void unloadCrossbow(Player player, ItemStack bow, ChargedProjectiles charged) {
        var loaded = charged.getItems();
        var waiting = new ArrayList<ItemStack>();
        for (var bolt : loaded) {
            if (bolt.has(DataComponents.INTANGIBLE_PROJECTILE) && !refundStoredDose(player, bow, bolt)) waiting.add(bolt);
        }
        if (!waiting.isEmpty()) {
            player.displayClientMessage(Component.translatable("tooltip.forgebound.crossbow_coating_return"), true);
            if (waiting.size() == loaded.size()) return;
        }

        cancelWindup(bow);
        if (waiting.isEmpty() || waiting.getFirst() != loaded.getFirst()) CrossbowCharge.unload(bow);
        if (!waiting.isEmpty()) bow.set(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.of(waiting));
        // Commit the loaded state before delivering rounds through cancelable inventory and drop hooks.
        for (var bolt : loaded) {
            if (!bolt.has(DataComponents.INTANGIBLE_PROJECTILE)) refundStoredRound(player, bow, bolt);
        }
    }

    static boolean leftFireReady(Player player) {
        var stack = player.getMainHandItem();
        return !player.isShiftKeyDown() && EquipmentContent.gearKind(stack) == ToolKind.CROSSBOW
                && EquipmentContent.isWorkingGear(stack) && RangedTraitEffects.get(stack).sinistral() && CrossbowCharge.loaded(stack);
    }

    static boolean leftFire(ServerPlayer player) {
        if (!GearStorage.canInteract(player)) return false;
        var crossbow = player.getMainHandItem();
        EquipmentTraitStats.refresh(player.serverLevel(),crossbow);
        if (!leftFireReady(player) || !(crossbow.getItem() instanceof ModularToolItem item)) return false;
        var stats = RangedStats.effective(crossbow);
        if (stats == null) return false;
        return dischargeCrossbow(item,player.serverLevel(),player,crossbow,
                crossbow.getOrDefault(DataComponents.CHARGED_PROJECTILES,ChargedProjectiles.EMPTY),stats);
    }

    private static boolean dischargeCrossbow(ModularToolItem item, ServerLevel level, Player player, ItemStack bow,
                                              ChargedProjectiles charged, RangedStats stats) {
        if (!FIRING_CROSSBOWS.add(bow)) return false;
        try {
            float velocity = (float)Math.min(32,stats.velocity() * CrossbowCharge.velocityFactor(bow));
            var commit = new ShotCommit();
            Shot shot;
            try {
                shot = fireVolley(level, player, bow, charged.getItems().getFirst(), velocity, 0, false, commit);
            } finally {
                if (commit.spawned) CrossbowCharge.fired(level, bow);
            }
            if (!shot.fired()) return false;
            item.applyWear(bow,player,1);
            hurtShooter(level,player,shot.shooterDamage());
            return true;
        } finally {
            FIRING_CROSSBOWS.remove(bow);
        }
    }

    private static Shot fireVolley(ServerLevel level, Player player, ItemStack bow, ItemStack round,
                                   float velocity, float spread, boolean critical) {
        return fireVolley(level,player,bow,round,velocity,spread,critical,null);
    }

    private static Shot fireVolley(ServerLevel level, Player player, ItemStack bow, ItemStack round,
                                   float velocity, float spread, boolean critical, ShotCommit commit) {
        var effects = LaunchEffects.read(player,bow);
        var first = firePrepared(level, player, bow, round, velocity, spread, critical, 0, false, effects, commit);
        if (!first.fired()) return first;
        int sideShots = ammunitionSideShots(player, round);
        boolean crossbow = EquipmentContent.gearKind(bow) == ToolKind.CROSSBOW;
        if (crossbow) {
            int traitShots = 2 * RangedTraitEffects.get(bow).multishot();
            int enchantedShots = EnchantmentHelper.processProjectileCount(level, bow, player, 1) - 1;
            sideShots = Math.max(sideShots, Math.max(traitShots, enchantedShots));
        }
        if (sideShots > 0) {
            var sideRound = round.copy();
            sideRound.set(DataComponents.INTANGIBLE_PROJECTILE, Unit.INSTANCE);
            sideRound.remove(EquipmentContent.PROJECTILE_DOSE.get());
            float angle = crossbow ? Math.max(10F, EnchantmentHelper.processProjectileSpread(level, bow, player, 0F)) : 6F;
            for (int shot = 1; shot <= sideShots; shot++) {
                float offset = angle * ((shot + 1) / 2);
                firePrepared(level, player, bow, sideRound, velocity, spread, critical, shot % 2 == 1 ? -offset : offset, false, effects, null);
            }
        }
        return first;
    }

    private static int ammunitionSideShots(Player user, ItemStack round) {
        if (!(user instanceof ServerPlayer player) || !EquipmentContent.isWorkingGear(round)) return 0;
        int extra = 0;
        double luck = MaterialLuck.stack(player.serverLevel(), round);
        var rules = MaterialReload.traitRules(player.serverLevel().getServer().getResourceManager());
        var parts = EquipmentContent.traitParts(round);
        for (var effect : TriggeredMaterialTraits.select(player, round, TraitAction.Trigger.EQUIPPED)) {
            var rule = effect.rule();
            if (rule.kind() != TraitAction.Kind.MULTISHOT || !rule.scope().ammoMultishot()) continue;
            var id = effect.id().orElseThrow();
            var chance = rule.scope().chanceStat().isEmpty() ? effect.chance()
                    : TriggeredMaterialTraits.fittedChance(rules, round, parts, id, rule, effect.rank());
            if (!MaterialLuck.roll(player.getRandom(), chance, luck)) continue;
            double shots = rule.scope().amountStat().isEmpty() ? rule.equippedAmount(effect.rank())
                    : TriggeredMaterialTraits.fittedAmount(rules, round, parts, id, rule, effect.rank());
            extra = Math.max(extra, (int) shots);
        }
        return Math.min(2, extra);
    }

    private static void startWindup(ItemStack stack, Player player, InteractionHand hand, RangedStats stats) {
        if (!(player.level() instanceof ServerLevel level) || player.getItemInHand(hand) != stack) return;
        var previous = WINDUPS.get(stack);
        if (stack.has(EquipmentContent.RANGED_WINDUP.get()) && previous != null && previous.hand() == hand
                && previous.current(stack,level,player)) return;
        int duration = Math.clamp(stats.drawTicks(stack,player),1,72000);
        WINDUPS.put(stack,new Windup(player.getUUID(),level.dimension(),hand,player.getInventory().selected,
                MaterialReload.revision(level.getServer().getResourceManager()),level.getGameTime()));
        stack.set(EquipmentContent.RANGED_WINDUP.get(),duration);
        stack.set(EquipmentContent.RANGED_WINDUP_TOTAL.get(),duration);
    }

    static void cancelWindup(ItemStack stack) {
        WINDUPS.remove(stack);
        stack.remove(EquipmentContent.RANGED_WINDUP.get());
        stack.remove(EquipmentContent.RANGED_WINDUP_TOTAL.get());
    }

    static void tick(ModularToolItem item, ItemStack stack, ServerLevel level, Player holder) {
        var remaining = stack.get(EquipmentContent.RANGED_WINDUP.get());
        if (remaining == null) return;
        var windup = WINDUPS.get(stack);
        if (windup == null || !EquipmentContent.isWorkingGear(stack) || !windup.current(stack,level,holder)) {
            cancelWindup(stack);
            return;
        }
        if (remaining > 1) {
            WINDUPS.put(stack,windup.heldAt(level.getGameTime()));
            stack.set(EquipmentContent.RANGED_WINDUP.get(), remaining - 1);
            return;
        }
        cancelWindup(stack);
        var ranged = RangedStats.effective(stack);
        if (ranged == null || PickaxeCondition.get(stack).broken()) return;
        if (item.kind() == ToolKind.CROSSBOW) {
            var ammo = ammunition(holder, stack, ToolKind.CROSSBOW);
            if (!ammo.isEmpty() && stack.getOrDefault(DataComponents.CHARGED_PROJECTILES, ChargedProjectiles.EMPTY).isEmpty()) {
                EquipmentTraitStats.refresh(level,ammo.stack());
                boolean conserve = savesAmmo(level, stack, ammo.stack());
                var loaded = prepareRound(holder, ammo.stack(), conserve);
                CrossbowCharge.load(holder, stack, loaded);
                if (!conserve) spend(holder, ammo.stack());
                level.playSound(null, holder.blockPosition(), SoundEvents.CROSSBOW_LOADING_END.value(), SoundSource.PLAYERS, 1F, 1F);
            }
        } else if (item.kind() == ToolKind.JAVELIN && available(stack)) {
            throwRound(level,holder,stack,ranged.velocity(),ranged.spread(),false);
        }
    }

    static void releaseBow(ModularToolItem item, ItemStack bow, ServerLevel level, Player player, int time) {
        var hand = player.getUsedItemHand();
        var kind = item.kind();
        time = EventHooks.onArrowLoose(bow, level, player, time, !ammunition(player,bow,kind).isEmpty());
        if (time < 0 || player.level() != level || !player.isAlive() || player.isSpectator() || player.getUseItem() != bow
                || player.getItemInHand(hand) != bow || !EquipmentContent.isWorkingGear(bow)
                || !ToolInteractionEffects.permitsUse(bow,player,hand)) return;
        EquipmentTraitStats.refresh(level,bow);
        var stats = RangedStats.effective(bow);
        if (stats == null || stats.drawTicks() <= 0) return;
        var ammo = ammunition(player,bow,kind,true);
        float pull = Math.min(1F, (float) time / stats.drawTicks(bow, player));
        if (pull < 0.5F || ammo.isEmpty()) return;
        var stock = ammo.stack();
        if (ammo.equipment()) {
            var heading = Vec3.directionFromRotation(player.getXRot(),player.getYRot());
            float spread = RangedStats.bowSpread(item.kind(),pull,null);
            double injury = RangedTraitEffects.get(bow).shooterDamage();
            if (launchEquipment(level,player,bow,stock,heading,stats.launchVelocity()*pull,spread,pull)) {
                item.applyWear(bow,player,BALLISTA_WEAR);
                hurtShooter(level,player,injury);
            }
            return;
        }
        ItemStack remainder = null;
        ItemStack prepared = null;
        boolean conserve = savesAmmo(level, bow, stock);
        if (ammo.stored() && !player.hasInfiniteMaterials()) {
            if (player.containerMenu instanceof GearStorageMenu) return;
            remainder = stock.copy();
            prepared = prepareRound(player, remainder, conserve);
            if (!conserve) spend(player, remainder);
            if (ItemStack.matches(stock, remainder)) remainder = null;
            else if (!GearStorage.replace(bow,ammo.address(),stock,remainder)) return;
        }
        float spread = RangedStats.bowSpread(item.kind(),pull,RangedStats.effective(stock));
        float velocity = stats.launchVelocity() * pull;
        var shot = prepared == null
                ? fire(level,player,bow,stock,velocity,spread,pull == 1F,conserve,!ammo.stored() && ammo.extraWear() == 0)
                : fireVolley(level, player, bow, prepared, velocity, spread, pull == 1F);
        if (shot.fired()) {
            item.applyWear(bow,player,1 + ammo.extraWear());
            hurtShooter(level,player,shot.shooterDamage());
        } else if (remainder != null && !GearStorage.replace(bow,ammo.address(),remainder,stock)) {
            if (conserve) refundStoredDose(player, bow, prepared);
            else refundStoredRound(player,bow,prepared);
        }
    }

    private static void refundStoredRound(Player player,ItemStack bow,ItemStack stock) {
        var kind = EquipmentContent.gearKind(stock);
        if (kind != null && kind.hasReserve()) {
            if (restoreSupply(player,bow,stock,true)) return;
            stock = ProjectileFluid.unpack(stock);
            stock.setDamageValue(stock.getMaxDamage() - 1);
        } else stock = stock.copyWithCount(1);
        EquipmentDelivery.returnOrDefer(player, stock);
    }

    private static boolean refundStoredDose(Player player, ItemStack bow, ItemStack shot) {
        if (!shot.has(EquipmentContent.PROJECTILE_DOSE.get())) return true;
        var reference = shot.copy();
        reference.remove(DataComponents.INTANGIBLE_PROJECTILE);
        return restoreSupply(player,bow,reference,false);
    }

    static void releaseKnife(ItemStack knife, ServerLevel level, Player player, int time) {
        EquipmentTraitStats.refresh(level,knife);
        var stats = RangedStats.effective(knife);
        if (stats == null || stats.drawTicks() <= 0 || !available(knife)) return;
        int drawTicks = stats.drawTicks(knife, player);
        float progress = Math.clamp((float) time / drawTicks, 0, 1);
        if (progress < 0.6F) return;
        float spread = 10F + (stats.spread() - 10F) * progress;
        throwRound(level,player,knife,stats.velocity(),spread,time >= 1.5F * drawTicks);
    }

    private static Ammunition ammunition(Player player, ItemStack weapon, ToolKind launcher) {
        return ammunition(player,weapon,launcher,false);
    }

    private static Ammunition ammunition(Player player,ItemStack weapon,ToolKind launcher,boolean firing) {
        boolean crossbow = launcher == ToolKind.CROSSBOW;
        var effects = RangedTraitEffects.get(weapon);
        var offhand = player.getOffhandItem();
        if (!crossbow && MaterialUtilities.hands(weapon).ballista() && EquipmentActions.meleeTool(offhand))
            return new Ammunition(offhand,-1,true,0);
        var choice = standardAmmunition(player,weapon,crossbow,!effects.barebow());
        if (!crossbow && effects.crystalWear() > 0 && choice.isEmpty()
                && (player.hasInfiniteMaterials() || weapon.getMaxDamage() - weapon.getDamageValue() >= effects.crystalWear() + 1)) {
            var crystal = effects.crystalRound(firing ? player.getRandom() : null);
            if (!crystal.isEmpty()) {
                crystal.set(DataComponents.INTANGIBLE_PROJECTILE,Unit.INSTANCE);
                return new Ammunition(crystal,-1,false,effects.crystalWear());
            }
        }
        if (!choice.isEmpty() || effects.barebow()) return choice;
        if (crossbow) return new Ammunition(player.hasInfiniteMaterials() && player instanceof ServerPlayer server
                ? creativeBolt(server) : ItemStack.EMPTY);
        boolean infinity = player.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).get(Enchantments.INFINITY)
                .map(enchantment -> weapon.getEnchantmentLevel(enchantment) > 0).orElse(false);
        if (!infinity && !player.hasInfiniteMaterials()) return choice;
        var arrow = new ItemStack(Items.ARROW);
        arrow.set(DataComponents.INTANGIBLE_PROJECTILE, Unit.INSTANCE);
        return new Ammunition(arrow);
    }

    private static Ammunition standardAmmunition(Player player,ItemStack weapon,boolean crossbow,boolean useInventory) {
        if (crossbow) {
            if (player instanceof ServerPlayer server) {
                var offhand=player.getOffhandItem();
                if(EquipmentContent.gearKind(offhand)==ToolKind.BOLT && available(offhand))
                    return new Ammunition(offhand);
                var plan=net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new WorkshopWork.Ammo(server,weapon));
                var inventory=player.getInventory();
                for(int slot=0;slot<36;slot++){
                    var bolt=inventory.getItem(slot);
                    if(EquipmentContent.gearKind(bolt)==ToolKind.BOLT && available(bolt) && plan.preferred(bolt))
                        return new Ammunition(bolt);
                }
            }
            return new Ammunition(inventoryAmmo(player,true));
        }
        var stored = GearStorage.trickArrow(weapon);
        if (stored != null) return new Ammunition(stored);
        if (useInventory) {
            var carried = inventoryAmmo(player,false);
            if (!carried.isEmpty()) return new Ammunition(carried);
        }
        var reserve = GearStorage.bulkArrow(weapon,stack -> stack.getItem() instanceof ArrowItem
                || EquipmentContent.gearKind(stack) == ToolKind.ARROW && available(stack));
        return reserve == null ? new Ammunition(ItemStack.EMPTY) : new Ammunition(reserve);
    }

    private static ItemStack inventoryAmmo(Player player, boolean crossbow) {
        ToolKind expected = crossbow ? ToolKind.BOLT : ToolKind.ARROW;
        Predicate<ItemStack> modular = stack -> EquipmentContent.gearKind(stack) == expected && available(stack);
        Predicate<ItemStack> vanilla = stack -> !crossbow && stack.getItem() instanceof ArrowItem;
        var offhand = player.getOffhandItem();
        if (modular.test(offhand) || vanilla.test(offhand)) return offhand;
        var ammo = ammunitionIn(player, 0, 9, modular, vanilla);
        if (ammo.isEmpty()) ammo = ammunitionIn(player, 9, 36, modular, vanilla);
        return ammo;
    }

    private static ItemStack creativeBolt(ServerPlayer player) {
        var resources = player.server.getResourceManager();
        var core = BoltCastingDefaults.partId(EquipmentContent.id("iron_element_reference"), EquipmentContent.id("oak_white_12pct"));
        var feather = EquipmentContent.id("feather_fletching");
        var head = MaterialReload.part(resources, core);
        var tail = MaterialReload.part(resources, feather);
        if (head == null || tail == null) return ItemStack.EMPTY;
        var definition = MaterialReload.toolForHead(resources, core, head.model());
        if (definition == null) return ItemStack.EMPTY;
        return ToolAssembly.assembleExample(player, definition, ToolKind.BOLT,
                List.of(new ToolPart(core, head, true), new ToolPart(feather, tail, true)));
    }

    private static ItemStack ammunitionIn(Player player, int start, int end, Predicate<ItemStack> modular, Predicate<ItemStack> vanilla) {
        ItemStack ordinary = ItemStack.EMPTY;
        for (int slot = start; slot < end; slot++) {
            var stack = player.getInventory().getItem(slot);
            if (modular.test(stack)) return stack;
            if (ordinary.isEmpty() && vanilla.test(stack)) ordinary = stack;
        }
        return ordinary;
    }

    private static ItemStack find(Player player, Predicate<ItemStack> filter) {
        var offhand = player.getOffhandItem();
        if (filter.test(offhand)) return offhand;
        var inventory = player.getInventory();
        for (int slot = 0; slot < 36; slot++) {
            var candidate = inventory.getItem(slot);
            if (filter.test(candidate)) return candidate;
        }
        return ItemStack.EMPTY;
    }

    private static boolean available(ItemStack stack) {
        return stack.has(EquipmentContent.RANGED_STATS.get()) && EquipmentContent.isWorkingGear(stack)
                && stack.getDamageValue() < stack.getMaxDamage();
    }

    private static void spend(Player player, ItemStack source) {
        if (player.hasInfiniteMaterials()) return;
        if (source.getItem() instanceof ModularToolItem tool && tool.kind().hasReserve()) {
            source.setDamageValue(source.getDamageValue() + 1);
        } else {
            source.shrink(1);
        }
    }

    private static boolean savesAmmo(ServerLevel level, ItemStack launcher, ItemStack stock) {
        return EnchantmentHelper.processAmmoUse(level, launcher, stock, 1) == 0;
    }

    private static ItemStack prepareRound(Player player, ItemStack stock, boolean conserve) {
        var round = ProjectileFluid.prepare(player, stock);
        if (round == stock) round = stock.copyWithCount(1);
        if (conserve || player.hasInfiniteMaterials()) round.set(DataComponents.INTANGIBLE_PROJECTILE, Unit.INSTANCE);
        return round;
    }

    static boolean recover(Player player, ItemStack reference) {
        if (!(reference.getItem() instanceof ModularToolItem tool) || !tool.kind().hasReserve()) return false;
        return restoreSupply(player,ItemStack.EMPTY,reference,true);
    }

    private static boolean restoreSupply(Player player, ItemStack preferred, ItemStack reference, boolean restoreRound) {
        var identity = new ReserveIdentity(normalizeReserve(reference),externalCapacity(reference));
        Predicate<ItemStack> accepts = candidate -> (!restoreRound || candidate.getDamageValue() > 0)
                && identity.matches(candidate) && ProjectileFluid.returnDose(candidate.copy(),reference,FluidAction.SIMULATE);
        if (!preferred.isEmpty() && restoreBulkSupply(player,preferred,reference,restoreRound,accepts)) return true;
        var match = find(player, accepts);
        if (!match.isEmpty() && ProjectileFluid.returnDose(match,reference,FluidAction.EXECUTE)) {
            if (restoreRound) match.setDamageValue(match.getDamageValue() - 1);
            player.getInventory().setChanged();
            return true;
        }
        var offhand = player.getOffhandItem();
        if (offhand != preferred && restoreBulkSupply(player,offhand,reference,restoreRound,accepts)) return true;
        for (var weapon : player.getInventory().items)
            if (weapon != preferred && restoreBulkSupply(player,weapon,reference,restoreRound,accepts)) return true;
        return false;
    }

    private static boolean restoreBulkSupply(Player player, ItemStack weapon, ItemStack reference,
                                             boolean restoreRound, Predicate<ItemStack> accepts) {
        if (!weapon.has(EquipmentContent.STORED_ITEMS.get())) return false;
        if (player.level() instanceof ServerLevel level) EquipmentTraitStats.refresh(level,weapon);
        var round = GearStorage.bulkArrow(weapon,accepts);
        if (round == null) return false;
        var restored = round.stack().copy();
        if (!ProjectileFluid.returnDose(restored,reference,FluidAction.EXECUTE)) return false;
        if (restoreRound) restored.setDamageValue(restored.getDamageValue() - 1);
        return GearStorage.replace(weapon,round.address(),round.stack(),restored);
    }

    private record ReserveIdentity(ItemStack reference, long addedCapacity) {
        boolean matches(ItemStack candidate) {
            return !candidate.isEmpty() && reference.getItem() == candidate.getItem() && !PickaxeCondition.get(candidate).broken()
                    && addedCapacity == externalCapacity(candidate)
                    && ItemStack.isSameItemSameComponents(reference,normalizeReserve(candidate));
        }
    }

    private static ItemStack normalizeReserve(ItemStack stack) {
        var copy = stack.copy();
        copy.setDamageValue(0);
        copy.remove(DataComponents.MAX_DAMAGE);
        // Only the copy is compared. The live reserve keeps its current calculated properties.
        for (var component : List.of(EquipmentContent.PICKAXE_CONDITION,EquipmentContent.BASE_DURABILITY,
                EquipmentContent.AMMO_BASE_DURABILITY,EquipmentContent.TRAIT_BONUSES,EquipmentContent.MATERIAL_UTILITIES,
                EquipmentContent.MATERIAL_SLOTS,EquipmentContent.RANGED_STATS,EquipmentContent.RANGED_TRAIT_EFFECTS,
                EquipmentContent.EQUIPMENT_TRAITS,EquipmentContent.TANK_PROFILE,EquipmentContent.TANK_FLUID,
                EquipmentContent.PROJECTILE_DOSE,EquipmentContent.RANGED_WINDUP,EquipmentContent.RANGED_WINDUP_TOTAL,
                EquipmentContent.ACTIVE_CHARGE)) copy.remove(component.get());
        EquipmentTraitStats.clearMaterialProtection(copy);
        clearAmmoUsageState(copy);
        return copy;
    }

    private static long externalCapacity(ItemStack stack) {
        return stack.getMaxDamage() - ClassicExtras.maximumDurability(stack, ClassicExtras.baseDurability(stack));
    }

    private static void clearAmmoUsageState(ItemStack stack) {
        EquipmentContent.AMMO_USAGE_COMPONENTS.forEach(component -> stack.remove(component.get()));
        // A level-up can change free slots during flight without installing a modifier.
        var classic = ClassicModifiers.get(stack).withRemainingSlots(0);
        if (classic.equals(ClassicModifiers.EMPTY)) stack.remove(EquipmentContent.CLASSIC_MODIFIERS.get());
        else stack.set(EquipmentContent.CLASSIC_MODIFIERS.get(), classic);
        var diamond = stack.get(EquipmentContent.DIAMOND_UPGRADE.get());
        if (diamond != null) stack.set(EquipmentContent.DIAMOND_UPGRADE.get(), new DiamondUpgrade(0, diamond.raiseHarvestLevel()));
    }

    private static boolean throwRound(ServerLevel level,Player player,ItemStack ammunition,float speed,float spread,boolean critical) {
        boolean conserve = EnchantmentHelper.processDurabilityChange(level, ammunition, 1) == 0;
        var shot = fire(level,player,ammunition,ammunition,speed,spread,critical,conserve,true);
        if (!shot.fired()) return false;
        hurtShooter(level,player,shot.shooterDamage());
        return true;
    }

    private static void hurtShooter(ServerLevel level,Player player,double damage) {
        if (damage <= 0 || player.hasInfiniteMaterials()) return;
        var type = level.registryAccess().registryOrThrow(Registries.DAMAGE_TYPE).getHolderOrThrow(SHOOTER_DAMAGE);
        player.hurt(new DamageSource(type),(float)damage);
    }

    private static Shot fire(ServerLevel level, Player player, ItemStack launcher, ItemStack ammo,
                             float velocity, float spread, boolean critical, boolean conserve, boolean usesReserve) {
        EquipmentTraitStats.refresh(level,ammo);
        boolean paid = usesReserve && !conserve && !player.hasInfiniteMaterials();
        var original = paid ? ammo.copy() : ItemStack.EMPTY;
        var contents = ammo.get(EquipmentContent.TANK_FLUID.get());
        var prepared = prepareRound(player, ammo, conserve);
        if (paid) spend(player,ammo);
        var debit = paid ? ammo.copy() : ItemStack.EMPTY;
        var commit = new ShotCommit();
        try {
            return launcher == ammo ? firePrepared(level, player, launcher, prepared, velocity, spread, critical, 0, true,
                    LaunchEffects.NONE,commit) : fireVolley(level, player, launcher, prepared, velocity, spread, critical,commit);
        } finally {
            if (!commit.spawned) {
                if (paid) refundFailedShot(player,launcher,ammo,original,debit,prepared);
                else if (prepared.has(EquipmentContent.PROJECTILE_DOSE.get())) EquipmentFluidEffects.restore(ammo,contents);
            }
        }
    }

    private static void refundFailedShot(Player player, ItemStack launcher, ItemStack ammo, ItemStack original,
                                         ItemStack debit, ItemStack prepared) {
        var inventory = player.getInventory();
        if (ItemStack.matches(ammo,debit) && (player.getOffhandItem() == ammo || inventory.items.stream().anyMatch(stack -> stack == ammo))) {
            ammo.setCount(original.getCount());
            if (original.has(DataComponents.DAMAGE)) ammo.setDamageValue(original.getDamageValue());
            EquipmentFluidEffects.restore(ammo,original.get(EquipmentContent.TANK_FLUID.get()));
            inventory.setChanged();
        } else refundStoredRound(player,launcher,prepared);
    }

    static boolean launchEquipment(ServerLevel level,Player player,ItemStack launcher,ItemStack gear,
                                   Vec3 direction,float speed,float spread,float charge) {
        var hand = launcher.isEmpty() ? InteractionHand.MAIN_HAND : InteractionHand.OFF_HAND;
        return launchEquipment(level, player, launcher, gear, hand, direction, speed, spread, charge);
    }

    static boolean launchDagger(ServerLevel level, Player player, ItemStack dagger, InteractionHand hand) {
        var aim = Vec3.directionFromRotation(Math.max(-90F, player.getXRot() - 20F), player.getYRot());
        return launchEquipment(level, player, ItemStack.EMPTY, dagger, hand, aim, 1.5F, 0, 1);
    }

    private static boolean launchEquipment(ServerLevel level, Player player, ItemStack launcher, ItemStack gear,
                                           InteractionHand hand, Vec3 direction, float speed, float spread, float charge) {
        EquipmentTraitStats.refresh(level,gear);
        if (!EquipmentActions.meleeTool(gear)) return false;
        var effects = RangedTraitEffects.get(launcher.isEmpty() && EquipmentContent.gearKind(gear) == ToolKind.DAGGER ? gear : launcher);
        var source = launcher.isEmpty() ? gear : launcher;
        double acceleration = contextualVelocity(player,source,launcher.isEmpty() ? ItemStack.EMPTY : gear,effects.velocity());
        float launchSpeed = (float)Math.min(32,speed*(1+acceleration));
        if (!(launchSpeed > 0)) return false;
        var projectile = new ModularProjectile(level,player,ProjectileFluid.prepare(player,gear),
                source);
        if (!launcher.isEmpty() || EquipmentContent.gearKind(gear) != ToolKind.DAGGER) {
            projectile.markCarriedGear(RangedTraitEffects.carriedFins(level,gear));
        }
        projectile.rememberThrowSlot(player,hand == InteractionHand.OFF_HAND);
        projectile.pickup = player.hasInfiniteMaterials() ? AbstractArrow.Pickup.CREATIVE_ONLY : AbstractArrow.Pickup.ALLOWED;
        int harvestTicks = MaterialUtilities.hands(source).throwHarvestTicks();
        // A bow's launch speed already includes the actual draw fraction.
        projectile.setThrowHarvestTicks((int)(harvestTicks*(launcher.isEmpty() ? charge : launchSpeed)));
        if (!launcher.isEmpty()) projectile.setCarriedDamageScale(launchSpeed/REFERENCE_BOW_LAUNCH_SPEED);
        projectile.shoot(direction.x,direction.y,direction.z,launchSpeed,(float)(spread*effects.spread()));
        if (!level.addFreshEntity(projectile)) return false;
        gear.consume(1,player);
        MagneticEffect.captureFlight(player,projectile);
        var eventSource = launcher.isEmpty() ? projectile.carriedItem() : launcher;
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new GearShotEvent(player,eventSource,projectile,projectile.getItem()));
        if (launcher.isEmpty()) projectile.syncCarriedItem();
        int launcherWear = EquipmentGlow.shotWear(player,launcher);
        var launchDrain = LifeDrain.prepare(player,launcher,launcherWear+BALLISTA_WEAR);
        if (launcherWear > 0) {
            EquipmentGlow.armShot(player,launcher,projectile,launcherWear,true);
        } else {
            var carried = projectile.carriedItem();
            int carriedWear = EquipmentGlow.shotWear(player,carried);
            if (carriedWear > 0) {
                EquipmentGlow.armShot(player,carried,projectile,carriedWear,true);
                projectile.syncCarriedItem();
            }
        }
        if (launchDrain.paid()) {
            launchDrain.arm(player,launcher,projectile,true);
        } else {
            var carried = projectile.carriedItem();
            var carriedDrain = LifeDrain.prepare(player,carried,1);
            carriedDrain.arm(player,carried,projectile,true);
            if (carriedDrain.paid()) projectile.syncCarriedItem();
        }
        if (launcher.isEmpty() && EquipmentContent.gearKind(projectile.carriedItem()) == ToolKind.DAGGER)
            hurtShooter(level,player,effects.shooterDamage());
        if (!launcher.isEmpty())
            level.playSound(null,player.blockPosition(),SoundEvents.ARROW_SHOOT,SoundSource.PLAYERS,1,1);
        return true;
    }

    private record LaunchEffects(int glow,LifeDrain.Shot drain) {
        static final LaunchEffects NONE = new LaunchEffects(0,LifeDrain.Shot.NONE);

        static LaunchEffects read(Player player,ItemStack launcher) {
            int glow = EquipmentGlow.shotWear(player,launcher);
            return new LaunchEffects(glow,LifeDrain.prepare(player,launcher,glow+1));
        }
    }

    private static Shot firePrepared(ServerLevel level, Player player, ItemStack launcher, ItemStack ammo,
                                     float velocity, float spread, boolean critical, float yawOffset, boolean thrown,
                                     LaunchEffects paid, ShotCommit commit) {
        EquipmentTraitStats.refresh(level,ammo);
        var ammoEffects = RangedTraitEffects.launchAmmo(level,launcher,thrown ? launcher : ammo);
        var launcherEffects = thrown ? RangedTraitEffects.NONE : RangedTraitEffects.get(launcher);
        AbstractArrow projectile;
        if (ammo.getItem() instanceof ArrowItem arrow) {
            projectile = arrow.createArrow(level, ammo.copyWithCount(1), player, launcher);
        } else if (ammo.has(DataComponents.INTANGIBLE_PROJECTILE) && launcherEffects.isCrystalRound(ammo)) {
            projectile = new ModularProjectile(level,player,ammo,launcher,ammoEffects);
            projectile.setBaseDamage(2);
        } else {
            var stats = RangedStats.effective(ammo);
            if (stats == null) return Shot.NONE;
            projectile = new ModularProjectile(level, player, ammo, launcher, ammoEffects);
            projectile.setBaseDamage(stats.damage()*(1+EquipmentTraitStats.get(ammo).attack()));
        }
        double damage = ammoEffects.damage() + launcherEffects.damage();
        if (damage > 0) projectile.setBaseDamage(projectile.getBaseDamage() + damage);
        double acceleration = contextualVelocity(player,launcher,thrown ? ItemStack.EMPTY : ammo,
                Math.clamp(ammoEffects.velocity()+launcherEffects.velocity(),-.75,2));
        float speed = (float)Math.min(32,velocity * (1 + acceleration));
        double scatter = ammoEffects.spread() * launcherEffects.spread();
        float accuracy = (float)(spread == 0 ? Math.max(0,scatter - 1) : spread * scatter);
        projectile.pickup = player.hasInfiniteMaterials() || ammo.has(DataComponents.INTANGIBLE_PROJECTILE)
                ? AbstractArrow.Pickup.CREATIVE_ONLY : AbstractArrow.Pickup.ALLOWED;
        if (EquipmentContent.gearKind(launcher) == ToolKind.CROSSBOW) CrossbowCharge.markShot(projectile, launcher);
        projectile.setCritArrow(critical);
        int knockback = ClassicCombatModifiers.get(launcher).units(ClassicCombatModifiers.Kind.KNOCKBACK);
        if (knockback > 0 && !thrown) projectile.getPersistentData().putInt(ClassicCombatModifiers.LAUNCH_KNOCKBACK, knockback);
        projectile.shootFromRotation(player, player.getXRot(), player.getYRot() + yawOffset, 0F, speed, accuracy);
        if (!level.addFreshEntity(projectile)) return Shot.NONE;
        if (commit != null) commit.spawned = true;
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new GearShotEvent(player,launcher,projectile,ammo));
        EquipmentGlow.armShot(player,launcher,projectile,paid.glow(),yawOffset==0);
        paid.drain().arm(player,launcher,projectile,yawOffset==0);
        if (yawOffset == 0) {
            var sound = launcher.getItem() instanceof ModularToolItem item && item.kind() == ToolKind.CROSSBOW
                    ? SoundEvents.CROSSBOW_SHOOT : SoundEvents.ARROW_SHOOT;
            level.playSound(null, player.blockPosition(), sound, SoundSource.PLAYERS, 1F, 1F);
        }
        return new Shot(true,Math.max(ammoEffects.shooterDamage(),launcherEffects.shooterDamage()));
    }

    private static double contextualVelocity(Player player,ItemStack launcher,ItemStack ammo,double base) {
        double bonus = player instanceof ServerPlayer server ? EquippedMaterialTraits.projectileVelocity(server,launcher,ammo) : 0;
        return bonus == 0 ? base : Math.clamp(base+bonus,-.75,2);
    }
}
