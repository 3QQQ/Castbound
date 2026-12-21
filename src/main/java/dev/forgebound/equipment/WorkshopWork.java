package dev.forgebound.equipment;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.Event;

import java.util.function.IntConsumer;
import java.util.function.Predicate;

/** Optional work plans. Extensions can narrow a batch, never bypass its normal permissions. */
public abstract class WorkshopWork extends Event {
    public final ServerPlayer player;
    public final ItemStack tool;
    public final BlockPos center;
    public final BlockState original;

    private WorkshopWork(ServerPlayer player, ItemStack tool, BlockPos center, BlockState original) {
        this.player = player;
        this.tool = tool;
        this.center = center.immutable();
        this.original = original;
    }

    public static boolean extraBreak() {
        return ToolAreaMining.isExtraBreak();
    }

    /** Optional preference among real inventory bolts, without creating or copying ammunition. */
    public static final class Ammo extends Event {
        public final ServerPlayer player;
        public final ItemStack launcher;
        private Predicate<ItemStack> preference=stack->false;
        public Ammo(ServerPlayer player,ItemStack launcher) {this.player=player;this.launcher=launcher;}
        public void prefer(Predicate<ItemStack> predicate){preference=preference.or(predicate);}
        boolean preferred(ItemStack stack){return preference.test(stack);}
    }

    /** A planned carving can be declined before any block or wear changes. */
    public static final class Carve extends WorkshopWork {
        public final net.minecraft.world.level.block.Block result;
        private boolean allowed=true;
        Carve(ServerPlayer player,ItemStack tool,BlockPos center,BlockState original,
              net.minecraft.world.level.block.Block result) {
            super(player,tool,center,original);
            this.result=result;
        }
        public void decline(){allowed=false;}
        public boolean allowed(){return allowed;}
    }

    /** Emitted once for the successful primary use, not every neighbour in an area. */
    public static final class Finish extends WorkshopWork {
        public enum Task { SURFACE, CARVE, SHEAR }
        public final Task task;
        private Finish(ServerPlayer player, ItemStack tool, BlockPos pos, Task task) {
            super(player,tool,pos,player.serverLevel().getBlockState(pos));
            this.task=task;
        }
        static void post(net.minecraft.world.entity.player.Player player, ItemStack tool, BlockPos pos, Task task) {
            if(player instanceof ServerPlayer server && !player.hasInfiniteMaterials() && EquipmentContent.isWorkingGear(tool))
                net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new Finish(server,tool,pos,task));
        }
    }

    public static final class Area extends WorkshopWork {
        private Predicate<BlockPos> filter = pos -> true;
        private IntConsumer completion = count -> {};

        Area(ServerPlayer player, ItemStack tool, BlockPos center, BlockState original) {
            super(player, tool, center, original);
        }

        public void restrict(Predicate<BlockPos> test) { filter = filter.and(test); }
        boolean allows(BlockPos pos) { return filter.test(pos); }
        public void afterExtras(IntConsumer handler) { completion = completion.andThen(handler); }
        void complete(int count) { if(count>0 && !tool.isEmpty())completion.accept(count); }
    }

    public static final class Field extends WorkshopWork {
        public final boolean trained;
        public final boolean area;
        private Direction direction;
        private Predicate<BlockState> filter = crop -> true;
        private IntConsumer completion = count -> {};

        public Field(ServerPlayer player, ItemStack tool, BlockPos center, boolean trained, boolean area) {
            super(player, tool, center, player.serverLevel().getBlockState(center));
            this.trained = trained;
            this.area = area;
            direction = player.getDirection();
        }

        public Direction direction() { return direction; }
        public void align(Direction row) { if (row.getAxis().isHorizontal()) direction = row; }
        public void restrict(Predicate<BlockState> test) { filter = filter.and(test); }
        public boolean allows(BlockPos pos) {
            var level = player.serverLevel();
            return level.hasChunkAt(pos) && filter.test(level.getBlockState(pos));
        }
        public void onSuccess(IntConsumer handler) { completion = completion.andThen(handler); }
        public void complete(int count) { if (count > 0 && !tool.isEmpty()) completion.accept(count); }
    }
}
