package dev.forgebound.equipment;

import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;

import java.util.Set;

/** The vanilla item families used by optional equipment integrations. */
public final class EquipmentCompatibility {
    private EquipmentCompatibility() {}

    public static @Nullable ResourceLocation apotheosisCategory(ItemStack stack) {
        var kind = EquipmentContent.gearKind(stack);
        if (kind == null) return null;
        return (EquipmentContent.hasEquipmentBody(stack) ? family(kind) : Family.NONE).lootCategory;
    }

    static int enchantability(ItemStack stack, int original) {
        var family = enchantmentFamily(stack);
        return family == Family.NONE ? original : Math.max(1, family.reference.getDefaultInstance().getEnchantmentValue());
    }

    static boolean supportsEnchantment(ItemStack stack, Holder<Enchantment> enchantment, boolean primary) {
        var family = enchantmentFamily(stack);
        if (family == Family.NONE || family == Family.THROWN && enchantment.is(Enchantments.RIPTIDE)) return false;
        var definition = enchantment.value().definition();
        var items = primary ? definition.primaryItems().orElseGet(definition::supportedItems) : definition.supportedItems();
        // Explicit lists and pack-defined tags continue to test against the actual item.
        return items.unwrapKey().filter(tag -> isVanillaEquipmentTag(tag.location())).isPresent()
                && items.contains(family.reference.builtInRegistryHolder());
    }

    private static boolean isVanillaEquipmentTag(ResourceLocation id) {
        return id.getNamespace().equals(ResourceLocation.DEFAULT_NAMESPACE)
                && (id.getPath().startsWith("enchantable/") || EQUIPMENT_TAGS.contains(id.getPath()));
    }

    private static Family enchantmentFamily(ItemStack stack) {
        var mods = ModList.get();
        return mods != null && mods.isLoaded("apothic_enchanting") && EquipmentContent.isWorkingGear(stack)
                ? family(EquipmentContent.gearKind(stack)) : Family.NONE;
    }

    private static Family family(ToolKind kind) {
        return switch (kind) {
            case PICKAXE, HAMMER, CHISEL -> Family.PICK;
            case SHOVEL, EXCAVATOR -> Family.SPADE;
            case MATTOCK -> Family.MATTOCK;
            case HOE, SCYTHE -> Family.HOE;
            case SHEARS -> Family.SHEARS;
            case HATCHET, LUMBER_AXE, BATTLEAXE -> Family.AXE;
            case BROADSWORD, LONGSWORD, RAPIER, CLEAVER, DAGGER, SPEAR, WARHAMMER, CUTLASS, FRYING_PAN -> Family.MELEE;
            case SHORTBOW, LONGBOW -> Family.BOW;
            case CROSSBOW -> Family.CROSSBOW;
            case SHURIKEN, JAVELIN, THROWING_KNIFE -> Family.THROWN;
            case PLATE_HELMET -> Family.HELMET;
            case PLATE_CHESTPLATE -> Family.CHESTPLATE;
            case PLATE_LEGGINGS -> Family.LEGGINGS;
            case PLATE_BOOTS -> Family.BOOTS;
            case TRAVELERS_SHIELD, PLATE_SHIELD, BATTLESIGN -> Family.SHIELD;
            case ARROW, BOLT -> Family.NONE;
        };
    }

    private static final Set<String> EQUIPMENT_TAGS = Set.of("axes", "hoes", "pickaxes", "shovels", "swords");

    private enum Family {
        PICK(Items.IRON_PICKAXE, "breaker"),
        SPADE(Items.IRON_SHOVEL, "breaker"),
        MATTOCK(Items.IRON_AXE, "breaker"),
        HOE(Items.IRON_HOE, "breaker"),
        SHEARS(Items.SHEARS, "shears"),
        AXE(Items.IRON_AXE, "melee_weapon"),
        MELEE(Items.IRON_SWORD, "melee_weapon"),
        BOW(Items.BOW, "bow"),
        CROSSBOW(Items.CROSSBOW, "bow"),
        THROWN(Items.TRIDENT, "trident"),
        HELMET(Items.IRON_HELMET, "helmet"),
        CHESTPLATE(Items.IRON_CHESTPLATE, "chestplate"),
        LEGGINGS(Items.IRON_LEGGINGS, "leggings"),
        BOOTS(Items.IRON_BOOTS, "boots"),
        SHIELD(Items.SHIELD, "shield"),
        NONE(Items.AIR, "none");

        final Item reference;
        final ResourceLocation lootCategory;

        Family(Item reference, String lootCategory) {
            this.reference = reference;
            this.lootCategory = ResourceLocation.fromNamespaceAndPath("apotheosis", lootCategory);
        }
    }
}
