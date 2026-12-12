package dev.forgebound.processing;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.Objects;
import java.util.function.BiConsumer;

/** Progress and atomic input/output settlement shared by timed item processes. */
public final class MachineWork {
    public interface BatchTicks {
        boolean supportsBatchTicks();
        void advanceAdditionalTicks(int ticks);
    }

    private final Runnable changed;
    private ResourceLocation recipe;
    private int progress;

    public MachineWork(Runnable changed) { this.changed = changed; }

    public record Signature(ItemStack input, ItemStack result, int count, int ticks) {
        public Signature {
            input = input.copyWithCount(1);
            result = result.copy();
        }

        public boolean matches(ItemStack stack, ItemStack output, int amount, int duration) {
            return count == amount && ticks == duration && ItemStack.isSameItemSameComponents(input, stack)
                    && ItemStack.matches(result, output);
        }
    }

    public int progress() { return progress; }

    public int progressFor(ResourceLocation candidate) { return Objects.equals(recipe,candidate) ? progress : 0; }

    public boolean select(ResourceLocation next, boolean signatureMatches) {
        if (Objects.equals(next, recipe) && signatureMatches) return false;
        recipe = next;
        progress = 0;
        changed.run();
        return true;
    }

    public boolean advance(int duration) {
        return advance(duration,1);
    }

    public boolean advance(int duration, int ticks) {
        if (ticks > 0 && progress < duration) {
            progress += Math.min(ticks,duration-progress);
            changed.run();
        }
        return progress >= duration;
    }

    public void reset() {
        if (progress == 0) return;
        progress = 0;
        changed.run();
    }

    public static boolean fits(ItemStack existing, ItemStack result, int slotLimit) {
        int limit = Math.min(slotLimit, result.getMaxStackSize());
        return !result.isEmpty() && (existing.isEmpty() || ItemStack.isSameItemSameComponents(existing, result))
                && existing.getCount() <= limit - result.getCount();
    }

    public boolean finish(Signature plan, ItemStack input, ItemStack output, int slotLimit,
                          BiConsumer<ItemStack, ItemStack> write) {
        if (recipe == null || plan.ticks() <= 0 || progress < plan.ticks()
                || plan.count() <= 0 || input.getCount() < plan.count() || !ItemStack.isSameItemSameComponents(plan.input(), input)
                || !fits(output, plan.result(), slotLimit)) return false;
        var remainder = input.copyWithCount(input.getCount() - plan.count());
        var product = plan.result().copyWithCount(output.getCount() + plan.result().getCount());
        write.accept(remainder, product);
        reset();
        return true;
    }

    public void save(CompoundTag tag, String progressKey) {
        tag.putInt(progressKey, progress);
        if (recipe != null) tag.putString("recipe", recipe.toString());
    }

    public void load(CompoundTag tag, String progressKey) {
        load(tag, progressKey, true);
    }

    /** A legacy save can omit the batch. A present but unreadable batch cannot prove paid work. */
    public void load(CompoundTag tag, String progressKey, boolean batchReadable) {
        String id = tag.getString("recipe");
        recipe = id.isBlank() ? null : ResourceLocation.tryParse(id);
        progress = recipe == null || !batchReadable ? 0 : Math.clamp(tag.getInt(progressKey), 0, 12000);
    }
}
