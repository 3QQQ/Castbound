package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.PackData;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.ArmorMaterial;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.level.Level;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Stream;

/** Workshop support for the directly crafted travel gear. */
final class TravelerArmorItem extends ArmorItem {
    private static final MaterialReload.Extension<Map<ResourceLocation,PackData.Entry<Profile>>> PROFILES =
            MaterialReload.registerData(EquipmentContent.id("traveler_armor"),
                    (packs, catalog) -> packs.read("forgebound/traveler_armor", Profile.CODEC));

    private final ToolKind kind;

    TravelerArmorItem(ToolKind kind, Holder<ArmorMaterial> material, Properties properties) {
        super(material, DefenseContent.armorType(kind), properties);
        this.kind = kind;
    }

    ToolKind kind() { return kind; }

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

    static Stream<TravelerArmorItem> configured(ServerLevel level) {
        return PROFILES.get(level.getServer().getResourceManager()).keySet().stream().sorted()
                .flatMap(id -> BuiltInRegistries.ITEM.getOptional(id).stream())
                .filter(TravelerArmorItem.class::isInstance).map(TravelerArmorItem.class::cast);
    }

    Profile profile(ServerLevel level, ItemStack stack) {
        var entry = PROFILES.get(level.getServer().getResourceManager()).get(EquipmentContent.definitionOf(stack));
        return entry == null ? null : entry.value();
    }

    ToolDefinition workshopDefinition(Profile profile) {
        var unused = HarvestTiers.tag(0);
        return new ToolDefinition(List.of(), List.of(), List.of(), unused,
                new ToolDefinition.Harvest(unused, Optional.empty()), 0, 0,
                new ToolDefinition.Attack(0, Optional.empty()), new ToolDefinition.AttackSpeed(0, false),
                Optional.of(kind.typeId()), List.of(), List.of(), List.of(), Optional.empty(),
                Optional.of(profile.modifiers()), Optional.empty());
    }

    @Override
    public void inventoryTick(ItemStack stack, Level level, Entity entity, int slot, boolean selected) {
        EquipmentMigration.inventoryTick(level, entity, stack);
        if (entity instanceof LivingEntity holder && holder.getItemBySlot(DefenseContent.armorType(kind).getSlot()) == stack)
            ClassicModifiers.tickMoss(stack, level, holder, kind);
    }

    @Override
    public boolean canBeHurtBy(ItemStack stack, DamageSource source) {
        return EquipmentTraitStats.allowsDropDamage(stack, source) && super.canBeHurtBy(stack, source);
    }

    @Override
    public void appendHoverText(ItemStack stack, TooltipContext context, List<Component> lines, TooltipFlag flag) {
        EquipmentStats.overview(stack, lines);
    }

    record Profile(ClassicModifiers.Configuration modifiers, Ingredient repair) {
        private static final Codec<Profile> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                ClassicModifiers.Configuration.CODEC.fieldOf("classic_modifiers").forGetter(Profile::modifiers),
                Ingredient.CODEC_NONEMPTY.fieldOf("repair_stock").forGetter(Profile::repair)
        ).apply(fields, Profile::new));
    }
}
