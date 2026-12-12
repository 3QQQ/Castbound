package dev.forgebound;

import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** Associates one machine's persisted state with a single dropped block item. */
public final class StatefulBlockDrops {
    private StatefulBlockDrops() {}

    public static List<ItemStack> preserveOne(List<ItemStack> drops, Item item, Consumer<ItemStack> store) {
        for (int index = 0; index < drops.size(); index++) {
            var drop = drops.get(index);
            if (!drop.is(item)) continue;
            if (drop.getCount() == 1) {
                store.accept(drop);
                return drops;
            }
            var preserved = drop.copyWithCount(1);
            store.accept(preserved);
            var split = new ArrayList<>(drops);
            split.set(index, preserved);
            split.add(index + 1, drop.copyWithCount(drop.getCount() - 1));
            return split;
        }
        return drops;
    }
}
