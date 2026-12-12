package dev.forgebound.compat;

import dev.forgebound.Forgebound;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.repository.Pack;
import net.minecraft.server.packs.repository.PackSource;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.event.AddPackFindersEvent;

public final class BuiltInCompatibilityPacks {
    public static final String IE_VOLTMETER_VERSION = "12.4.2-194";
    private BuiltInCompatibilityPacks() {}

    public static void register(AddPackFindersEvent event) {
        if (event.getPackType() != PackType.SERVER_DATA) return;
        if (isVersion("malum", "1.8.2") && isVersion("undergarden", "0.9.6")) {
            add(event, "malum_undergarden", "Castbound Malum and Undergarden Repair");
        }
        if (BuiltInRegistries.MOB_EFFECT.containsKey(ResourceLocation.fromNamespaceAndPath("undergarden","chilly"))
                && BuiltInRegistries.ITEM.containsKey(ResourceLocation.fromNamespaceAndPath("undergarden","froststeel_ingot"))) {
            add(event, "undergarden_froststeel", "Castbound Undergarden Froststeel", Pack.Position.BOTTOM);
        }
        if (isVersion("malum", "1.8.2") && isVersion("create", "6.0.10")) {
            add(event, "malum_create", "Castbound Malum and Create Milling");
        }
        if (isVersion("hexforged_artifices", "0.0.2-alpha")) {
            add(event, "hexforged_tags", "Castbound Hexforged Stabilizer Fix");
        }
        if (isVersion("silentgear", "4.2.1.1")) {
            if (missingRecipeType("bonsaitrees2:sapling")) {
                add(event, "silentgear_bonsai_absent", "Castbound Silent Gear Bonsai Compatibility");
            }
            if (missingRecipeType("woodcutter:woodcutting")) {
                add(event, "silentgear_woodcutter_absent", "Castbound Silent Gear Woodcutter Compatibility");
            }
        }
        if (isVersion("sgearmetalworks", "1.21.1-1.5.0") && missingRecipeType("productivebees:advanced_beehive")) {
            add(event, "sgearmetalworks_bees_absent", "Castbound Metalworks Bee Compatibility");
        }
    }

    private static void add(AddPackFindersEvent event, String path, String name) {
        add(event,path,name,Pack.Position.TOP);
    }

    private static void add(AddPackFindersEvent event, String path, String name, Pack.Position position) {
        event.addPackFinders(ResourceLocation.fromNamespaceAndPath(Forgebound.MOD_ID, "compat/" + path),
                PackType.SERVER_DATA, Component.literal(name), PackSource.BUILT_IN, true, position);
    }

    public static boolean isVersion(String modId, String version) {
        return ModList.get().getModContainerById(modId)
                .filter(mod -> mod.getModInfo().getVersion().toString().equals(version)).isPresent();
    }

    public static boolean missingRecipeType(String id) {
        return !BuiltInRegistries.RECIPE_SERIALIZER.containsKey(ResourceLocation.parse(id));
    }
}
