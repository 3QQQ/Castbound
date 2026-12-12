package dev.forgebound.material;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.ResourceLocation;

/** Expected values for the context-free loot number providers used by sieves. */
final class LootRolls {
    private static final ResourceLocation INTERVAL_DROP = ResourceLocation.parse("fossilslegacy:loot_one_item_of_many_random");
    private static final JsonElement HOT_KILL = com.google.gson.JsonParser.parseString("""
            [{"condition":"minecraft:any_of","terms":[
              {"condition":"minecraft:entity_properties","entity":"this","predicate":{"flags":{"is_on_fire":true}}},
              {"condition":"minecraft:entity_properties","entity":"direct_attacker","predicate":{
                "equipment":{"mainhand":{"predicates":{"minecraft:enchantments":[{"enchantments":"#minecraft:smelts_loot"}]}}}}}
            ]}]
            """);

    private LootRolls() {}

    static double expectedCount(JsonElement value) {
        var distribution = distribution(value, true);
        return distribution == null ? Double.NaN : distribution.mean();
    }

    static AcquisitionProcessSources.Amount singleItemRolls(JsonObject table, ResourceLocation item) {
        if (table == null || !unmodified(table) || !(table.get("pools") instanceof JsonArray pools)) return null;
        int min = 0;
        double mean = 0;
        for (var value : pools) {
            if (!(value instanceof JsonObject pool) || !unmodified(pool) || !withoutLuck(pool)
                    || !(pool.get("entries") instanceof JsonArray entries) || entries.size() != 1
                    || !(entries.get(0) instanceof JsonObject entry) || !unmodified(entry)
                    || !ResourceLocation.withDefaultNamespace("item").equals(AcquisitionRecipes.location(entry.get("type")))
                    || !item.equals(AcquisitionRecipes.location(entry.get("name")))) continue;
            var rolls = distribution(pool.get("rolls"), true);
            if (rolls != null && rolls.max() <= Integer.MAX_VALUE - min) {
                min += (int)rolls.min();
                mean += rolls.mean();
            }
        }
        return mean > 0 ? new AcquisitionProcessSources.Amount(min, mean) : null;
    }

    /** Expected item yield from unconditioned weighted entries with default stack counts. */
    static double weightedItem(JsonObject table, ResourceLocation item) {
        if (!(table.get("pools") instanceof JsonArray pools) || !unmodified(table)) return 0;
        double result = 0;
        for (var rawPool : pools) {
            if (!(rawPool instanceof JsonObject pool) || !unmodified(pool)
                    || !withoutLuck(pool)
                    || !(pool.get("entries") instanceof JsonArray entries)) return 0;
            double rolls = expectedCount(pool.get("rolls"));
            if (!Double.isFinite(rolls)) return 0;
            long weight = 0;
            long selected = 0;
            for (var rawEntry : entries) {
                if (!(rawEntry instanceof JsonObject entry) || !unmodified(entry) || entry.has("quality")) return 0;
                var type = AcquisitionRecipes.location(entry.get("type"));
                long entryWeight = entry.has("weight") ? entry.get("weight").getAsInt() : 1;
                if (entryWeight < 0 || type == null) return 0;
                switch (type.toString()) {
                    case "minecraft:item" -> {
                        if (item.equals(AcquisitionRecipes.location(entry.get("name")))) selected += entryWeight;
                    }
                    case "minecraft:empty" -> { }
                    default -> { return 0; }
                }
                weight += entryWeight;
            }
            if (weight > 0) result += rolls * selected / weight;
        }
        return result;
    }

    static boolean unmodified(JsonObject object) {
        for (var field : java.util.List.of("conditions", "functions")) {
            if (object.has(field) && (!(object.get(field) instanceof JsonArray array) || !array.isEmpty())) return false;
        }
        return true;
    }

    static boolean withoutLuck(JsonObject pool) {
        if (!pool.has("bonus_rolls")) return true;
        var bonus = distribution(pool.get("bonus_rolls"), false);
        return bonus != null && bonus.max() == 0;
    }

