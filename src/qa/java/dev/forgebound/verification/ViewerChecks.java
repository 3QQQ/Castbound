package dev.forgebound.verification;

import dev.forgebound.compat.recipes.BrowserRecipe;
import dev.emi.emi.network.FillRecipeC2SPacket;
import io.netty.buffer.Unpooled;
import mezz.jei.api.constants.VanillaTypes;
import mezz.jei.api.gui.ingredient.IRecipeSlotView;
import mezz.jei.api.helpers.IStackHelper;
import mezz.jei.api.ingredients.IIngredientHelper;
import mezz.jei.api.ingredients.IIngredientType;
import mezz.jei.api.ingredients.ITypedIngredient;
import mezz.jei.api.ingredients.subtypes.UidContext;
import mezz.jei.api.recipe.RecipeIngredientRole;
import mezz.jei.api.recipe.RecipeType;
import mezz.jei.api.recipe.transfer.IRecipeTransferInfo;
import mezz.jei.api.recipe.transfer.IRecipeTransferHandler;
import mezz.jei.api.recipe.transfer.IRecipeTransferHandlerHelper;
import mezz.jei.api.registration.IRecipeTransferRegistration;
import mezz.jei.common.transfer.BasicRecipeTransferHandlerServer;
import mezz.jei.common.transfer.RecipeTransferUtil;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.lang.reflect.Proxy;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Stream;

import static dev.forgebound.verification.ReleaseChecks.check;

/** Exercises the real server transfer implementations. The client layout and mouse are not involved. */
final class ViewerChecks {
    private final List<IRecipeTransferInfo<?,?>> jei = new ArrayList<>();
    private final List<?> stations;

    ViewerChecks() throws Exception {
        var layout = Class.forName("dev.forgebound.compat.recipes.WorkshopRecipeTransfer").getDeclaredMethod("layouts");
        layout.setAccessible(true);
        stations=(List<?>)layout.invoke(null);
        var loader = getClass().getClassLoader();
        var helper = Proxy.newProxyInstance(loader,new Class<?>[]{IRecipeTransferHandlerHelper.class},(proxy,method,args) ->
                method.getName().equals("createUnregisteredRecipeTransferHandler")
                        ? Proxy.newProxyInstance(loader,new Class<?>[]{IRecipeTransferHandler.class},(ignored,call,values)->null) : null);
        var registration=Proxy.newProxyInstance(loader,new Class<?>[]{IRecipeTransferRegistration.class},(proxy,method,args)->{
            if(method.getName().equals("getTransferHelper"))return helper;
            if(method.getName().equals("addRecipeTransferHandler")){
                if(args[0] instanceof IRecipeTransferInfo<?,?> info)jei.add(info);
                if(args[0] instanceof IRecipeTransferHandler<?,?> handler)
                    jei.add((IRecipeTransferInfo<?,?>)CatalogChecks.get(handler,"info"));
            }
            return null;
        });
        var types=new EnumMap<BrowserRecipe.Category,RecipeType<BrowserRecipe>>(BrowserRecipe.Category.class);
        for(var category:BrowserRecipe.Category.values())types.put(category,type(category));
        var method=Class.forName("dev.forgebound.compat.recipes.ForgeboundJeiTransfers").getDeclaredMethod("register",
                IRecipeTransferRegistration.class,Map.class,boolean.class);
        method.setAccessible(true);
        method.invoke(null,registration,types,true);
    }

    private static RecipeType<BrowserRecipe> type(BrowserRecipe.Category category) {
        return RecipeType.create(category.id.getNamespace(),category.id.getPath(),BrowserRecipe.class);
    }

