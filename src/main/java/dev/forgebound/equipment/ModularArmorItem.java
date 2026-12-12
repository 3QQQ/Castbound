package dev.forgebound.equipment;

import dev.forgebound.api.v1.ForgeboundApi;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.Holder;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.SlotAccess;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ClickAction;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.level.Level;
import net.minecraft.world.item.enchantment.EnchantmentHelper;

import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;

final class ModularArmorItem extends ArmorItem implements ModularEquipment {
    private static final Codec<Map<String, Map<ResourceLocation, ResourceLocation>>> SPRITE_CODEC = Codec.unboundedMap(
            Codec.STRING, Codec.unboundedMap(ResourceLocation.CODEC, ResourceLocation.CODEC));
    private static volatile Map<String, Map<ResourceLocation, ResourceLocation>> sprites = Map.of();
    static BiFunction<String, ResourceLocation, ResourceLocation> linkedSprite = (layer, material) -> null;
    private final ToolKind kind;

    ModularArmorItem(ToolKind kind, Holder<ArmorMaterial> material, Type type) {
        super(material, type, new Item.Properties().stacksTo(1));
        this.kind = kind;
    }

    @Override
    public ToolKind kind() {
        return kind;
    }

    @Override
    public boolean supportsEnchantment(ItemStack stack, Holder<net.minecraft.world.item.enchantment.Enchantment> enchantment) {
        return super.supportsEnchantment(stack, enchantment)
                || EquipmentCompatibility.supportsEnchantment(stack, enchantment, false);
    }

    @Override
    public boolean isPrimaryItemFor(ItemStack stack, Holder<net.minecraft.world.item.enchantment.Enchantment> enchantment) {
        return supportsEnchantment(stack, enchantment) && (super.isPrimaryItemFor(stack, enchantment)
                || EquipmentCompatibility.supportsEnchantment(stack, enchantment, true));
    }

    @Override
    public int getEnchantmentValue(ItemStack stack) {
        return EquipmentCompatibility.enchantability(stack, super.getEnchantmentValue(stack));
    }

    @Override
    public InteractionResultHolder<ItemStack> use(Level level, Player player, InteractionHand hand) {
        var stack = player.getItemInHand(hand);
        if (level instanceof ServerLevel server) EquipmentTraitStats.refresh(server,stack);
        if ((kind == ToolKind.PLATE_LEGGINGS || kind == ToolKind.PLATE_CHESTPLATE || kind == ToolKind.PLATE_HELMET)
                && GearStorage.triesUse(player,hand))
            return InteractionResultHolder.sidedSuccess(stack,level.isClientSide);
        return super.use(level,player,hand);
    }

    @Override
    public boolean overrideStackedOnOther(ItemStack gear,Slot slot,ClickAction click,Player player) {
        return EquipmentTank.transferInventory(gear,slot.getItem(),slot,click,player,null)
                || super.overrideStackedOnOther(gear,slot,click,player);
    }

    @Override
    public boolean overrideOtherStackedOnMe(ItemStack stack, ItemStack cursor, Slot slot, ClickAction action, Player player,
                                             SlotAccess access) {
        var equipped = DefenseContent.armorType(kind).getSlot();
        if ((equipped == EquipmentSlot.LEGS || equipped == EquipmentSlot.CHEST || equipped == EquipmentSlot.HEAD) && action == ClickAction.SECONDARY
                && cursor.isEmpty() && player.getItemBySlot(equipped) == stack) {
            if (player instanceof ServerPlayer server) {
                return GearStorage.open(server,owner -> owner.getItemBySlot(equipped));
            }
            return GearStorage.active(stack);
        }
        return EquipmentTank.transferInventory(stack,cursor,slot,action,player,access)
                || super.overrideOtherStackedOnMe(stack,cursor,slot,action,player,access);
    }

    @Override
    public boolean canBeHurtBy(ItemStack stack, net.minecraft.world.damagesource.DamageSource source) {
        return EquipmentTraitStats.allowsDropDamage(stack, source) && super.canBeHurtBy(stack, source);
    }

    @Override public boolean canWalkOnPowderedSnow(ItemStack stack, LivingEntity wearer) {
        return kind == ToolKind.PLATE_BOOTS && MaterialUtilities.snowBoots(stack) || super.canWalkOnPowderedSnow(stack, wearer);
    }

    @Override
    public boolean canElytraFly(ItemStack stack, LivingEntity wearer) {
        return kind == ToolKind.PLATE_CHESTPLATE && GearMobility.canGlide(stack,wearer);
    }