    /** Base yield of a single mob drop with no Looting enchantment applied. */
    static AcquisitionProcessSources.Amount baseMobDrop(JsonObject table, ResourceLocation item) {
        if (!unmodified(table) || !(table.get("pools") instanceof JsonArray pools)) return null;
        for (var rawPool : pools) {
            if (!(rawPool instanceof JsonObject pool) || !unmodified(pool) || !withoutLuck(pool)
                    || !(pool.get("entries") instanceof JsonArray entries) || entries.size() != 1
                    || !(entries.get(0) instanceof JsonObject entry) || entry.has("conditions")
                    || !ResourceLocation.withDefaultNamespace("item").equals(AcquisitionRecipes.location(entry.get("type")))
                    || !item.equals(AcquisitionRecipes.location(entry.get("name")))) continue;
            if (expectedCount(pool.get("rolls")) != 1) return null;
            var amount = new Distribution(1, 1, 1);
            if (entry.get("functions") instanceof JsonArray functions) for (var raw : functions) {
                if (!(raw instanceof JsonObject function) || function.has("conditions")) return null;
                var type = AcquisitionRecipes.location(function.get("function"));
                if (ResourceLocation.withDefaultNamespace("enchanted_count_increase").equals(type)
                        && ResourceLocation.withDefaultNamespace("looting").equals(AcquisitionRecipes.location(function.get("enchantment")))) continue;
                if (!ResourceLocation.withDefaultNamespace("set_count").equals(type)) return null;
                var count = distribution(function.get("count"), true);
                if (count == null) return null;
                amount = function.has("add") && function.get("add").getAsBoolean()
                        ? new Distribution(amount.min() + count.min(), amount.max() + count.max(), amount.mean() + count.mean()) : count;
            }
            return new AcquisitionProcessSources.Amount((int) amount.min(), amount.mean());
        }
        return null;
    }

    /** Marginal yield of the selected item at zero Luck and Fortune, without an explosion. */
    static AcquisitionProcessSources.Amount harvest(JsonObject table, ResourceLocation item, net.minecraft.world.item.ItemStack tool,
            net.minecraft.core.HolderLookup.Provider registries) {
        return harvest(table,item,tool,registries,null);
    }

    static AcquisitionProcessSources.Amount harvest(JsonObject table, ResourceLocation item, net.minecraft.world.item.ItemStack tool,
            net.minecraft.core.HolderLookup.Provider registries, net.minecraft.world.level.block.state.BlockState state) {
        return calculate(table,item,tool,registries,state,false);
    }

    /** Marginal yield after an unenchanted player defeat, including ordinary Looting-neutral pools. */
    static AcquisitionProcessSources.Amount playerDefeat(JsonObject table, ResourceLocation item,
                                                         net.minecraft.core.HolderLookup.Provider registries) {
        return calculate(table,item,net.minecraft.world.item.ItemStack.EMPTY,registries,null,true);
    }

    static AcquisitionProcessSources.Amount playerDefeat(JsonObject table, ResourceLocation item,
                                                         net.minecraft.core.HolderLookup.Provider registries, CompoundTag entityState) {
        if (table == null) return null;
        var conditioned = table.deepCopy();
        bindEntityState(conditioned, entityState);
        return playerDefeat(conditioned, item, registries);
    }

    private static void bindEntityState(JsonElement value, CompoundTag entityState) {
        if (value instanceof JsonArray elements) {
            elements.forEach(element -> bindEntityState(element, entityState));
            return;
        }
        if (!(value instanceof JsonObject node)) return;
        if (ResourceLocation.withDefaultNamespace("entity_properties").equals(AcquisitionRecipes.location(node.get("condition")))
                && new JsonPrimitive("this").equals(node.get("entity")) && node.get("predicate") instanceof JsonObject predicate
                && predicate.size() == 1 && predicate.get("nbt") instanceof JsonPrimitive pattern && pattern.isString()) {
            try {
                var wanted = TagParser.parseTag(pattern.getAsString());
                if (!entityState.getAllKeys().containsAll(wanted.getAllKeys())) return;
                boolean matches = NbtUtils.compareNbt(wanted, entityState, true);
                node.remove("entity");
                node.remove("predicate");
                node.addProperty("condition", "minecraft:random_chance");
                node.addProperty("chance", matches ? 1 : 0);
            } catch (com.mojang.brigadier.exceptions.CommandSyntaxException malformed) {
                // Keep unsupported predicates for the conservative loot evaluator.
            }
            return;
        }
        node.entrySet().forEach(entry -> bindEntityState(entry.getValue(), entityState));
    }

