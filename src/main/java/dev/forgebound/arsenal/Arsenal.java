package dev.forgebound.arsenal;

import java.util.List;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.EquipmentActions;
import dev.forgebound.equipment.GearShotEvent;
import dev.forgebound.equipment.ToolKind;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.EquipmentSlotGroup;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.ItemAttributeModifierEvent;
import net.neoforged.neoforge.common.damagesource.DamageContainer;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.Locale;
import java.util.function.Supplier;

@EventBusSubscriber(modid = dev.forgebound.Forgebound.MOD_ID)
public final class Arsenal {
    public static final String ID = "forgebound_arsenal";
    private static final int OFFENSE_PERCENT = 12, ARMOR_PERCENT = 10;
    private static final String HEAVY_BOLT = ID + ":heavy_bolt";
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);
    private static final DeferredRegister.DataComponents COMPONENTS = DeferredRegister.createDataComponents(Registries.DATA_COMPONENT_TYPE, ID);
    private static final Supplier<DataComponentType<Discipline>> TRAINING = COMPONENTS.registerComponentType("discipline",
            builder -> builder.persistent(StringRepresentable.fromEnum(Discipline::values))
                    .networkSynchronized(ByteBufCodecs.fromCodec(StringRepresentable.fromEnum(Discipline::values))));

    private Arsenal() {}

    public static void register(IEventBus bus) {
        ForgeboundApi.requireCompatible(1, 3);
        ForgeboundApi.registerWorkshopContent(ID, 30);
        ForgeboundApi.registerEquipmentInformation(id("information"), Arsenal::information, Arsenal::reference);
        ForgeboundApi.registerEquipmentListener(id("tower_brace"), new ForgeboundApi.EquipmentListener() {
            @Override public void afterShieldBlock(ForgeboundApi.ShieldBlock context) { towerShield(context); }
        });
        ITEMS.register("field_manual", () -> new FieldManual(new Item.Properties().stacksTo(1)));
        ITEMS.register(bus);
        COMPONENTS.register(bus);
    }

    enum Discipline implements StringRepresentable {
        DUELIST, MARKSMAN, BULWARK;
        @Override public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }
    }

    private static ResourceLocation id(String path) { return ResourceLocation.fromNamespaceAndPath(ID, path); }
    private static Component text(String key, Object... args) { return Component.translatable(ID + "." + key, args); }

    private static boolean working(ItemStack stack, Discipline discipline) {
        return EquipmentContent.isWorkingGear(stack) && stack.get(TRAINING.get()) == discipline;
    }

    /** Existing training contribution, for add-ons sharing the specialization budget. */
    public static double offenseBonus(ItemStack stack,boolean ranged) {
        return working(stack,ranged?Discipline.MARKSMAN:Discipline.DUELIST)?OFFENSE_PERCENT/100.0:0;
    }

    public static double defenseBonus(net.minecraft.world.entity.LivingEntity wearer) {
        return EquipmentActions.armor(wearer).anyMatch(armor->working(armor,Discipline.BULWARK))?ARMOR_PERCENT/100.0:0;
    }

    @SubscribeEvent
    public static void reach(ItemAttributeModifierEvent event) {
        var stack = event.getItemStack();
        if (EquipmentContent.isWorkingGear(stack) && id("halberd").equals(EquipmentContent.gearDefinition(stack))) {
            event.addModifier(Attributes.ENTITY_INTERACTION_RANGE, new AttributeModifier(id("halberd_reach"),
                    1.25, AttributeModifier.Operation.ADD_VALUE), EquipmentSlotGroup.MAINHAND);
        }
    }

    @SubscribeEvent(priority = EventPriority.LOW)
    public static void combat(LivingIncomingDamageEvent event) {
        var attack = EquipmentActions.attack(event.getSource());
        if (attack != null && attack.projectile() instanceof AbstractArrow arrow && arrow.getPersistentData().getBoolean(HEAVY_BOLT)) {
            event.addReductionModifier(DamageContainer.Reduction.ARMOR, (container, reduction) -> reduction * 0.65F);
        }
        if (attack != null && !attack.ranged() && attack.attacker() instanceof net.minecraft.server.level.ServerPlayer
                && working(attack.gear(), Discipline.DUELIST)) {
            event.setAmount(event.getAmount() * (1F + OFFENSE_PERCENT / 100F));
        }
        if (!event.getSource().is(DamageTypeTags.BYPASSES_ARMOR)
                && EquipmentActions.armor(event.getEntity()).anyMatch(armor -> working(armor, Discipline.BULWARK))) {
            event.setAmount(event.getAmount() * (1F - ARMOR_PERCENT / 100F));
        }
    }

    @SubscribeEvent
    public static void shooting(GearShotEvent event) {
        if (id("heavy_crossbow").equals(EquipmentContent.gearDefinition(event.gear()))) {
            event.projectile().getPersistentData().putBoolean(HEAVY_BOLT, true);
        }
        if (working(event.gear(), Discipline.MARKSMAN)) {
            event.projectile().setBaseDamage(event.projectile().getBaseDamage() * (1.0 + OFFENSE_PERCENT / 100.0));
        }
    }

    private static void towerShield(ForgeboundApi.ShieldBlock context) {
        var defender = context.player();
        var shield = context.shield();
        var source = context.source().orElse(null);
        if (!defender.isShiftKeyDown() || !id("tower_shield").equals(EquipmentContent.gearDefinition(shield))
                || source == null || !(source.getDirectEntity() instanceof LivingEntity target) || target == defender) return;
        double force = working(shield, Discipline.BULWARK) ? 0.9 : 0.65;
        target.knockback(force, defender.getX() - target.getX(), defender.getZ() - target.getZ());
    }

    private static Component benefit(ItemStack gear, Discipline discipline) {
        return switch (discipline) {
            case DUELIST -> text("bonus.melee", OFFENSE_PERCENT);
            case MARKSMAN -> text("bonus.ranged", OFFENSE_PERCENT);
            case BULWARK -> EquipmentContent.gearKind(gear).isShield()
                    ? text("bonus.shield") : text("bonus.armor", ARMOR_PERCENT);
        };
    }

    private static List<Component> information(ItemStack stack) {
        if (stack.getItem() instanceof FieldManual) return reference(id("field_manual"));
        var lines = new java.util.ArrayList<>(reference(EquipmentContent.gearDefinition(stack)));
        var discipline = stack.get(TRAINING.get());
        if (discipline != null && EquipmentContent.gearKind(stack) != null) {
            lines.add(text("specialization", text("discipline." + discipline.getSerializedName())));
            lines.add(benefit(stack, discipline));
        }
        return lines;
    }

    private static List<Component> reference(ResourceLocation gear) {
        if (id("field_manual").equals(gear)) return List.of(text("manual_use"));
        if (id("halberd").equals(gear)) return List.of(text("halberd_reach"));
        if (id("heavy_crossbow").equals(gear)) return List.of(text("heavy_crossbow_piercing"));
        if (id("tower_shield").equals(gear)) return List.of(text("tower_brace"));
        return List.of();
    }

    private static final class FieldManual extends Item {
        FieldManual(Properties properties) { super(properties); }

        @Override
        public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
            var manual = player.getItemInHand(hand);
            var gear = player.getItemInHand(hand == InteractionHand.MAIN_HAND ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND);
            var kind = EquipmentContent.isWorkingGear(gear) ? EquipmentContent.gearKind(gear) : null;
            var existing = gear.get(TRAINING.get());
            Discipline discipline;
            if (kind != null && existing != null) discipline = existing;
            else if (kind != null && (kind.isPlateArmor() || id("tower_shield").equals(EquipmentContent.gearDefinition(gear))))
                discipline = Discipline.BULWARK;
            else if (kind != null && kind.isRanged() && kind != ToolKind.ARROW && kind != ToolKind.BOLT) discipline = Discipline.MARKSMAN;
            else if (kind != null && kind.isMeleeWeapon()) discipline = Discipline.DUELIST;
            else {
                if (!level.isClientSide) player.displayClientMessage(text("unsupported"), true);
                return InteractionResultHolder.fail(manual);
            }
            if (player.isShiftKeyDown() || existing != null) {
                if (!level.isClientSide) player.displayClientMessage(text(existing == null ? "preview" : "trained",
                        text("discipline." + discipline.getSerializedName()), benefit(gear, discipline)), true);
                return InteractionResultHolder.sidedSuccess(manual, level.isClientSide);
            }
            if (!level.isClientSide) {
                gear.set(TRAINING.get(), discipline);
                manual.consume(1, player);
                player.displayClientMessage(text("specialization", text("discipline." + discipline.getSerializedName())), true);
            }
            return InteractionResultHolder.sidedSuccess(manual, level.isClientSide);
        }
    }
}