    @Override
    public boolean elytraFlightTick(ItemStack stack, LivingEntity wearer,int flightTicks) {
        if (!canElytraFly(stack,wearer)) return false;
        if (!wearer.level().isClientSide && (flightTicks + 1) % 10 == 0) {
            if ((flightTicks + 1) % 20 == 0) EquipmentWear.apply(stack,wearer,1);
            wearer.gameEvent(net.minecraft.world.level.gameevent.GameEvent.ELYTRA_GLIDE);
        }
        return canElytraFly(stack,wearer);
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
        EquipmentMigration.inventoryTick(level, entity, stack);
    }

    @Override
    public boolean makesPiglinsNeutral(ItemStack stack, LivingEntity wearer) {
        if (super.makesPiglinsNeutral(stack,wearer)) return true;
        if (!(wearer.level() instanceof ServerLevel level) || !EquipmentContent.isWorkingGear(stack)) return false;
        EquipmentTraitStats.refresh(level,stack);
        return EquipmentTraitStats.get(stack).equipment().piglinNeutral()
                || EquipmentActions.nativeTraits(level,stack).containsKey(StockTraits.CHRYSOPHILITE);
    }

    @Override
    public ResourceLocation getArmorTexture(ItemStack stack, Entity entity, EquipmentSlot slot,
                                            ArmorMaterial.Layer layer, boolean innerModel) {
        var parts = InstalledParts.read(stack);
        if (parts == null) return null;
        boolean plating = layer == DefenseContent.PLATING;
        var part = parts.part(plating ? 0 : 1);
        if (part == null) return null;
        String section = innerModel ? "leggings" : "armor";
        String layerKey = (plating ? "plating_" : "maille_") + section;
        var finish = plating ? EquipmentDecorations.armorFinish(stack) : null;
        if (finish != null) {
            var resolved = wearable(layerKey,finish);
            if (resolved != null) return resolved;
        }
        var fitted = wearable(layerKey,part.material());
        return fitted != null ? fitted : builtIn(layerKey,plating ? "copper" : "leather");
    }

    private static ResourceLocation wearable(String layerKey,ResourceLocation material) {
        var configured = sprites.getOrDefault(layerKey, Map.of()).get(material);
        if (configured != null) return configured;
        var linked = linkedSprite.apply(layerKey,material);
        if (linked != null) return linked;
        return switch (material.toString()) {
            case "forgebound:iron_element_reference" -> builtIn(layerKey,"iron");
            case "forgebound:c11000_annealed", "forgebound:c11000_half_hard" -> builtIn(layerKey,"copper");
            default -> null;
        };
    }

    private static ResourceLocation builtIn(String layerKey,String material) {
        return EquipmentContent.id("textures/tinker_armor/plate/" + layerKey + "_tconstruct_" + material + ".png");
    }

    static void loadSprites(ResourceManager manager) {
        var definition = manager.getResource(EquipmentContent.id("forgebound/armor_sprites.json"));
        if (definition.isEmpty()) {
            sprites = Map.of();
            return;
        }
        try (var reader = definition.orElseThrow().openAsReader()) {
            var decoded = SPRITE_CODEC.parse(JsonOps.INSTANCE, JsonParser.parseReader(reader)).getOrThrow();
            var valid = new java.util.HashMap<String, Map<ResourceLocation, ResourceLocation>>();
            decoded.forEach((layer, variants) -> {
                var installed = new java.util.HashMap<ResourceLocation, ResourceLocation>();
                variants.forEach((material, texture) -> {
                    if (manager.getResource(texture).isPresent()) installed.put(material, texture);
                });
                valid.put(layer, Map.copyOf(installed));
            });
            sprites = Map.copyOf(valid);
        } catch (java.io.IOException | IllegalArgumentException failure) {
            sprites = Map.of();
            dev.forgebound.Forgebound.LOGGER.warn("Could not read the equipment armor sprite map", failure);
        }
    }

    @Override
    public Component getName(ItemStack stack) {
        var name = EquipmentContent.defaultGearName(stack);
        if (name != null) return name;
        var definition = EquipmentContent.gearDefinition(stack);
        if (definition != null) return Component.translatable(net.minecraft.Util.makeDescriptionId("tool", definition));
        return Component.translatable("tool.forgebound." + kind.name().toLowerCase(java.util.Locale.ROOT));
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        EquipmentStats.overview(stack,lines);
    }
}