    private static AcquisitionProcessSources.Amount calculate(JsonObject table, ResourceLocation item, net.minecraft.world.item.ItemStack tool,
            net.minecraft.core.HolderLookup.Provider registries, net.minecraft.world.level.block.state.BlockState state, boolean playerDefeat) {
        if (state!=null && table!=null && table.get("functions") instanceof JsonArray functions
                && functions.asList().stream().allMatch(value -> neutralHarvestFunction(value, tool))) {
            table = table.deepCopy();
            table.remove("functions");
        }
        if (table == null || !unmodified(table) || !(table.get("pools") instanceof JsonArray pools)) return null;
        int minimum = 0;
        double mean = 0;
        for (var raw : pools) {
            if (!(raw instanceof JsonObject pool) || !(pool.get("entries") instanceof JsonArray entries)) return null;
            if (!mentions(entries, item)) continue;
            if (!withoutLuck(pool)) return null;
            double chance = conditions(pool, tool, registries, state, playerDefeat);
            if (chance == 0) continue;
            var rolls = distribution(pool.get("rolls"), true);
            if (!Double.isFinite(chance) || rolls == null) return null;
            double weights = 0, weighted = 0;
            int least = Integer.MAX_VALUE;
            for (var rawEntry : entries) {
                if (!(rawEntry instanceof JsonObject entry)) return null;
                var outcome = entry(entry, item, tool, registries, state, pool.get("functions"), playerDefeat);
                if (outcome == null) return null;
                if (outcome.chance == 0) continue;
                // Random eligibility in a competing pool changes the denominator on each draw.
                if (entries.size() > 1 && (outcome.chance != 1 || entry.has("children"))) return null;
                int weight = entry.has("weight") ? entry.get("weight").getAsInt() : 1;
                if (weight <= 0) continue;
                weights += weight;
                weighted += weight * outcome.mean;
                least = Math.min(least, outcome.chance == 1 ? outcome.minimum : 0);
            }
            if (weights > 0) {
                mean += chance * rolls.mean() * weighted / weights;
                if (chance == 1) minimum += (int) rolls.min() * least;
            }
        }
        return mean > 0 ? new AcquisitionProcessSources.Amount(minimum, mean) : null;
    }

    private static boolean neutralHarvestFunction(JsonElement value, net.minecraft.world.item.ItemStack tool) {
        if (!(value instanceof JsonObject function) || function.has("conditions")) return false;
        var id = AcquisitionRecipes.location(function.get("function"));
        if (ResourceLocation.withDefaultNamespace("explosion_decay").equals(id)) return true;
        // The Aether only doubles this drop for native skyroot tools.
        return ResourceLocation.parse("aether:double_drops").equals(id)
                && net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(tool.getItem()).getNamespace().equals("minecraft");
    }

    private record Outcome(double chance, int minimum, double mean) {}

    private static boolean mentions(JsonArray entries, ResourceLocation wanted) {
        for (var raw : entries) if (raw instanceof JsonObject e && (wanted.equals(AcquisitionRecipes.location(e.get("name")))
                || INTERVAL_DROP.equals(AcquisitionRecipes.location(e.get("type"))) && e.get("results") instanceof JsonArray results
                && results.asList().stream().anyMatch(result -> result instanceof JsonObject choice
                        && wanted.equals(AcquisitionRecipes.location(choice.get("item"))))
                || e.get("children") instanceof JsonArray children && mentions(children, wanted))) return true;
        return false;
    }

    private static Outcome entry(JsonObject row, ResourceLocation wanted, net.minecraft.world.item.ItemStack tool,
                                 net.minecraft.core.HolderLookup.Provider registries, net.minecraft.world.level.block.state.BlockState state,
                                 JsonElement poolFunctions, boolean playerDefeat) {
        double accepted = conditions(row, tool, registries,state,playerDefeat);
        if (!Double.isFinite(accepted)) return null;
        if (accepted == 0) return new Outcome(0, 0, 0);
        var type = AcquisitionRecipes.location(row.get("type"));
        if (type == null) return null;
        if (type.equals(ResourceLocation.withDefaultNamespace("alternatives")) && row.get("children") instanceof JsonArray children) {
            if (row.has("functions")) return null;
            double remaining = 1, yield = 0;
            int minimum = Integer.MAX_VALUE;
            for (var raw : children) {
                if (!(raw instanceof JsonObject child)) return null;
                var next = entry(child, wanted, tool, registries,state,poolFunctions,playerDefeat);
                if (next == null) return null;
                yield += remaining * next.mean;
                if (next.chance > 0) minimum = Math.min(minimum, next.minimum);
                remaining *= 1 - next.chance;
                if (remaining == 0) break;
            }
            return new Outcome(accepted * (1 - remaining), minimum == Integer.MAX_VALUE ? 0 : minimum, accepted * yield);
        }
        double fraction;
        if (INTERVAL_DROP.equals(type)) {
            fraction = intervalFraction(row, wanted);
            if (!Double.isFinite(fraction)) return null;
        } else {
            if (!type.equals(ResourceLocation.withDefaultNamespace("item")) && !type.equals(ResourceLocation.withDefaultNamespace("empty"))) return null;
            fraction = wanted.equals(AcquisitionRecipes.location(row.get("name"))) ? 1 : 0;
        }
        if (fraction == 0) return new Outcome(accepted, 0, 0);
        var count = applyHarvestFunctions(row.get("functions"), new Distribution(1, 1, 1), playerDefeat);
        count = count == null ? null : applyHarvestFunctions(poolFunctions, count, playerDefeat);
        return count == null ? null : new Outcome(accepted, fraction == 1 ? (int) count.min : 0, accepted * fraction * count.mean);
    }

