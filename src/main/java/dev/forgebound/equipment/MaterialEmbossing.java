package dev.forgebound.equipment;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.material.MaterialReload;
import dev.forgebound.material.MaterialTraits;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** A donor contributes trait rules without taking the place of an installed part. */
final class MaterialEmbossing {
    record Stamp(ResourceLocation operation,ResourceLocation id,ResourceLocation material,ResourceLocation model,
                 ToolPartDefinition.Role role,int slot) {
        static final Codec<Stamp> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                ResourceLocation.CODEC.fieldOf("operation").forGetter(Stamp::operation),
                ResourceLocation.CODEC.fieldOf("part").forGetter(Stamp::id),
                ResourceLocation.CODEC.fieldOf("material").forGetter(Stamp::material),
                ResourceLocation.CODEC.fieldOf("model").forGetter(Stamp::model),
                StringRepresentable.fromEnum(ToolPartDefinition.Role::values).fieldOf("role").forGetter(Stamp::role),
                Codec.intRange(0,3).fieldOf("slot").forGetter(Stamp::slot)
        ).apply(fields,Stamp::new));

        ForgeboundApi.Part source() { return new ForgeboundApi.Part(id,role.getSerializedName(),material,model); }
    }

    private MaterialEmbossing() {}

    @Nullable
    static Stamp prepare(ServerLevel level,MaterialTraits rules,ToolDefinition target,ResourceLocation operation,@Nullable ItemStack stock) {
        if (stock == null) return null;
        var resources = level.getServer().getResourceManager();
        var donor = ToolPart.fromInput(resources,stock);
        if (donor == null) return null;
        var kind = target.kind();
        var definitions = MaterialReload.tools(resources).values();
        var headOwner = donor.role() == ToolPartDefinition.Role.HEAD ? MaterialReload.toolForHead(resources,donor.id(),donor.model()) : null;
        boolean otherHeadShape = headOwner != null && MaterialReload.tool(resources,headOwner).kind() != kind;
        for (int slot = 0; slot < kind.roles().size(); slot++) {
            if (kind.roles().get(slot) != donor.role()) continue;
            int position = slot;
            if (definitions.stream().noneMatch(definition -> definition.kind() == kind && definition.accepts(donor,position)
                    && (!otherHeadShape || position != 0 || definition.namedParts(position,donor.role()).isPresent()))) continue;
            var stamp = new Stamp(operation,donor.id(),donor.material(),donor.model(),donor.role(),slot);
            if (rules.partTraits(stamp.source(),slot).keySet().stream()
                    .anyMatch(trait -> transferable(rules,trait) && EquipmentActions.supports(kind,trait,rules))) return stamp;
        }
        return null;
    }

    static void merge(MaterialTraits rules,ItemStack stack,ToolKind kind,ResourceLocation operation,
                      Map<ResourceLocation,Integer> active,boolean nativeOnly) {
        var stamp = stack.get(EquipmentContent.EMBOSSING.get());
        if (!fits(stamp,kind) || !stamp.operation().equals(operation)) return;
        rules.partTraits(stamp.source(),stamp.slot()).forEach((trait,rank) -> {
            if ((!nativeOnly || rules.action(trait).isEmpty()) && transferable(rules,trait) && EquipmentActions.supports(kind,trait,rules)) {
                active.merge(trait,1,Math::max);
            }
        });
    }

    @Nullable
    static MaterialTraits.DonorPart actionSource(MaterialTraits rules,ItemStack stack,ResourceLocation trait) {
        var stamp = stack.get(EquipmentContent.EMBOSSING.get());
        var kind = EquipmentContent.gearKind(stack);
        if (!fits(stamp,kind) || !transferable(rules,trait) || !EquipmentActions.supports(kind,trait,rules)) return null;
        var operation = rules.upgrades().get(stamp.operation());
        if (operation == null || !operation.embossPart() || !TraitUpgrades.activeLevels(rules,stack).containsKey(stamp.operation())) return null;
        return new MaterialTraits.DonorPart(stamp.source(),stamp.slot());
    }

    private static boolean fits(@Nullable Stamp stamp,@Nullable ToolKind kind) {
        return stamp != null && kind != null && stamp.slot() < kind.roles().size() && kind.roles().get(stamp.slot()) == stamp.role();
    }

    static boolean transferable(MaterialTraits rules,ResourceLocation trait) {
        return rules.assemblyMode(trait) == MaterialTraits.AssemblyStatMode.NORMAL
                && (rules.action(trait).isPresent() || rules.statBonus(trait,1).filter(bonus -> !bonus.equals(dev.forgebound.material.TraitBonuses.NONE)).isPresent());
    }

    /** Recipe viewers cycle through real representative parts for each available shape. */
    static List<ItemStack> samples(ServerLevel level,MaterialTraits rules) {
        var catalogue = ForgeboundApi.catalog(level);
        var shown = new LinkedHashMap<String,ItemStack>();
        var ordered = catalogue.parts().values().stream().sorted(java.util.Comparator.comparing(ForgeboundApi.Part::id)).toList();
        for (var part : ordered) {
            var pattern = WorkshopDefaults.patternOf(part.id());
            var shape = pattern.isEmpty() ? part.role()+"/"+part.model() : pattern;
            if (shown.containsKey(shape)) continue;
            for (int slot = 0; slot < 4; slot++) {
                if (rules.partTraits(part,slot).keySet().stream().noneMatch(trait -> transferable(rules,trait))) continue;
                catalogue.partStack(part.id()).ifPresent(sample -> shown.put(shape,sample));
                break;
            }
        }
        return List.copyOf(shown.values());
    }
}
