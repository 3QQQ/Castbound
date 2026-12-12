package dev.forgebound.verification;

import dev.shadowsoffire.apotheosis.affix.AffixHelper;
import dev.shadowsoffire.apotheosis.loot.RarityRegistry;
import dev.shadowsoffire.apotheosis.socket.SocketHelper;
import dev.shadowsoffire.apotheosis.socket.gem.GemRegistry;
import dev.shadowsoffire.apotheosis.socket.gem.Purity;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.ItemStack;

import static dev.forgebound.verification.ReleaseChecks.check;

final class AffixChecks {
    static ItemStack socket(WorldChecks test,ItemStack item) {
        var pos = test.bench.north(2);
        test.place(pos,"apotheosis:reforging_table");
        var menu = test.menu(pos);
        test.player.experienceLevel = 100;
        var rarity = RarityRegistry.INSTANCE.getValue(ResourceLocation.parse("apotheosis:rare"));
        menu.getSlot(1).set(new ItemStack(rarity.getMaterial(),64));
        menu.getSlot(2).set(WorldChecks.item("apotheosis:sigil_of_rebirth").copyWithCount(64));
        menu.getSlot(0).set(item.copy());
        menu.slotsChanged(test.player.getInventory());
        for (int i=3; i<=5; i++) {
            if (!menu.getSlot(i).hasItem() || !menu.getSlot(i).mayPickup(test.player)) continue;
            menu.clicked(i,0,ClickType.PICKUP,test.player);
            var applied = menu.getCarried().copy();
            if (SocketHelper.getSockets(applied)==0) SocketHelper.setSockets(applied,1);
            var gem = GemRegistry.INSTANCE.getValues().stream().map(entry -> entry.toStack(Purity.PERFECT))
                    .filter(candidate -> SocketHelper.canSocketGemInItem(applied,candidate)).findFirst().orElseThrow();
            var result = SocketHelper.socketGemInItem(applied,gem);
            verify(result);
            return result;
        }
        throw new IllegalStateException("No reforging output");
    }

    static void verify(ItemStack stack) {
        check(AffixHelper.hasAffixes(stack) && SocketHelper.getGems(stack).streamValidGems().count()==1,"Lost affix or gem");
    }
}
