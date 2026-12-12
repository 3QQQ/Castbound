package dev.forgebound.material;

import com.google.common.hash.Hashing;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.ResourceLocation;

import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Ecosystem observations. This data has no path into equipment formulas or active trait bindings. */
public final class MaterialSurvey {
    private MaterialSurvey() {}

    public record Batch(String source, List<Candidate> materials, List<Term> terms, Optional<ModifierTable> modifiers) {
        public static final Codec<Batch> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.STRING.fieldOf("source").forGetter(Batch::source),
                Candidate.CODEC.listOf(0, 8192).fieldOf("materials").forGetter(Batch::materials),
                Term.CODEC.listOf(0, 2048).fieldOf("terms").forGetter(Batch::terms),
                ModifierTable.CODEC.optionalFieldOf("modifiers").forGetter(Batch::modifiers)
        ).apply(fields, Batch::new));

        public void validate(MaterialCatalog catalog) {
            if (source.isBlank()) throw new IllegalArgumentException("A material survey requires a source");
            var termIds = new HashSet<String>();
            for (var term : terms) {
                if (term.id().isBlank() || ResourceLocation.tryBuild("survey", term.id()) == null
                        || !termIds.add(term.id()) || term.label().isBlank()
                        || term.workshopModifier().filter(id -> id.isBlank() || ResourceLocation.tryParse(id) == null).isPresent()
                        || term.usageKey().filter(String::isBlank).isPresent()) {
                    throw new IllegalArgumentException("Invalid or repeated survey term " + term.id());
                }
                for (var material : term.referenceMaterials()) catalog.materialDefinition(material);
            }
            var materialIds = new HashSet<String>();
            for (var candidate : materials) {
                if (candidate.id().isBlank() || !materialIds.add(candidate.id()) || candidate.label().isBlank() || candidate.category().isBlank()) {
                    throw new IllegalArgumentException("Invalid or repeated survey material " + candidate.id());
                }
                if (!termIds.containsAll(candidate.terms())) throw new IllegalArgumentException("Unknown survey term for " + candidate.id());
                if (candidate.element().filter(symbol -> catalog.element(symbol).isEmpty()).isPresent()) {
                    throw new IllegalArgumentException("Unknown element reference for " + candidate.id());
                }
                for (var material : candidate.references()) catalog.materialDefinition(material);
            }
            modifiers.ifPresent(ModifierTable::validate);
        }
    }

    public record Candidate(String id, String label, String category, List<String> mods, int instances, int row,
                            List<String> terms, Optional<String> element, List<ResourceLocation> references) {
        static final Codec<Candidate> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.STRING.fieldOf("id").forGetter(Candidate::id),
                Codec.STRING.fieldOf("label").forGetter(Candidate::label),
                Codec.STRING.fieldOf("category").forGetter(Candidate::category),
                Codec.STRING.listOf(0, 256).fieldOf("mods").forGetter(Candidate::mods),
                Codec.intRange(0, Integer.MAX_VALUE).fieldOf("instances").forGetter(Candidate::instances),
                Codec.intRange(2, Integer.MAX_VALUE).fieldOf("row").forGetter(Candidate::row),
                Codec.STRING.listOf(0, 64).optionalFieldOf("terms", List.of()).forGetter(Candidate::terms),
                Codec.STRING.optionalFieldOf("element").forGetter(Candidate::element),
                ResourceLocation.CODEC.listOf(0, 64).optionalFieldOf("reference_materials", List.of()).forGetter(Candidate::references)
        ).apply(fields, Candidate::new));

        public boolean languageOnly() { return id.startsWith("zh:"); }
    }

    public record Term(String id, String label, int row, List<ResourceLocation> referenceMaterials,
                       Optional<String> workshopModifier, Optional<ResourceLocation> runtimeTrait, Optional<String> usageKey) {
        static final Codec<Term> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.STRING.fieldOf("id").forGetter(Term::id),
                Codec.STRING.fieldOf("label").forGetter(Term::label),
                Codec.intRange(2, Integer.MAX_VALUE).fieldOf("row").forGetter(Term::row),
                ResourceLocation.CODEC.listOf(0, 64).optionalFieldOf("reference_materials", List.of()).forGetter(Term::referenceMaterials),
                Codec.STRING.optionalFieldOf("workshop_modifier").forGetter(Term::workshopModifier),
                ResourceLocation.CODEC.optionalFieldOf("runtime_trait").forGetter(Term::runtimeTrait),
                Codec.STRING.optionalFieldOf("usage_key").forGetter(Term::usageKey)
        ).apply(fields, Term::new));
    }

    public record ModifierTable(String sheet, List<Modifier> entries) {
        static final Codec<ModifierTable> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.STRING.fieldOf("sheet").forGetter(ModifierTable::sheet),
                Modifier.CODEC.listOf(0, 2048).fieldOf("entries").forGetter(ModifierTable::entries)
        ).apply(fields, ModifierTable::new));

        private void validate() {
            if (sheet.isBlank()) throw new IllegalArgumentException("A modifier survey requires a sheet name");
            var keys = new HashSet<String>();
            for (var entry : entries) {
                if (entry.id().isBlank() || entry.edition().isBlank() || entry.edition().contains("/")
                        || ResourceLocation.tryBuild("survey", entry.path()) == null || !keys.add(entry.path())
                        || entry.label().isBlank() || entry.category().isBlank() || entry.effect().isBlank()
                        || entry.acquisition().filter(String::isBlank).isPresent()
                        || entry.usageKey().filter(String::isBlank).isPresent()
                        || entry.missingRecipeKey().filter(String::isBlank).isPresent()
                        || entry.recipe().isPresent() && entry.workshopModifier().isPresent()
                        || entry.workshopModifier().filter(id -> id.isBlank() || ResourceLocation.tryParse(id)==null).isPresent()) {
                    throw new IllegalArgumentException("Invalid or repeated modifier reference " + entry.path());
                }
            }
        }
    }

    public record Modifier(String id, String label, String edition, String category, String effect, int row,
                           Optional<String> acquisition, Optional<String> workshopModifier, Optional<ResourceLocation> recipe,
                           List<ResourceLocation> referenceMaterials, Optional<String> usageKey, Optional<String> missingRecipeKey) {
        static final Codec<Modifier> CODEC = RecordCodecBuilder.create(fields -> fields.group(
                Codec.STRING.fieldOf("id").forGetter(Modifier::id),
                Codec.STRING.fieldOf("label").forGetter(Modifier::label),
                Codec.STRING.fieldOf("edition").forGetter(Modifier::edition),
                Codec.STRING.fieldOf("category").forGetter(Modifier::category),
                Codec.STRING.fieldOf("effect").forGetter(Modifier::effect),
                Codec.intRange(2, Integer.MAX_VALUE).fieldOf("row").forGetter(Modifier::row),
                Codec.STRING.optionalFieldOf("acquisition").forGetter(Modifier::acquisition),
                Codec.STRING.optionalFieldOf("workshop_modifier").forGetter(Modifier::workshopModifier),
                ResourceLocation.CODEC.optionalFieldOf("recipe").forGetter(Modifier::recipe),
                ResourceLocation.CODEC.listOf(0, 16).optionalFieldOf("reference_materials", List.of()).forGetter(Modifier::referenceMaterials),
                Codec.STRING.optionalFieldOf("usage_key").forGetter(Modifier::usageKey),
                Codec.STRING.optionalFieldOf("missing_recipe_key").forGetter(Modifier::missingRecipeKey)
        ).apply(fields, Modifier::new));

        private String path() { return edition + "/" + id; }
    }

    public static ResourceLocation candidateKey(ResourceLocation batch, String id) {
        String prefix = batch.getPath() + "/material/";
        if (!id.startsWith("zh:") && ResourceLocation.tryBuild(batch.getNamespace(), prefix + id) != null) {
            return batch.withPath(prefix + id);
        }
        return batch.withPath(batch.getPath() + "/language/" + Hashing.sha256().hashString(id, StandardCharsets.UTF_8));
    }

    public static ResourceLocation termKey(ResourceLocation batch, String id) {
        return batch.withPath(batch.getPath() + "/term/" + id);
    }

    public static ResourceLocation modifierKey(ResourceLocation batch, Modifier modifier) {
        return batch.withPath(batch.getPath() + "/modifier/" + modifier.path());
    }
}