    @SuppressWarnings("unchecked")
    List<Slot> fill(ServerPlayer player,AbstractContainerMenu menu,BrowserRecipe recipe,List<ItemStack> stacks,boolean useEmi) throws Exception {
        player.containerMenu=menu;
        for(int i=0;i<stacks.size();i++)player.getInventory().setItem(i,stacks.get(i).copy());
        var entry=(IRecipeTransferInfo<AbstractContainerMenu,BrowserRecipe>)jei.stream()
                .filter(value->value.getRecipeType().equals(type(recipe.station().category))
                        && value.getMenuType().orElseThrow().equals(menu.getType())).findFirst().orElseThrow();
        check(entry.canHandle(menu,recipe),"No JEI layout for "+recipe.id());
        var targets=entry.getRecipeSlots(menu,recipe);
        var supplies=entry.getInventorySlots(menu,recipe);
        Object plan=null;
        for(var group:stations)if(CatalogChecks.get(group,"type").equals(menu.getType())) plan=group;
        Objects.requireNonNull(plan);
        var method=plan.getClass().getDeclaredMethod("slots",AbstractContainerMenu.class,BrowserRecipe.class);
        method.setAccessible(true);
        check(targets.equals(method.invoke(plan,menu,recipe)) && stacks.size()==targets.size(),"Layout mismatch "+recipe.id());
        if(useEmi) {
            var input=(Function<AbstractContainerMenu,List<Slot>>)CatalogChecks.get(plan,"supplies");
            var output=(Function<AbstractContainerMenu,Slot>)CatalogChecks.get(plan,"output");
            var sources=Stream.concat(input.apply(menu).stream(),targets.stream()).distinct().toList();
            var packet=new FillRecipeC2SPacket(menu,0,sources,targets,output.apply(menu),stacks.stream().map(ItemStack::copy).toList());
            var buf=new RegistryFriendlyByteBuf(Unpooled.buffer(),player.registryAccess());
            try {
                packet.write(buf);
                new FillRecipeC2SPacket(buf).apply(player);
            } finally {buf.release();}
        } else {
            var inventory=new LinkedHashMap<Slot,ItemStack>();
            Stream.concat(targets.stream(),supplies.stream()).filter(Slot::hasItem)
                    .forEach(slot->inventory.put(slot,slot.getItem().copy()));
            var inputs=stacks.stream().<IRecipeSlotView>map(stack->new View(List.of(stack))).toList();
            var moves=RecipeTransferUtil.getRecipeTransferOperations(new StackKeys(),inventory,inputs,targets);
            check(moves.missingItems.isEmpty() && !moves.results.isEmpty(),"Missing JEI stock "+moves.missingItems);
            var set=BasicRecipeTransferHandlerServer.class.getMethod("setItemsWithResult", Player.class,List.class,List.class,List.class,boolean.class,boolean.class);
            check(Boolean.TRUE.equals(set.invoke(null,player,moves.results,targets,supplies,false,entry.requireCompleteSets(menu,recipe))),"JEI rejected "+recipe.id());
        }
        menu.broadcastChanges();
        for(int i=0;i<targets.size();i++)check(ItemStack.matches(stacks.get(i),targets.get(i).getItem()),
                "Wrong transfer quantity in "+recipe.id()+" at "+i);
        return targets;
    }

    private record Typed(ItemStack getIngredient) implements ITypedIngredient<ItemStack> {
        @Override public IIngredientType<ItemStack> getType() { return VanillaTypes.ITEM_STACK; }
        public ITypedIngredient<ItemStack> normalize(IIngredientHelper<ItemStack> helper) { return new Typed(getIngredient.copyWithCount(1)); }
    }
    private record View(List<ItemStack> stacks) implements IRecipeSlotView {
        @Override public Stream<ITypedIngredient<?>> getAllIngredients() { return stacks.stream().<ITypedIngredient<?>>map(Typed::new); }
        public List<ITypedIngredient<?>> getAllIngredientsList() { return getAllIngredients().toList(); }
        @Override public Optional<ITypedIngredient<?>> getDisplayedIngredient() { return getAllIngredients().findFirst(); }
        public Stream<ITypedIngredient<?>> getDisplayedIngredients() { return getDisplayedIngredient().stream(); }
        public Optional<TagKey<?>> getTagKey() { return Optional.empty(); }
        @Override public RecipeIngredientRole getRole() { return RecipeIngredientRole.INPUT; }
        @Override public void drawHighlight(GuiGraphics graphics,int color) {}
        @Override public Optional<String> getSlotName() { return Optional.empty(); }
    }
    @SuppressWarnings("removal")
    private static final class StackKeys implements IStackHelper {
        @Override public Object getUidForStack(ItemStack stack,UidContext context) { return List.of(stack.getItem(),stack.getComponentsPatch()); }
        @Override public Object getUidForStack(ITypedIngredient<ItemStack> ingredient,UidContext context) { return getUidForStack(ingredient.getIngredient(),context); }
        @Override public boolean isEquivalent(ItemStack first,ItemStack second,UidContext context) { return ItemStack.isSameItemSameComponents(first,second); }
        @Override public String getUniqueIdentifierForStack(ItemStack stack,UidContext context) { return getUidForStack(stack,context).toString(); }
    }
}