    private static double intervalFraction(JsonObject entry, ResourceLocation wanted) {
        int limit = integer(entry.get("max_weight"), 100);
        if (limit <= 0 || !(entry.get("results") instanceof JsonArray results)) return Double.NaN;
        var claimed = new java.util.TreeMap<Integer,Integer>();
        int selected = 0;
        for (var result : results) {
            if (!(result instanceof JsonObject row)) return Double.NaN;
            var item = AcquisitionRecipes.location(row.get("item"));
            int lower = integer(row.get("low_weight"), Integer.MIN_VALUE);
            int upper = integer(row.get("high_weight"), Integer.MIN_VALUE);
            if (item == null || lower == Integer.MIN_VALUE || upper == Integer.MIN_VALUE) return Double.NaN;
            int start = Math.clamp(lower, 0, limit), end = Math.clamp(upper, 0, limit);
            if (start >= end) continue;
            // The installed loot entry emits only the first interval that contains the roll.
            int uncovered = coverInterval(claimed, start, end);
            if (item.equals(wanted)) selected += uncovered;
        }
        return (double) selected / limit;
    }

    private static int coverInterval(java.util.NavigableMap<Integer,Integer> claimed, int start, int end) {
        var next = claimed.floorEntry(start);
        if (next == null || next.getValue() < start) next = claimed.ceilingEntry(start);
        int lower = start, upper = end, uncovered = end - start;
        while (next != null && next.getKey() <= upper) {
            uncovered -= Math.max(0, Math.min(end, next.getValue()) - Math.max(start, next.getKey()));
            lower = Math.min(lower, next.getKey());
            upper = Math.max(upper, next.getValue());
            int key = next.getKey();
            claimed.remove(key);
            next = claimed.higherEntry(key);
        }
        claimed.put(lower, upper);
        return uncovered;
    }

    private static int integer(JsonElement value, int fallback) {
        if (!(value instanceof JsonPrimitive number) || !number.isNumber()) return fallback;
        try { return number.getAsBigDecimal().intValueExact(); }
        catch (ArithmeticException | NumberFormatException invalid) { return fallback; }
    }

    private static Distribution applyHarvestFunctions(JsonElement definitions, Distribution count, boolean playerDefeat) {
        if (definitions == null) return count;
        if (!(definitions instanceof JsonArray functions)) return null;
        for (var raw : functions) {
            if (!(raw instanceof JsonObject f)) return null;
            String function = String.valueOf(AcquisitionRecipes.location(f.get("function")));
            if (function.equals("minecraft:set_instrument")
                    || playerDefeat && function.equals("minecraft:furnace_smelt") && HOT_KILL.equals(f.get("conditions"))) continue;
            if (f.has("conditions")) return null;
            if (function.equals("minecraft:explosion_decay")) continue;
            if (function.equals("astralsorcery:linear_luck")) continue;
            if (playerDefeat && function.equals("minecraft:enchanted_count_increase")
                    && ResourceLocation.withDefaultNamespace("looting").equals(AcquisitionRecipes.location(f.get("enchantment")))) continue;
            if (function.equals("minecraft:apply_bonus")
                    && ResourceLocation.withDefaultNamespace("fortune").equals(AcquisitionRecipes.location(f.get("enchantment")))
                    && ("minecraft:uniform_bonus_count".equals(String.valueOf(AcquisitionRecipes.location(f.get("formula"))))
                    || "minecraft:ore_drops".equals(String.valueOf(AcquisitionRecipes.location(f.get("formula")))))) continue;
            if (function.equals("minecraft:limit_count")) {
                count = limitHarvest(count, f.get("limit"));
            } else if (function.equals("minecraft:set_count")) {
                boolean add = f.has("add") && f.get("add").getAsBoolean();
                var amount = distribution(f.get("count"), true);
                if (amount == null && !add) amount = clippedUniformStackCount(f.get("count"));
                if (amount == null) return null;
                count = add
                        ? new Distribution(count.min + amount.min, count.max + amount.max, count.mean + amount.mean) : amount;
            } else return null;
            if (count == null) return null;
        }
        return count;
    }

