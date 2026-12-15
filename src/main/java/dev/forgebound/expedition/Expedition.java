package dev.forgebound.expedition;

import net.minecraft.world.item.ItemStack;
import dev.forgebound.api.v1.ForgeboundApi;
import java.util.function.Supplier;
import net.minecraft.core.registries.Registries;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.ArmorMaterials;
import net.minecraft.world.item.ElytraItem;
import net.minecraft.world.item.Item;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.living.LivingIncomingDamageEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import java.util.List;

@EventBusSubscriber(modid = dev.forgebound.Forgebound.MOD_ID)
public final class Expedition {
    static final String ID = "forgebound_expedition";
    static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(ID);
    private static final DeferredRegister<ArmorMaterial> ARMOR = DeferredRegister.create(Registries.ARMOR_MATERIAL, ID);
    static final DeferredRegister.DataComponents COMPONENTS = DeferredRegister.createDataComponents(
            Registries.DATA_COMPONENT_TYPE, ID);

    static final Supplier<DataComponentType<GlobalPos>> WAYPOINT = COMPONENTS.registerComponentType("waypoint",
            builder -> builder.persistent(GlobalPos.CODEC).networkSynchronized(ByteBufCodecs.fromCodec(GlobalPos.CODEC)));
    static final Supplier<Item> COMPASS = ITEMS.register("survey_compass", () -> new SurveyCompass(new Item.Properties().stacksTo(1)));
    static final Supplier<Item> GLIDER = ITEMS.register("travel_glider", () -> new ElytraItem(new Item.Properties().durability(256)));
    private static final net.minecraft.core.Holder<ArmorMaterial> EXPLORER_LEATHER = ARMOR.register("explorer_leather", () -> {
        var leather = ArmorMaterials.LEATHER.value();
        return new ArmorMaterial(leather.defense(), leather.enchantmentValue(), leather.equipSound(),
                leather.repairIngredient(), List.of(new ArmorMaterial.Layer(ResourceLocation.fromNamespaceAndPath(ID, "explorer_leather"))),
                leather.toughness(), leather.knockbackResistance());
    });
    static final Supplier<Item> BOOTS = ITEMS.register("climbing_boots", () -> new ArmorItem(EXPLORER_LEATHER,
            ArmorItem.Type.BOOTS, new Item.Properties().durability(128)));
    static final Supplier<Item> HOOD = ITEMS.register("explorer_hood", () -> new ArmorItem(EXPLORER_LEATHER,
            ArmorItem.Type.HELMET, new Item.Properties().durability(128)));
    static final Supplier<Item> RATION = ITEMS.register("trail_ration", () -> new Item(new Item.Properties().food(
            new FoodProperties.Builder().nutrition(6).saturationModifier(0.6F)
                    .effect(() -> new MobEffectInstance(MobEffects.MOVEMENT_SPEED, 600), 1.0F).build())));

    private Expedition() {}

    public static void register(IEventBus bus) {
        ForgeboundApi.requireCompatible(1, 3);
        ForgeboundApi.registerWorkshopContent(ID, 70);
        ForgeboundApi.registerEquipmentInformation(ResourceLocation.fromNamespaceAndPath(ID, "information"), Expedition::information, Expedition::reference);
        ARMOR.register(bus);
        ITEMS.register(bus);
        COMPONENTS.register(bus);
    }

    @SubscribeEvent
    public static void travel(PlayerTickEvent.Post event) {
        var player = event.getEntity();
        var boots = player.getItemBySlot(EquipmentSlot.FEET);
        if (boots.is(BOOTS.get()) && player.isShiftKeyDown() && player.horizontalCollision
                && !player.isInWaterOrBubble() && !player.isFallFlying() && !player.getAbilities().flying
                && !player.isSpectator()) {
            var face = player.getDirection();
            BlockPos front = player.blockPosition().relative(face);
            if (player.level().getBlockState(front).isFaceSturdy(player.level(), front, face.getOpposite())) {
                var velocity = player.getDeltaMovement();
                player.setDeltaMovement(velocity.x, Math.max(0.19, velocity.y), velocity.z);
                player.resetFallDistance();
                if (!player.level().isClientSide && player.tickCount % 20 == 0 && !player.getAbilities().instabuild) {
                    boots.hurtAndBreak(1, player, EquipmentSlot.FEET);
                }
            }
        }
        if (!player.level().isClientSide && player.tickCount % 20 == 0 && player.isUnderWater()
                && player.getItemBySlot(EquipmentSlot.HEAD).is(HOOD.get())) {
            player.addEffect(new MobEffectInstance(MobEffects.WATER_BREATHING, 45, 0, true, false));
        }
    }

    @SubscribeEvent
    public static void insulate(LivingIncomingDamageEvent event) {
        if (event.getSource().is(DamageTypeTags.IS_FREEZING) && event.getEntity() instanceof net.minecraft.world.entity.player.Player
                && event.getEntity().getItemBySlot(EquipmentSlot.HEAD).is(HOOD.get())) {
            event.setAmount(event.getAmount() * 0.5F);
        }
    }

    private static List<Component> information(ItemStack stack) {
        return reference(net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()));
    }

    private static List<Component> reference(ResourceLocation id) {
        if (!ID.equals(id.getNamespace())) return List.of();
        String hint = switch (id.getPath()) {
            case "travel_glider" -> "glider_hint";
            case "climbing_boots" -> "boots_hint";
            case "explorer_hood" -> "hood_hint";
            case "trail_ration" -> "ration_hint";
            default -> "";
        };
        return hint.isEmpty() ? List.of() : List.of(Component.translatable(ID + "." + hint));
    }
}
