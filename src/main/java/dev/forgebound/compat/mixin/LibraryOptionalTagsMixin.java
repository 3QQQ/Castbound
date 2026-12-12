package dev.forgebound.compat.mixin;

import dev.forgebound.compat.BuiltInCompatibilityPacks;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.tags.TagEntry;
import net.minecraft.tags.TagLoader;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

import java.util.List;
import java.util.Map;
import java.util.Set;

@Mixin(TagLoader.class)
abstract class LibraryOptionalTagsMixin {
    private static final Set<String> OPTIONAL_MATERIAL_MODS = Set.of("moremetals", "justanotheroresmod",
            "nethermaterials", "essentiallysapphire", "essentiallyopal");

    @Shadow @Final private String directory;

    @Inject(method = "load", at = @At("RETURN"))
    private void forgebound$keepLibraryItemTags(ResourceManager resources,
            CallbackInfoReturnable<Map<ResourceLocation, List<TagLoader.EntryWithSource>>> callback) {
        if (!directory.equals("tags/item") || !BuiltInCompatibilityPacks.isVersion("justanotherlibrarymod", "1.0.0")) return;
        callback.getReturnValue().forEach((tag, entries) -> {
            if (!tag.getNamespace().equals("justanotherlibrarymod")) return;
            entries.replaceAll(source -> {
                var entry = source.entry();
                if (source.source().equals("mod/justanotherlibrarymod") && !source.remove() && !entry.isTag() && entry.isRequired()
                        && OPTIONAL_MATERIAL_MODS.contains(entry.getId().getNamespace())
                        && !BuiltInRegistries.ITEM.containsKey(entry.getId())) {
                    return new TagLoader.EntryWithSource(TagEntry.optionalElement(entry.getId()), source.source());
                }
                return source;
            });
        });
    }
}
