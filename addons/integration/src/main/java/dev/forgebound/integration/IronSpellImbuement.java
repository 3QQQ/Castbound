package dev.forgebound.integration;

import dev.forgebound.api.v1.ForgeboundApi;
import dev.forgebound.equipment.EquipmentContent;
import dev.forgebound.equipment.ExternalUpgradeState;
import dev.forgebound.equipment.ToolKind;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.lang.reflect.Method;
import java.util.Map;

/** Shares paid imbuements with the native spell interfaces without introducing a provider-owned saved component. */
public final class IronSpellImbuement {
    public static final ResourceLocation UPGRADE = id(Integration.ID,"irons_spell_imbuement");
    private static final ResourceLocation NATIVE = id("irons_spellbooks","spell_container");
    private static final ResourceLocation SCROLL = id("irons_spellbooks","scroll");

    private IronSpellImbuement() {}

    static void register() {
        ForgeboundApi.registerTrait(UPGRADE,new ForgeboundApi.Trait() {});
        ForgeboundApi.registerTrait(id(Integration.ID,"irons_magic_cloth_mana"),new ForgeboundApi.Trait() {});
        ForgeboundApi.registerTrait(id(Integration.ID,"irons_mithril_weave_mana"),new ForgeboundApi.Trait() {});
    }

    public static boolean managed(ItemStack stack) {
        return stack != null && EquipmentContent.externalUpgradeState(stack,UPGRADE).isPresent();
    }

    public static boolean hasVisibleImbuement(ItemStack stack) {
        return managed(stack) && IronUpgradeViews.visible(stack,UPGRADE);
    }

    public static boolean isScroll(ItemStack stack) {
        return BuiltInRegistries.ITEM.getKey(stack.getItem()).equals(SCROLL);
    }

    public static Object nativeView(ItemStack stack,boolean create) {
        if (stack == null || stack.isEmpty() || nativeData(stack) != null) return null;
        var state = EquipmentContent.externalUpgradeState(stack,UPGRADE).orElse(null);
        if (state == null || !IronUpgradeViews.visible(stack,UPGRADE)) {
            return create && chest(stack) ? invoke(Native.EMPTY,null,1,true,true) : null;
        }
        var spell = state.levels().entrySet().stream().findFirst().orElse(null);
        var value = spell == null ? null : invoke(Native.LOOKUP,null,spell.getKey());
        if (value == null || !spell.getKey().equals(invoke(Native.ID,value))
                || !(boolean)invoke(Native.ENABLED,value)) return invoke(Native.EMPTY,null,1,true,chest(stack));
        var scratch = stack.copy();
        EquipmentContent.setExternalUpgradeState(scratch,UPGRADE,null);
        return invoke(Native.IMBUE,null,value,spell.getValue(),scratch);
    }

    public static ItemStack applied(ItemStack base,ItemStack scroll,ItemStack preview) {
        var world = Integration.nativeCraftingLevel();
        if (world == null || nativeData(base) != null) return preview;
        var paid = spell(nativeData(scroll));
        var imbued = spell(nativeData(preview));
        if (paid == null || !paid.equals(imbued)) return preview;

        var result = EquipmentContent.externalUpgradeResult(world,base,UPGRADE);
        if (result.isEmpty()) return ItemStack.EMPTY;
        String slot = chest(base) ? "chest" : "mainhand";
        EquipmentContent.setExternalUpgradeState(result,UPGRADE,new ExternalUpgradeState(slot,Map.of(imbued.id(),imbued.level())));
        return result;
    }

    public static ItemStack shriven(ItemStack preview) {
        var world = Integration.nativeCraftingLevel();
        return world == null ? preview : EquipmentContent.removeExternalUpgrade(world,preview,UPGRADE);
    }

    private static boolean chest(ItemStack stack) {
        return EquipmentContent.gearKind(stack) == ToolKind.PLATE_CHESTPLATE && EquipmentContent.isWorkingGear(stack);
    }

    private static Object nativeData(ItemStack stack) {
        return BuiltInRegistries.DATA_COMPONENT_TYPE.getOptional(NATIVE).map(stack::get).orElse(null);
    }

    private static Spell spell(Object container) {
        if (container == null) return null;
        var data = invoke(Native.AT,container,0);
        int level = (int)invoke(Native.LEVEL,data);
        if (level <= 0) return null;
        var spell = invoke(Native.SPELL,data);
        return new Spell((ResourceLocation)invoke(Native.ID,spell),level);
    }

    private static Object invoke(Method method,Object receiver,Object... arguments) {
        try {
            return method.invoke(receiver,arguments);
        } catch (ReflectiveOperationException exception) {
            throw new IllegalStateException("Could not resolve an Iron's spell container",exception);
        }
    }

    private static ResourceLocation id(String namespace,String name) { return ResourceLocation.fromNamespaceAndPath(namespace,name); }

    private record Spell(ResourceLocation id,int level) {}

    private static final class Native {
        private static final Method LOOKUP, ID, ENABLED, EMPTY, IMBUE, AT, SPELL, LEVEL;

        static {
            try {
                var root = "io.redspace.ironsspellbooks.api.";
                var registry = Class.forName(root+"registry.SpellRegistry");
                var type = Class.forName(root+"spells.AbstractSpell");
                var container = Class.forName(root+"spells.ISpellContainer");
                var spellData = Class.forName(root+"spells.SpellData");
                LOOKUP = registry.getMethod("getSpell",ResourceLocation.class);
                ID = type.getMethod("getSpellResource");
                ENABLED = type.getMethod("isEnabled");
                EMPTY = container.getMethod("create",int.class,boolean.class,boolean.class);
                IMBUE = container.getMethod("createImbuedContainer",type,int.class,ItemStack.class);
                AT = container.getMethod("getSpellAtIndex",int.class);
                SPELL = spellData.getMethod("getSpell");
                LEVEL = spellData.getMethod("getLevel");
            } catch (ReflectiveOperationException exception) {
                throw new IllegalStateException("Could not link Iron's spell container API",exception);
            }
        }
    }
}
