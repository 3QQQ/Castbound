package dev.forgebound.progression;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.CropHarvest;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.EquipmentActions;
import dev.forgebound.equipment.GearShotEvent;
import dev.forgebound.equipment.HarvestTiers;
import dev.forgebound.material.MaterialReload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.HolderSet;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.Tool;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingShieldBlockEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

@Mod(Progression.ID)
@EventBusSubscriber(modid = Progression.ID)
public final class Progression {
    public static final String ID = "forgebound_progression";
    private static final DeferredRegister.DataComponents COMPONENTS = DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);
    static final Supplier<DataComponentType<Training>> TRAINING = COMPONENTS.registerComponentType("training",
            builder -> builder.persistent(Training.CODEC).networkSynchronized(ByteBufCodecs.fromCodec(Training.CODEC)));
    private static final ModConfigSpec CONFIG;
    private static final Supplier<DataComponentType<java.util.UUID>> LAUNCHER_ID = COMPONENTS.registerComponentType("launcher_id",
            builder -> builder.persistent(net.minecraft.core.UUIDUtil.CODEC).networkSynchronized(net.minecraft.core.UUIDUtil.STREAM_CODEC));
    static final FocusRules FOCUS;
    static boolean workHooks,extendedWorkHooks;
    static final Supplier<DataComponentType<Technique.Study>> STUDY = COMPONENTS.registerComponentType("specialization",
            builder -> builder.persistent(Technique.Study.CODEC).networkSynchronized(ByteBufCodecs.fromCodec(Technique.Study.CODEC)));
    private static final String SHOT_LAUNCHER = ID + ":launcher_id";
    private static final ModConfigSpec.BooleanValue USE_PRESET;
    private static final MaterialReload.Extension<GrowthCurve> CURVE = MaterialReload.registerData(
            ResourceLocation.fromNamespaceAndPath(ID, "growth_curve"), (packs, catalog) -> {
                var entry = packs.read("forgebound/progression_curves", GrowthCurve.CODEC).get(catalog.preset());
                return entry == null ? GrowthCurve.LINEAR : entry.value();
            });
    private static final ModConfigSpec.IntValue BASE, STEP, MAX_LEVEL, MINE_XP, COMBAT_XP, HARVEST_LEVEL, REWARD_INTERVAL;
    static {
        var builder = new ModConfigSpec.Builder();
        USE_PRESET = builder.define("usePresetGrowth", true);
        BASE = builder.defineInRange("firstLevelExperience", 16, 1, 1_000_000);
        STEP = builder.defineInRange("additionalExperiencePerLevel", 8, 0, 1_000_000);
        MAX_LEVEL = builder.defineInRange("maxLevel", 12, 1, 40);
        MINE_XP = builder.defineInRange("experiencePerBlock", 1, 0, 100);
        COMBAT_XP = builder.defineInRange("experiencePerCombatAction", 2, 0, 100);
        HARVEST_LEVEL = builder.defineInRange("harvestPromotionLevel", 3, 1, 40);
        REWARD_INTERVAL = builder.defineInRange("levelsPerModifierSlot", 3, 1, 40);
        FOCUS = new FocusRules(builder);
        CONFIG = builder.build();
        ITEMS.register("training_manual", () -> new Manual(new Item.Properties().stacksTo(1)));
    }

    private static final ResourceLocation TRAINING_ID = ResourceLocation.fromNamespaceAndPath(ID, "training");

    public Progression(IEventBus bus, ModContainer container) {
        ForgeboundApi.requireCompatible(1, 3);
        ForgeboundApi.registerWorkshopContent(ID, 10);
        ForgeboundApi.registerEquipmentInformation(ResourceLocation.fromNamespaceAndPath(ID, "training_information"), Progression::information, Progression::reference);
        // Load data extensions during setup, before the first resource snapshot.
        java.util.Objects.requireNonNull(Technique.PROFILES);
        bus.addListener(StudyBook::packets);
        workHooks = connectWorkshop();
        ITEMS.register(bus);
        COMPONENTS.register(bus);
        EquipmentContent.ignoreAmmoUsageComponent(TRAINING);
        EquipmentContent.ignoreAmmoUsageComponent(STUDY);
        container.registerConfig(ModConfig.Type.SERVER, CONFIG);
        ForgeboundApi.registerEquipmentListener(ResourceLocation.fromNamespaceAndPath(ID, "training"), new ForgeboundApi.EquipmentListener() {
            @Override
            public void afterMelee(ForgeboundApi.Melee context) {
                int xp = combatExperience(context.player(), context.tool(), context.target(), context.damage());
                gain(context.player(), context.tool(), xp, Focus.COMBAT, PathCombat.melee(context, xp));
            }

            @Override
            public void afterArmorDamage(ForgeboundApi.ArmorDamage context) {
                gain(context.player(), context.armor(), COMBAT_XP.get(), Focus.DEFENSE, PathCombat.armor(context));
            }

            @Override
            public void afterShieldBlock(ForgeboundApi.ShieldBlock context) {
                gain(context.player(), context.shield(), COMBAT_XP.get(), Focus.DEFENSE, PathCombat.block(context));
            }
        });
        ForgeboundApi.registerProgression(TRAINING_ID, stack -> {
            var value = reportedTraining(stack);
            return value == null ? java.util.Optional.empty() : java.util.Optional.of(new ForgeboundApi.Progression(
                    displayedRank(value), value.experience, value.practice, value.awarded, value.focus.getSerializedName()));
        });
    }

    private static boolean connectWorkshop() {
        try {
            Class.forName("dev.forgebound.equipment.WorkshopWork", false, Progression.class.getClassLoader());
        } catch (ClassNotFoundException earlierCore) {
            return false;
        }
        try{
            Class.forName("dev.forgebound.equipment.WorkshopWork$Carve",false,Progression.class.getClassLoader());
            Class.forName("dev.forgebound.equipment.WorkshopWork$Ammo",false,Progression.class.getClassLoader());
            extendedWorkHooks=true;
        }catch(ClassNotFoundException previousPreview){
            extendedWorkHooks=false;
        }
        FieldPractice.register();
        return true;
    }

    static Technique.Study study(ItemStack stack) { return stack.get(STUDY.get()); }

    static int stage(ItemStack stack) {
        var state = reportedTraining(stack);
        return state == null || state.practiceBase == 0 ? 0 : FOCUS.stage(state.practice, state.practiceBase,study(stack)!=null);
    }

    static int miningXP() { return MINE_XP.get(); }
    static int combatXP() { return COMBAT_XP.get(); }

    enum Focus implements StringRepresentable {
        NONE, MINER, COMBAT, DEFENSE;

        @Override
        public String getSerializedName() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    record Training(int experience, int practice, int awarded, Focus focus, int level, int next, int practiceBase) {
        static final Training EMPTY = new Training(0, 0, 0, Focus.NONE, -1, 0, 0);
        static final Codec<Training> CODEC = RecordCodecBuilder.create(instance -> instance.group(
                Codec.intRange(0, Integer.MAX_VALUE).fieldOf("experience").forGetter(Training::experience),
                Codec.intRange(0, Integer.MAX_VALUE).fieldOf("practice").forGetter(Training::practice),
                Codec.intRange(0, 40).fieldOf("awarded").forGetter(Training::awarded),
                StringRepresentable.fromEnum(Focus::values).fieldOf("focus").forGetter(Training::focus),
                Codec.intRange(-1, 40).optionalFieldOf("level", -1).forGetter(Training::level),
                Codec.intRange(0, Integer.MAX_VALUE).optionalFieldOf("next_experience", 0).forGetter(Training::next),
                Codec.intRange(0, Integer.MAX_VALUE).optionalFieldOf("practice_base", 0).forGetter(Training::practiceBase)
        ).apply(instance, Training::new));
    }

    static Training get(ItemStack stack) {
        return stack.getOrDefault(TRAINING.get(), Training.EMPTY);
    }

    private static Training reportedTraining(ItemStack stack) {
        var value = stack.get(TRAINING.get());
        var server = net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();
        return value != null && server != null && server.isSameThread() && EquipmentContent.isWorkingGear(stack)
                ? projected(server.overworld(),stack,value) : value;
    }

    static int displayedRank(Training state) {
        if (state.level >= 0) return state.level;
        if (CONFIG.isLoaded()) return rank(GrowthCurve.LINEAR, 0, state.experience).level();
        return GrowthCurve.LINEAR.rank(state.experience, 0, 16, 8, 12, 3).level();
    }

    private static GrowthCurve curve(ServerLevel level, ItemStack stack) {
        if (!USE_PRESET.get() || BASE.get() != 16 || STEP.get() != 8) return GrowthCurve.LINEAR;
        var profile = CURVE.get(level.getServer().getResourceManager());
        return profile.equipmentCurve() && !profile.supports(EquipmentContent.gearKind(stack)) ? GrowthCurve.LINEAR : profile;
    }

    private static GrowthCurve.Rank rank(GrowthCurve curve, double basis, int xp) {
        return curve.rank(xp, basis, BASE.get(), STEP.get(), MAX_LEVEL.get(), REWARD_INTERVAL.get());
    }

    private static int practiceBase(GrowthCurve curve, double basis) {
        return (int)Math.min(Integer.MAX_VALUE, curve.stepCost(basis, BASE.get(), STEP.get(), 0));
    }

    /** The server's effective material acquisition tiers set a floor, even for linear armor/throwing curves. */
    static int selectedBase(ServerLevel level,ItemStack stack,int raw) {
        if(FOCUS.materialTierStep.get()==0 || FOCUS.costScale.get()==0)return raw;
        var equipment=ForgeboundApi.equipment(stack);
        if(equipment.isEmpty() || equipment.get().installedParts().isEmpty())return raw;
        var catalog=MaterialReload.get(level.getServer().getResourceManager());
        double sum=0,weights=0,highest=1;
        for(var part:equipment.get().installedParts()){
            int tier=catalog.acquisitionTier(part.material()).orElse(1);
            int weight=part.role().equals("head") || part.role().equals("plate")?2:1;
            highest=Math.max(highest,tier);
            sum+=tier*weight;
            weights+=weight;
        }
        double effective=(highest+sum/weights)/2;
        double floor=Math.max(FOCUS.minimum.get(),FOCUS.specializationMinimum.get())
                *(1+(effective-1)*FOCUS.materialTierStep.get());
        return Math.max(raw,(int)Math.min(Integer.MAX_VALUE,Math.round(floor/FOCUS.costScale.get())));
    }

    private static void project(ServerLevel level, ItemStack stack) {
        if (!EquipmentContent.isWorkingGear(stack)) return;
        var curve = curve(level, stack);
        if (!stack.has(TRAINING.get()) && curve.initialLevel() == 0) return;
        var state = get(stack);
        var projected = projected(level, stack, state);
        if (!projected.equals(state)) stack.set(TRAINING.get(), projected);
    }

    static Training projected(ServerLevel level, ItemStack stack, Training state) {
        try {
            var curve = curve(level, stack);
            double basis = curve.basis(level, stack, EquipmentContent.gearKind(stack));
            var rank = rank(curve, basis, state.experience);
            int base = practiceBase(curve, basis);
            if(study(stack)!=null)base=selectedBase(level,stack,base);
            return state.level == rank.level() && state.next == rank.next() && state.practiceBase == base ? state
                    : new Training(state.experience, state.practice, state.awarded, state.focus, rank.level(), rank.next(), base);
        } catch (IllegalArgumentException missingPart) {
            return state;
        }
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void dataChanged(net.neoforged.neoforge.event.OnDatapackSyncEvent event) {
        event.getRelevantPlayers().forEach(player -> {
            var items = player.getInventory();
            for (int i = 0; i < items.getContainerSize(); i++) project(player.serverLevel(), items.getItem(i));
        });
    }

    @SubscribeEvent
    public static void equipped(net.neoforged.neoforge.event.entity.living.LivingEquipmentChangeEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) project(player.serverLevel(), event.getTo());
    }

    @SubscribeEvent
    public static void opened(net.neoforged.neoforge.event.entity.player.PlayerContainerEvent.Open event) {
        if (event.getEntity() instanceof ServerPlayer player)
            event.getContainer().slots.forEach(slot -> project(player.serverLevel(), slot.getItem()));
    }

    static int combatExperience(ServerPlayer player, ItemStack stack, net.minecraft.world.entity.LivingEntity target, float damage) {
        if (!curve(player.serverLevel(), stack).equipmentCurve() || COMBAT_XP.get() != 2) return COMBAT_XP.get();
        var kind = EquipmentContent.gearKind(stack);
        int xp = kind.isMeleeWeapon() || kind == dev.forgebound.equipment.ToolKind.SCYTHE || kind == dev.forgebound.equipment.ToolKind.HAMMER
                ? Math.round(damage) : Math.round((damage - 0.1f) / 2);
        return target instanceof net.minecraft.world.entity.animal.Animal ? Math.max(1, xp / 2) : Math.max(0, xp);
    }

    private static void gain(ServerPlayer player, ItemStack stack, int amount, Focus action) {
        gain(player, stack, amount, action, amount);
    }

    static void gain(ServerPlayer player, ItemStack stack, int amount, Focus action, int points) {
        if (player.hasInfiniteMaterials() || (amount <= 0 && points <= 0) || !EquipmentContent.isWorkingGear(stack)) return;
        var current = get(stack);
        int xp = (int) Math.min(Integer.MAX_VALUE, (long) current.experience + amount);
        var profile = curve(player.serverLevel(), stack);
        if (profile.equipmentCurve() && player instanceof net.neoforged.neoforge.common.util.FakePlayer) return;
        double basis;
        try {
            basis = profile.basis(player.serverLevel(), stack, EquipmentContent.gearKind(stack));
        } catch (IllegalArgumentException missingPart) {
            return;
        }
        int base = practiceBase(profile, basis);
        var study = study(stack);
        if(study!=null)base=selectedBase(player.serverLevel(),stack,base);
        if (study == null) points = amount;
        else if (player instanceof net.neoforged.neoforge.common.util.FakePlayer
                || Technique.active(player.serverLevel(), stack) == null) points = 0;
        int trained = action == current.focus && points > 0 ? FOCUS.train(current.practice, points, base,study!=null) : current.practice;
        if (study != null && trained > current.practice && FOCUS.stage(trained, base,true) > study.peak())
            stack.set(STUDY.get(), new Technique.Study(study.path(), study.identity(), FOCUS.stage(trained, base,true)));
        var before = rank(profile, basis, current.experience);
        if (before.next() == 0 && profile.equipmentCurve()) xp = current.experience;
        var after = rank(profile, basis, xp);
        int level = after.level();
        int awarded = current.awarded;
        int earned = Math.min(after.rewards(), awarded + after.rewards() - before.rewards());
        while (awarded < earned && EquipmentContent.rewardModifierSlot(player, stack)) awarded++;
        stack.set(TRAINING.get(), new Training(xp, trained, awarded, current.focus, level, after.next(), base));
        if (level > before.level()) player.displayClientMessage(Component.translatable(ID + ".level_up",
                stack.getHoverName(), level), true);
        else if (FOCUS.stage(trained, base,study!=null) > FOCUS.stage(current.practice, base,study!=null))
            player.displayClientMessage(practiceLine(stack, get(stack)), true);
    }

    static boolean suited(ItemStack tool, BlockState target) {
        return tool.getOrDefault(DataComponents.TOOL, new Tool(List.of(), 1, 0)).rules().stream()
                .anyMatch(rule -> rule.correctForDrops().orElse(false) && target.is(rule.blocks()));
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void mine(BlockEvent.BreakEvent event) {
        if (CropHarvest.isPermissionCheck(event)) return;
        if (event.getPlayer() instanceof ServerPlayer player) {
            var tool = player.getMainHandItem();
            if (event.getState().getDestroySpeed(event.getLevel(), event.getPos()) > 0 && suited(tool, event.getState())
                    && player.hasCorrectToolForDrops(event.getState(), player.level(), event.getPos())) {
                if (study(tool) == null) gain(player, tool, MINE_XP.get(), Focus.MINER);
            }
        }
    }

    @SubscribeEvent
    public static void harvest(PlayerEvent.HarvestCheck event) {
        var tool = event.getEntity().getMainHandItem();
        if (event.canHarvest() || !EquipmentContent.isWorkingGear(tool) || displayedRank(get(tool)) < HARVEST_LEVEL.get()
                || !suited(tool, event.getTargetBlock())) return;
        for (var rule : tool.get(DataComponents.TOOL).rules()) {
            if (rule.correctForDrops().orElse(true) || !(rule.blocks() instanceof HolderSet.Named<Block> denied))
                continue;
            int tier = HarvestTiers.level(denied.key());
            if (tier >= 0 && tier < HarvestTiers.MAX_LEVEL && !event.getTargetBlock().is(HarvestTiers.tag(tier + 1))) {
                event.setCanHarvest(true);
                return;
            }
        }
    }

    @SubscribeEvent
    public static void breakSpeed(PlayerEvent.BreakSpeed event) {
        var stack = event.getEntity().getMainHandItem();
        if (get(stack).focus == Focus.MINER && suited(stack, event.getState()))
            event.setNewSpeed(event.getNewSpeed() * (1 + bonus(stack, Focus.MINER)));
    }

    @SubscribeEvent
    public static void ranged(GearShotEvent event) {
        if (event.player() instanceof ServerPlayer player && !player.hasInfiniteMaterials()) {
            var stack = event.gear();
            if (study(stack) != null) {
                PathCombat.fired(player,event);
                return;
            }
            float extra = bonus(stack, Focus.COMBAT);
            if (extra > 0) event.projectile().setBaseDamage(event.projectile().getBaseDamage() *
                    (1 + SpecializationBalance.offense(stack,true,extra)));
            if (COMBAT_XP.get()==0) return;
            var kind=EquipmentContent.gearKind(stack);
            if ((kind==dev.forgebound.equipment.ToolKind.SHORTBOW || kind==dev.forgebound.equipment.ToolKind.LONGBOW
                    || kind==dev.forgebound.equipment.ToolKind.CROSSBOW) && curve(player.serverLevel(), stack).equipmentCurve()) {
                if (player instanceof net.neoforged.neoforge.common.util.FakePlayer) return;
                var uuid = stack.get(LAUNCHER_ID.get());
                if (uuid == null) {
                    uuid = java.util.UUID.randomUUID();
                    stack.set(LAUNCHER_ID.get(), uuid);
                }
                event.projectile().getPersistentData().putUUID(SHOT_LAUNCHER, uuid);
                return;
            }
            gain(player, stack, COMBAT_XP.get(), Focus.COMBAT);
        }
    }

    @SubscribeEvent
    public static void projectileHit(net.neoforged.neoforge.event.entity.living.LivingDamageEvent.Post event) {
        if (event.getNewDamage() <= 0 || !(event.getSource().getEntity() instanceof ServerPlayer player)
                || !(event.getSource().getDirectEntity() instanceof net.minecraft.world.entity.projectile.AbstractArrow arrow)
                || !arrow.getPersistentData().hasUUID(SHOT_LAUNCHER)) return;
        var uuid = arrow.getPersistentData().getUUID(SHOT_LAUNCHER);
        ItemStack source = ItemStack.EMPTY;
        var inventory = player.getInventory();
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            var stack = inventory.getItem(i);
            if (!uuid.equals(stack.get(LAUNCHER_ID.get()))) continue;
            if (!source.isEmpty()) return;
            source = stack;
        }
        if (!source.isEmpty() && EquipmentContent.isWorkingGear(source) && curve(player.serverLevel(), source).equipmentCurve())
            gain(player, source, combatExperience(player, source, event.getEntity(), event.getNewDamage()), Focus.COMBAT);
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void block(LivingShieldBlockEvent event) {
        if (event.getBlocked() && event.getBlockedDamage() > 0 && event.getEntity() instanceof ServerPlayer player) {
            var shield = player.getUseItem();
            float extra = bonus(shield, Focus.DEFENSE);
            if (extra > 0) event.setBlockedDamage(event.getBlockedDamage() * (1 + extra));
        }
    }

    private static double percent(ItemStack stack, Focus focus, int stage) {
        double max = switch (focus) {
            case MINER -> FOCUS.mining.get();
            case COMBAT -> FOCUS.combat.get();
            case DEFENSE -> EquipmentContent.gearKind(stack).isShield() ? FOCUS.shield.get() : FOCUS.armor.get();
            case NONE -> 0;
        };
        return max * stage / FocusRules.STAGES;
    }

    static float bonus(ItemStack stack, Focus focus) {
        var state = get(stack);
        if (study(stack) != null || state.focus != focus || state.practice == 0 || !EquipmentContent.isWorkingGear(stack)) return 0;
        // Inventory sync carries the basis to clients. Re-evaluate on the server after a part swap.
        var current = reportedTraining(stack);
        if (current.practiceBase == 0) return 0;
        return (float)(percent(stack, focus, FOCUS.stage(current.practice, current.practiceBase)) / 100);
    }

    private static Component practiceLine(ItemStack stack, Training state) {
        var study = study(stack);
        int goal = FOCUS.goal(state.practiceBase,study!=null);
        if (study != null) return Component.translatable(ID + ".specialized", study.path().title(),
                state.practice, goal, FOCUS.stage(state.practice, state.practiceBase,true), FocusRules.STAGES);
        int stage = FOCUS.stage(state.practice, state.practiceBase);
        String effect = state.focus == Focus.DEFENSE && EquipmentContent.gearKind(stack).isShield()
                ? "shield" : state.focus.getSerializedName();
        var amount = java.math.BigDecimal.valueOf(percent(stack, state.focus, stage))
                .setScale(4, java.math.RoundingMode.HALF_UP).stripTrailingZeros().toPlainString();
        return Component.translatable(ID + ".practice", state.practice, goal, stage, FocusRules.STAGES,
                Component.translatable(ID + ".effect." + effect, amount));
    }

    private static Component focusName(Focus focus) {
        return Component.translatable(ID + ".focus." + focus.getSerializedName());
    }

    /** Inspect the effective curve without writing even a projected level to the stack. */
    private static Component inspect(ServerLevel level, Player player, ItemStack stack) {
        var state = projected(level, stack, get(stack));
        int rank = displayedRank(state);
        var progress = state.next > 0
                ? Component.translatable(ID + ".remaining", Math.max(0, state.next - state.experience))
                : Component.translatable(ID + ".cap");
        var detail = Component.translatable(ID + ".inspect", rank, progress, focusName(state.focus));
        if (rank == 0) return detail.append(Component.translatable(ID + ".locked"));
        if (state.focus != Focus.NONE && state.practiceBase > 0)
            detail.append(" · ").append(practiceLine(stack, state));
        if (study(stack) != null) detail.append(Component.translatable(ID + ".price",
                StudyBook.price(player, stack, state), FOCUS.retained(state.practice)));
        return detail;
    }

    private static List<Component> information(ItemStack stack) {
        if (!EquipmentContent.isWorkingGear(stack))
            return reference(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()));
        var value=reportedTraining(stack);
        var training=value==null? Training.EMPTY : value;
        var lines = new java.util.ArrayList<Component>();
        lines.add(Component.translatable(ID + ".training", displayedRank(training), training.experience(), focusName(training.focus())));
        if (training.next > 0) lines.add(Component.translatable(ID + ".next_level", training.next));
        if (training.focus != Focus.NONE && training.practiceBase > 0 && CONFIG.isLoaded())
            lines.add(practiceLine(stack, training));
        return List.copyOf(lines);
    }

    private static List<Component> reference(ResourceLocation definition) {
        return ResourceLocation.fromNamespaceAndPath(ID, "training_manual").equals(definition)
                ? List.of(Component.translatable(ID + ".manual_use")) : List.of();
    }

    private static final class Manual extends Item {
        Manual(Properties properties) {
            super(properties);
        }

        @Override
        public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            var manual = player.getItemInHand(hand);
            var stack = player.getItemInHand(hand == InteractionHand.MAIN_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND);
            if (!EquipmentContent.isWorkingGear(stack)) {
                if (!level.isClientSide) player.displayClientMessage(Component.translatable(ID + ".manual_use"), true);
                return InteractionResultHolder.fail(manual);
            }
            if (player.isShiftKeyDown()) {
                if (level instanceof ServerLevel server) player.displayClientMessage(inspect(server, player, stack), true);
                return InteractionResultHolder.sidedSuccess(manual, level.isClientSide);
            }
            if (player instanceof ServerPlayer server && !StudyBook.open(server, hand))
                return InteractionResultHolder.fail(manual);
            return InteractionResultHolder.sidedSuccess(manual, level.isClientSide);
        }
    }
}
