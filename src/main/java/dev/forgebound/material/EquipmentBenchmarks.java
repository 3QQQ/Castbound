package dev.forgebound.material;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.equipment.HarvestTiers;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.TagKey;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ArmorItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.component.ItemAttributeModifiers;

import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** Reference stats of registered, unmodified equipment made from the same stock. */
public final class EquipmentBenchmarks {
    public enum Role implements StringRepresentable {
        TOOL("pickaxe",null), HELMET("helmet",EquipmentSlot.HEAD), CHESTPLATE("chestplate",EquipmentSlot.CHEST),
        LEGGINGS("leggings",EquipmentSlot.LEGS), BOOTS("boots",EquipmentSlot.FEET);

        static final Codec<Role> CODEC = StringRepresentable.fromEnum(Role::values);
        final String suffix;
        final EquipmentSlot slot;
        Role(String suffix, EquipmentSlot slot) { this.suffix = suffix; this.slot = slot; }
        @Override public String getSerializedName() { return name().toLowerCase(Locale.ROOT); }
    }

    record Source(boolean enabled, Map<Role,ResourceLocation> items) {
        static final Codec<Source> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.BOOL.optionalFieldOf("enabled", true).forGetter(Source::enabled),
                Codec.unboundedMap(Role.CODEC, ResourceLocation.CODEC).optionalFieldOf("items", Map.of()).forGetter(Source::items)
        ).apply(fields, Source::new));
    }

    record ItemValues(ResourceLocation item, Map<String, Double> stats) {
        Optional<Minimum> minimum(String stat, MaterialData.Stat model, double priceMultiplier) {
            var value = stats.get(stat);
            if (value == null) return Optional.empty();
            boolean defensive = stat.equals("armor") || stat.equals("armor_toughness") || stat.equals("knockback_resistance");
            double minimum = Math.clamp(value * (defensive ? priceMultiplier : 1), model.min(), model.max());
            return Optional.of(new Minimum(item, value, minimum));
        }
    }
    public record Minimum(ResourceLocation item, double nativeValue, double minimum) {}
    private EquipmentBenchmarks() {}

    static Map<ResourceLocation,Map<Role,ItemValues>> load(ResourceManager manager, Registry<Item> items,
                                                          Map<ResourceLocation,MaterialCatalog.Entry<MaterialData.Material>> materials, List<MaterialInput> inputs) {
        var sources = new PackData(manager).read("forgebound/equipment_references", Source.CODEC);
        var result = new HashMap<ResourceLocation,Map<Role,ItemValues>>();
        var authored = inputs.stream().filter(MaterialInput::custom).map(MaterialInput::material).collect(java.util.stream.Collectors.toSet());
        var raw = new HashMap<ResourceLocation,Set<ResourceLocation>>();
        var index = new MaterialInputIndex(inputs);
        for (var input : inputs) {
            var material = input.material();
            if (!input.enabled() || sources.containsKey(material) || authored.contains(material)
                    || !material.getNamespace().equals("forgebound") || !material.getPath().startsWith("stock/")) continue;
            var stock = raw.computeIfAbsent(material, ignored -> new LinkedHashSet<>());
            stock.addAll(input.items());
            for (var tag : input.tags()) {
                if (tag.getNamespace().equals("c") && (tag.getPath().startsWith("ingots/") || tag.getPath().startsWith("gems/"))) {
                    items.getTag(TagKey.create(Registries.ITEM, tag)).ifPresent(group ->
                            group.forEach(item -> stock.add(items.getKey(item.value()))));
                }
            }
        }
        materials.forEach((material, definition) -> {
            var explicit = sources.get(material);
            if (explicit != null && !explicit.value().enabled()) return;
            boolean nativeDefinition = definition.pack().equals("mod/forgebound");
            if ((!nativeDefinition || authored.contains(material)) && (explicit == null || explicit.source().equals("mod/forgebound"))) return;
            var matches = new EnumMap<Role,ItemValues>(Role.class);
            if (explicit != null) {
                explicit.value().items().forEach((role,id) -> items.getOptional(id).ifPresent(item -> {
                    var stats = read(role, id, item);
                    if (stats == null) throw new IllegalArgumentException(material + ": wrong reference item for " + role + ": " + id);
                    matches.put(role, stats);
                }));
            } else {
                var families = new HashMap<ResourceLocation,Map<Role,ItemValues>>();
                for (var stock : raw.getOrDefault(material,Set.of())) {
                    var source = items.getOptional(stock);
                    if (source.isEmpty()) continue;
                    var sample = source.get().getDefaultInstance();
                    var selected = MaterialReload.selectedInputs(index.matches(sample), sample);
                    if (selected.stream().anyMatch(MaterialInput::custom) || !selected.stream().map(MaterialInput::material)
                            .distinct().toList().equals(List.of(material))) continue;
                    var family = stock.withPath(stock.getPath().replaceFirst("_(ingot|gem)$",""));
                    if (families.containsKey(family)) continue;
                    var candidates = new EnumMap<Role,ItemValues>(Role.class);
                    for (var role : Role.values()) {
                        var id = family.withSuffix("_" + role.suffix);
                        var item = items.getOptional(id);
                        if (item.isEmpty() || !item.get().isValidRepairItem(item.get().getDefaultInstance(), sample)) continue;
                        var stats = read(role, id, item.get());
                        if (stats != null) candidates.put(role,stats);
                    }
                    if (!candidates.isEmpty()) families.put(family,candidates);
                }
                if (families.size() == 1) matches.putAll(families.values().iterator().next());
            }
            if (!matches.isEmpty()) result.put(material,Map.copyOf(matches));
        });
        return Map.copyOf(result);
    }

    private static ItemValues read(Role role, ResourceLocation id, Item item) {
        var stack = item.getDefaultInstance();
        var stats = new HashMap<String,Double>();
        if (role == Role.TOOL) {
            if (!(item instanceof PickaxeItem pick)) return null;
            var tier = pick.getTier();
            stats.put("mining_speed",(double)tier.getSpeed());
            stats.put("attack",(double)tier.getAttackDamageBonus());
            int harvest = HarvestTiers.level(tier.getIncorrectBlocksForDrops());
            if (harvest >= 0) stats.put("harvest_level",(double)harvest);
        } else {
            if (!(item instanceof ArmorItem armor) || armor.getType().getSlot() != role.slot) return null;
            var attributes = stack.getOrDefault(net.minecraft.core.component.DataComponents.ATTRIBUTE_MODIFIERS,ItemAttributeModifiers.EMPTY);
            if (attributes.modifiers().isEmpty()) attributes = item.getDefaultAttributeModifiers(stack);
            for (var key : List.of(Attributes.ARMOR,Attributes.ARMOR_TOUGHNESS,Attributes.KNOCKBACK_RESISTANCE)) {
                var filtered = attributes.modifiers().stream().filter(entry -> entry.attribute().equals(key)).toList();
                double value = new ItemAttributeModifiers(filtered,false).compute(0,role.slot);
                String name = key.equals(Attributes.ARMOR) ? "armor" : key.equals(Attributes.ARMOR_TOUGHNESS) ? "armor_toughness" : "knockback_resistance";
                if (value > 0) stats.put(name,value);
            }
        }
        if (stack.getMaxDamage() > 0) stats.put("durability",(double) stack.getMaxDamage());
        return new ItemValues(id, Map.copyOf(stats));
    }
}