    private static Distribution clippedUniformStackCount(JsonElement value) {
        if (!(value instanceof JsonObject uniform)
                || !ResourceLocation.withDefaultNamespace("uniform").equals(AcquisitionRecipes.location(uniform.get("type")))) return null;
        int lower = integer(uniform.get("min"), Integer.MIN_VALUE);
        int upper = integer(uniform.get("max"), Integer.MIN_VALUE);
        if (lower == Integer.MIN_VALUE || upper < lower || lower >= 0) return null;
        long positive = Math.max(0L, upper);
        double expected = positive * (positive + 1d) / 2 / ((long) upper - lower + 1);
        return new Distribution(0, positive, expected);
    }

    private static Distribution limitHarvest(Distribution count, JsonElement definition) {
        if (!(definition instanceof JsonObject range)) return null;
        var min = range.has("min") ? distribution(range.get("min"), true) : new Distribution(0, 0, 0);
        var max = range.has("max") ? distribution(range.get("max"), true)
                : new Distribution(Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE);
        if (min == null || max == null || !min.fixed() || !max.fixed() || min.min() > max.max()) return null;
        if (count.max() <= min.min()) return min;
        if (count.min() >= max.max()) return max;
        // A partially clipped random distribution needs its original probabilities.
        return count.min() >= min.min() && count.max() <= max.max() ? count : null;
    }

    private static double conditions(JsonObject row, net.minecraft.world.item.ItemStack tool, net.minecraft.core.HolderLookup.Provider registries,
                                      net.minecraft.world.level.block.state.BlockState state, boolean playerDefeat) {
        if (!row.has("conditions")) return 1;
        if (!(row.get("conditions") instanceof JsonArray list)) return Double.NaN;
        double chance = 1;
        for (var term : list) chance *= condition(term, tool, registries,state,playerDefeat);
        return chance;
    }

    private static double condition(JsonElement raw, net.minecraft.world.item.ItemStack tool, net.minecraft.core.HolderLookup.Provider registries,
                                     net.minecraft.world.level.block.state.BlockState state, boolean playerDefeat) {
        if (!(raw instanceof JsonObject term)) return Double.NaN;
        return switch (String.valueOf(AcquisitionRecipes.location(term.get("condition")))) {
            case "minecraft:survives_explosion" -> 1;
            case "minecraft:killed_by_player" -> playerDefeat ? 1 : Double.NaN;
            case "minecraft:random_chance_with_enchanted_bonus" -> playerDefeat
                    && ResourceLocation.withDefaultNamespace("looting").equals(AcquisitionRecipes.location(term.get("enchantment")))
                    && term.get("unenchanted_chance") instanceof JsonPrimitive chance && chance.isNumber() ? chance.getAsDouble() : Double.NaN;
            case "neoforge:can_item_perform_ability" -> term.get("ability") instanceof JsonPrimitive ability && ability.isString()
                    ? (tool.canPerformAction(net.neoforged.neoforge.common.ItemAbility.get(ability.getAsString())) ? 1 : 0) : Double.NaN;
            case "minecraft:match_tool" -> net.minecraft.advancements.critereon.ItemPredicate.CODEC
                    .parse(registries.createSerializationContext(com.mojang.serialization.JsonOps.INSTANCE), term.get("predicate")).result()
                    .map(p -> p.test(tool) ? 1.0 : 0.0).orElse(Double.NaN);
            case "minecraft:table_bonus" -> term.get("chances") instanceof JsonArray chances && !chances.isEmpty()
                    ? chances.get(0).getAsDouble() : Double.NaN;
            case "minecraft:random_chance" -> term.get("chance").isJsonPrimitive() ? term.get("chance").getAsDouble() : Double.NaN;
            case "minecraft:block_state_property" -> blockState(term,state);
            case "minecraft:inverted" -> 1 - condition(term.get("term"), tool, registries,state,playerDefeat);
            case "minecraft:any_of", "minecraft:all_of" -> {
                boolean any = term.get("condition").getAsString().equals("minecraft:any_of");
                double product = 1;
                for (var child : term.getAsJsonArray("terms")) {
                    double chance = condition(child, tool, registries,state,playerDefeat);
                    product *= any ? 1 - chance : chance;
                    if (product == 0) break;
                }
                yield any ? 1 - product : product;
            }
            default -> Double.NaN;
        };
    }

