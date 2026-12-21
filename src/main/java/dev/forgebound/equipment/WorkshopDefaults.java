package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.Forgebound;
import dev.forgebound.material.MaterialCatalog;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.StringRepresentable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Predicate;

/** Generates reusable default parts and shape definitions from one matrix per stock family. */
public final class WorkshopDefaults {
    private static final String PREFIX = "workshop/";

    private WorkshopDefaults() {}

    public record Profile(List<ResourceLocation> materials, Optional<ResourceLocation> materialsFrom,
                          ResourceLocation model, List<Template> templates, Optional<ResourceLocation> templatesFrom) {
        public static final Codec<Profile> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                ResourceLocation.CODEC.listOf(1, 2048).fieldOf("materials").forGetter(Profile::materials),
                ResourceLocation.CODEC.optionalFieldOf("materials_from").forGetter(Profile::materialsFrom),
                ResourceLocation.CODEC.fieldOf("model").forGetter(Profile::model),
                Template.CODEC.listOf(0, 64).fieldOf("templates").forGetter(Profile::templates),
                ResourceLocation.CODEC.optionalFieldOf("templates_from").forGetter(Profile::templatesFrom)
        ).apply(fields, Profile::new));
    }

    public record Template(ToolPattern pattern, Optional<ResourceLocation> model, List<ResourceLocation> chassis, int units) {
        static final Codec<Template> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                StringRepresentable.fromEnum(ToolPattern::values).fieldOf("pattern").forGetter(Template::pattern),
                ResourceLocation.CODEC.optionalFieldOf("model").forGetter(Template::model),
                ResourceLocation.CODEC.listOf(0, 8).optionalFieldOf("chassis", List.of()).forGetter(Template::chassis),
                Codec.intRange(1, 2).optionalFieldOf("input_units", 2).forGetter(Template::units)
        ).apply(fields, Template::new));
    }

    public record Plan(ResourceLocation part, ToolPartDefinition definition, String pattern, int count, int inputUnits) {}

    public record Generated(Map<ResourceLocation, ToolDefinition> tools, Map<ResourceLocation, ToolPartDefinition> parts,
                            Map<ResourceLocation, Plan> plans) {}

    private record Shape(ResourceLocation source, ToolDefinition base, Set<ResourceLocation> heads, Set<ResourceLocation> models) {
        Shape(ResourceLocation source, ToolDefinition base) { this(source, base, new LinkedHashSet<>(), new LinkedHashSet<>()); }
    }

    public static Generated generate(MaterialCatalog catalog, Map<ResourceLocation, Profile> profiles,
                                     Map<ResourceLocation, ToolDefinition> authoredTools,
                                     Map<ResourceLocation, ToolPartDefinition> authoredParts,
                                     Predicate<ResourceLocation> registeredItem, Predicate<ResourceLocation> builtInTool,
                                     Set<ResourceLocation> builtInPlateModels) {
        return generate(catalog, profiles, authoredTools, authoredParts, registeredItem, builtInTool,
                builtInTool, builtInPlateModels);
    }

    public static Generated generate(MaterialCatalog catalog, Map<ResourceLocation, Profile> profiles,
                                     Map<ResourceLocation, ToolDefinition> authoredTools,
                                     Map<ResourceLocation, ToolPartDefinition> authoredParts,
                                     Predicate<ResourceLocation> registeredItem, Predicate<ResourceLocation> builtInTool,
                                     Predicate<ResourceLocation> accessoryTemplate,
                                     Set<ResourceLocation> builtInPlateModels) {
        var parts = new TreeMap<>(authoredParts);
        var tools = new TreeMap<>(authoredTools);
        var plans = new TreeMap<ResourceLocation, Plan>();
        var shapes = new TreeMap<ResourceLocation, Shape>();
        var patternedParts = new EnumMap<ToolPattern, Set<ResourceLocation>>(ToolPattern.class);
        var support = new EnumMap<ToolPattern, Set<ResourceLocation>>(ToolPattern.class);
        support.put(ToolPattern.LARGE_PLATE, new LinkedHashSet<>(builtInPlateModels));
        var arrowShafts = new LinkedHashSet<ResourceLocation>();
        for (var owner : new TreeMap<>(profiles).entrySet()) {
            var profile = owner.getValue();
            var materials = materials(owner.getKey(), profile, profiles);
            for (var template : templates(owner.getKey(), profile, profiles)) {
                var pattern = template.pattern();
                var model = template.model().orElse(profile.model());
                if (pattern.role == ToolPartDefinition.Role.HEAD && template.chassis().isEmpty()
                        || pattern.role != ToolPartDefinition.Role.HEAD && !template.chassis().isEmpty()) {
                    throw new IllegalArgumentException(owner.getKey() + ": only head templates require a chassis");
                }
                var targets = new ArrayList<Shape>();
                var authoredTargets = new ArrayList<ToolDefinition>();
                for (var templateId : template.chassis()) {
                    var base = authoredTools.get(templateId);
                    if (base == null) throw new IllegalArgumentException(owner.getKey() + ": unknown chassis " + templateId);
                    ResourceLocation id = shapeId(templateId);
                    var authored = authoredTools.get(id);
                    if (authored != null) {
                        authoredTargets.add(authored);
                    } else if (!registeredItem.test(id)) {
                        targets.add(shapes.computeIfAbsent(id, ignored -> new Shape(templateId, base)));
                    }
                }
                if (pattern.role == ToolPartDefinition.Role.HEAD && targets.isEmpty() && authoredTargets.isEmpty()) continue;
                for (var material : materials) {
                    var partId = partId(pattern.getSerializedName(), material);
                    if (registeredItem.test(partId)) continue;
                    var authored = authoredParts.get(partId);
                    if (authored != null && (authored.role() != pattern.role || !authored.material().equals(material)
                            || authored.core().isPresent())) continue;
                    var definition = authored == null ? new ToolPartDefinition(pattern.role, material, model) : authored;
                    if (pattern.role == ToolPartDefinition.Role.HEAD && targets.isEmpty()
                            && authoredTargets.stream().noneMatch(tool -> tool.acceptsPart(partId, definition, 0))) continue;
                    Map<String, MaterialCatalog.Calculation> stats;
                    try {
                        stats = catalog.calculate(material, definition.model());
                    } catch (IllegalArgumentException failure) {
                        throw new IllegalArgumentException(owner.getKey() + ": cannot build " + partId + " with " + definition.model(), failure);
                    }
                    boolean valid = switch (pattern.role) {
                        case HEAD, PLATE -> stats.containsKey("durability") && stats.containsKey("mining_speed");
                        case HANDLE, LIMB, GRIP -> stats.containsKey("durability");
                        case BINDING -> pattern == ToolPattern.FULL_GUARD
                                ? stats.keySet().equals(Set.of("handle_multiplier")) : stats.isEmpty();
                        case STRING -> stats.keySet().containsAll(Set.of("draw_multiplier", "velocity_multiplier", "durability_multiplier"));
                        case FLETCHING -> stats.keySet().containsAll(Set.of("accuracy", "break_chance", "durability_multiplier"));
                        case TOUGH_HANDLE, TOUGH_BINDING -> stats.containsKey("handle_multiplier");
                        default -> throw new IllegalArgumentException(owner.getKey() + ": unsupported template " + pattern);
                    };
                    if (!valid) {
                        if (authored != null) continue;
                        throw new IllegalArgumentException(owner.getKey() + ": incompatible model " + model + " for " + pattern);
                    }
                    var plan = new Plan(partId, definition, pattern.getSerializedName(),
                            Math.ceilDiv(pattern.units, template.units()), template.units());
                    if (plans.putIfAbsent(partId, plan) != null) {
                        throw new IllegalArgumentException("Duplicate workshop template " + partId);
                    }
                    parts.put(partId, definition);
                    if (pattern == ToolPattern.SHOVEL || pattern == ToolPattern.BROAD_AXE) {
                        patternedParts.computeIfAbsent(pattern, ignored -> new LinkedHashSet<>()).add(partId);
                    }
                    for (var shape : targets) {
                        shape.heads().add(partId);
                        shape.models().add(definition.model());
                    }
                    if (pattern.role != ToolPartDefinition.Role.HEAD) {
                        support.computeIfAbsent(pattern, ignored -> new LinkedHashSet<>()).add(definition.model());
                    }
                    if (pattern == ToolPattern.ROD && stats.keySet().containsAll(Set.of("ammo_mass", "fragility", "durability_multiplier"))) {
                        arrowShafts.add(definition.model());
                    }
                }
            }
        }
        var originalPairs = new EnumMap<ToolKind, List<ToolDefinition>>(ToolKind.class);
        new TreeMap<>(authoredTools).forEach((id, definition) -> {
            if (builtInTool.test(id) && definition.kind().secondaryHeadSlot() >= 0) {
                originalPairs.computeIfAbsent(definition.kind(), ignored -> new ArrayList<>()).add(definition);
            }
        });
        tools.replaceAll((id, definition) -> accessoryTemplate.test(id) ? definition.withWorkshopAccessories(support, arrowShafts) : definition);
        shapes.forEach((id, shape) -> {
            if (shape.heads().isEmpty()) return;
            var kind = shape.base().kind();
            var secondaryHeads = new LinkedHashSet<>(switch (kind) {
                case MATTOCK -> patternedParts.getOrDefault(ToolPattern.SHOVEL, Set.of());
                case BATTLEAXE -> patternedParts.getOrDefault(ToolPattern.BROAD_AXE, Set.of());
                case SHEARS -> shape.heads();
                default -> Set.<ResourceLocation>of();
            });
            if (builtInTool.test(shape.source())) {
                for (var original : originalPairs.getOrDefault(kind, List.of())) {
                    shape.heads().addAll(original.assemblyHeads());
                    shape.models().addAll(original.headModels());
                    secondaryHeads.addAll(original.secondaryHead().orElseThrow().parts());
                }
            }
            tools.put(id, shape.base().forWorkshop(shape.heads(), shape.models(), secondaryHeads)
                    .withWorkshopAccessories(support, arrowShafts));
        });
        return new Generated(Collections.unmodifiableMap(tools), Collections.unmodifiableMap(parts), Collections.unmodifiableMap(plans));
    }

    static Set<ResourceLocation> materials(ResourceLocation id, Profile profile, Map<ResourceLocation, Profile> profiles) {
        var materials = new LinkedHashSet<ResourceLocation>();
        var visited = new LinkedHashSet<ResourceLocation>();
        var currentId = id;
        var current = profile;
        while (visited.add(currentId)) {
            materials.addAll(current.materials());
            if (current.materialsFrom().isEmpty()) return materials;
            currentId = current.materialsFrom().orElseThrow();
            current = profiles.get(currentId);
            if (current == null) throw new IllegalArgumentException(id + ": unknown material profile " + currentId);
        }
        throw new IllegalArgumentException(id + ": cyclic material profiles " + visited + " -> " + currentId);
    }

    static List<Template> templates(ResourceLocation id, Profile profile, Map<ResourceLocation, Profile> profiles) {
        if (profile.templatesFrom().isEmpty()) return profile.templates();
        var sourceId = profile.templatesFrom().orElseThrow();
        var source = profiles.get(sourceId);
        if (source == null || source.templatesFrom().isPresent() || source.templates().isEmpty()) {
            throw new IllegalArgumentException(id + ": expected a profile with directly declared templates for " + sourceId);
        }
        var overrides = new EnumMap<ToolPattern, Template>(ToolPattern.class);
        for (var template : profile.templates()) {
            if (overrides.putIfAbsent(template.pattern(), template) != null) {
                throw new IllegalArgumentException(id + ": duplicate template override " + template.pattern());
            }
        }
        var templates = new ArrayList<Template>();
        for (var template : source.templates()) {
            var override = overrides.remove(template.pattern());
            templates.add(override == null ? new Template(template.pattern(), Optional.of(template.model().orElse(source.model())),
                    template.chassis(), template.units()) : override);
        }
        templates.addAll(overrides.values());
        return templates;
    }

    public static ResourceLocation partId(String pattern, ResourceLocation material) {
        return ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID,
                PREFIX + pattern + "/" + material.getNamespace() + "/" + material.getPath());
    }

    static ResourceLocation shapeId(ResourceLocation chassis) {
        return ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID,
                PREFIX + chassis.getNamespace() + "/" + chassis.getPath());
    }

    static boolean generated(ResourceLocation id) {
        return id != null && id.getNamespace().equals(Forgebound.MOD_ID) && id.getPath().startsWith(PREFIX);
    }

    private static String[] segments(ResourceLocation part) {
        if (!generated(part)) return new String[0];
        return part.getPath().substring(PREFIX.length()).split("/", 3);
    }

    public static String patternOf(ResourceLocation part) {
        String[] fields = segments(part);
        return fields.length == 3 ? fields[0] : "";
    }

    static ResourceLocation materialOf(ResourceLocation part) {
        String[] fields = segments(part);
        return fields.length == 3 ? ResourceLocation.tryBuild(fields[1], fields[2]) : null;
    }

    static ResourceLocation iconOf(ResourceLocation part) {
        String icon = switch (patternOf(part)) {
            case "pickaxe" -> "iron_pickaxe_head";
            case "shovel" -> "iron_shovel_head";
            case "hatchet" -> "iron_hatchet_head";
            case "hoe" -> "iron_hoe_head";
            case "shear_blade" -> "iron_shear_blade";
            case "knife_blade" -> "copper_knife_blade";
            case "large_blade" -> "copper_large_blade";
            case "small_blade" -> "copper_small_blade";
            case "shuriken" -> "copper_shuriken";
            case "sign_head" -> "copper_sign_head";
            case "sword_blade" -> "iron_sword_blade";
            case "hammer" -> "copper_hammer_head";
            case "excavator" -> "copper_excavator_head";
            case "broad_axe" -> "copper_broad_axe_head";
            case "scythe" -> "copper_scythe_blade";
            case "arrowhead" -> "copper_arrowhead";
            case "bolt_core" -> "copper_oak_bolt_core";
            case "classic_bow_limb" -> "copper_classic_bow_limb";
            case "crossbow_limb" -> "copper_crossbow_limb";
            case "crossbow_body" -> "copper_crossbow_body";
            case "rod" -> "oak_pickaxe_handle";
            case "binding" -> "wooden_tool_binding";
            case "wide_guard" -> "oak_wide_guard";
            case "hand_guard" -> "oak_hand_guard";
            case "crossbar" -> "oak_crossbar";
            case "full_guard" -> "copper_full_guard";
            case "frying_pan" -> "copper_frying_pan_head";
            case "chisel" -> "copper_chisel_head";
            case "bow_limb" -> "oak_bow_limb";
            case "bow_grip" -> "oak_bow_grip";
            case "fletching" -> "feather_fletching";
            case "bowstring" -> "string_bowstring";
            case "maille" -> "leather_maille";
            case "shield_core" -> "oak_shield_core";
            case "shield_plate" -> "copper_shield_plate";
            case "large_plate" -> "copper_large_plate";
            case "tough_rod" -> "oak_tough_rod";
            case "tough_binding" -> "oak_tough_binding";
            case "helmet_plating" -> "iron_helmet_plating";
            case "chestplate_plating" -> "iron_chestplate_plating";
            case "leggings_plating" -> "iron_leggings_plating";
            case "boots_plating" -> "iron_boots_plating";
            default -> null;
        };
        return icon == null ? null : ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, icon);
    }
}