    private static double blockState(JsonObject term, net.minecraft.world.level.block.state.BlockState state) {
        if (state==null || !(term.get("properties") instanceof JsonObject keys)) return Double.NaN;
        if (!net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(state.getBlock()).equals(AcquisitionRecipes.location(term.get("block")))) return 0;
        for (var key : keys.entrySet()) {
            var property = state.getBlock().getStateDefinition().getProperty(key.getKey());
            if (property==null || !(key.getValue() instanceof JsonPrimitive value) || !value.isString()) return Double.NaN;
            if (!value.getAsString().equals(propertyName(state,property))) return 0;
        }
        return 1;
    }

    private static <T extends Comparable<T>> String propertyName(net.minecraft.world.level.block.state.BlockState state,
            net.minecraft.world.level.block.state.properties.Property<T> property) {
        return property.getName(state.getValue(property));
    }

    private record Distribution(double min, double max, double mean) {
        boolean fixed() { return min == max; }
    }

    private static Distribution distribution(JsonElement value, boolean integer) {
        if (value instanceof JsonPrimitive number && number.isNumber()) {
            float amount = number.getAsFloat();
            if (!Float.isFinite(amount) || amount < 0) return null;
            double counted = integer ? Math.floor(amount) : amount;
            return new Distribution(counted, counted, counted);
        }
        if (!(value instanceof JsonObject provider) || !(provider.get("type") instanceof JsonPrimitive type) || !type.isString()) return null;
        var id = ResourceLocation.tryParse(type.getAsString());
        if (id == null) return null;
        return switch (id.toString()) {
            case "minecraft:constant" -> distribution(provider.get("value"), integer);
            case "thaumcraft:enchantment_level" -> ResourceLocation.withDefaultNamespace("fortune")
                    .equals(AcquisitionRecipes.location(provider.get("enchantment"))) && !provider.has("source")
                    ? distribution(provider.get("offset"), integer) : null;
            case "minecraft:uniform" -> uniform(distribution(provider.get("min"), integer), distribution(provider.get("max"), integer));
            case "minecraft:binomial" -> binomial(distribution(provider.get("n"), true), distribution(provider.get("p"), false));
            case "exdeorum:summation" -> summation(provider.get("values"), integer);
            default -> null;
        };
    }

    private static Distribution uniform(Distribution low, Distribution high) {
        if (low == null || high == null || low.max() > high.min()) return null;
        return new Distribution(low.min(), high.max(), (low.mean() + high.mean()) / 2);
    }

    private static Distribution binomial(Distribution trials, Distribution chance) {
        if (trials == null || chance == null || chance.max() > 1) return null;
        return new Distribution(chance.min() == 1 ? trials.min() : 0, chance.max() == 0 ? 0 : trials.max(), trials.mean() * chance.mean());
    }

    private static Distribution summation(JsonElement value, boolean integer) {
        if (!(value instanceof JsonArray terms)) return null;
        double low = 0;
        double high = 0;
        double mean = 0;
        float constant = 0;
        for (var term : terms) {
            var contribution = distribution(term, false);
            if (contribution == null) return null;
            if (contribution.fixed()) {
                constant += (float) contribution.mean();
                continue;
            }
            // Summation uses getFloat and floors once. Random integral terms can be added exactly.
            if (integer && (!(term instanceof JsonObject provider) || !(provider.get("type") instanceof JsonPrimitive type)
                    || !ResourceLocation.withDefaultNamespace("binomial").equals(ResourceLocation.tryParse(type.getAsString())))) return null;
            low += contribution.min();
            high += contribution.max();
            mean += contribution.mean();
        }
        double offset = integer ? Math.floor(constant) : constant;
        return new Distribution(low + offset, high + offset, mean + offset);
    }
}
