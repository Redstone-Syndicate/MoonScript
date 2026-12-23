package com.moonscript.api;

import com.moonscript.compat.JeiCompat;
import com.moonscript.lifecycle.ReloadTracker;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.FurnaceRecipes;
import party.iroiro.luajava.JFunction;
import party.iroiro.luajava.Lua;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class FurnaceModule {
    private static final class SmeltingEntry {
        final ItemStack input;
        final ItemStack output;
        final float xp;

        SmeltingEntry(ItemStack input, ItemStack output, float xp) {
            this.input = input.copy();
            this.output = output.copy();
            this.xp = xp;
        }
    }

    private FurnaceModule() {}

    public static void install(Lua L, ReloadTracker tracker) {
        L.createTable(0, 4);

        L.push((JFunction) state -> handleAdd(state, tracker));
        L.setField(-2, "add");

        L.push((JFunction) state -> handleRemoveByInput(state, tracker));
        L.setField(-2, "removeByInput");

        L.push((JFunction) state -> handleRemoveByOutput(state, tracker));
        L.setField(-2, "removeByOutput");

        L.push((JFunction) state -> handleRemoveAll(state, tracker));
        L.setField(-2, "removeAll");

        L.setGlobal("furnace");
    }

    private static int handleAdd(Lua state, ReloadTracker tracker) {
        String inputSpec = state.toString(1);
        String outputSpec = state.toString(2);
        float xp = state.getTop() >= 3 ? (float) state.toNumber(3) : 0.0f;

        if (inputSpec == null || outputSpec == null) {
            state.error("Usage: furnace.add(input, output, [xp])");
            return 0;
        }

        final ItemStack input;
        final ItemStack output;
        try {
            input = ItemParser.parseItemStack(inputSpec, true);
            output = ItemParser.parseItemStack(outputSpec, false);
        } catch (IllegalArgumentException e) {
            state.error("furnace.add: " + e.getMessage());
            return 0;
        }

        tracker.record(new ReloadTracker.RevertableAction() {
            @Override
            public String description() {
                return "furnace.add(" + inputSpec + " -> " + outputSpec + ")";
            }

            @Override
            public void apply() {
                FurnaceRecipes.instance().addSmeltingRecipe(input.copy(), output.copy(), xp);
                JeiCompat.addSmeltingRecipe(input, output);
            }

            @Override
            public void revert() {
                FurnaceRecipes.instance().getSmeltingList().entrySet().removeIf(entry ->
                    entry.getKey().getItem() == input.getItem()
                        && entry.getKey().getMetadata() == input.getMetadata()
                        && ItemStack.areItemStacksEqual(entry.getValue(), output)
                );
                JeiCompat.hideSmeltingRecipe(input, output);
            }
        });
        return 0;
    }

    private static int handleRemoveByInput(Lua state, ReloadTracker tracker) {
        String inputSpec = state.toString(1);
        if (inputSpec == null) {
            state.error("Usage: furnace.removeByInput(input)");
            return 0;
        }

        final ItemStack target;
        try {
            target = ItemParser.parseItemStack(inputSpec, true);
        } catch (IllegalArgumentException e) {
            state.error("furnace.removeByInput: " + e.getMessage());
            return 0;
        }

        final List<SmeltingEntry> removed = new ArrayList<>();
        tracker.record(new ReloadTracker.RevertableAction() {
            @Override
            public String description() {
                return "furnace.removeByInput(" + inputSpec + ")";
            }

            @Override
            public void apply() {
                removed.clear();
                FurnaceRecipes furnace = FurnaceRecipes.instance();
                furnace.getSmeltingList().entrySet().removeIf(entry -> {
                    if (matchesStack(target, entry.getKey())) {
                        float xp = furnace.getSmeltingExperience(entry.getValue());
                        SmeltingEntry se = new SmeltingEntry(entry.getKey(), entry.getValue(), xp);
                        removed.add(se);
                        JeiCompat.hideSmeltingRecipe(se.input, se.output);
                        return true;
                    }
                    return false;
                });
            }

            @Override
            public void revert() {
                FurnaceRecipes furnace = FurnaceRecipes.instance();
                for (SmeltingEntry e : removed) {
                    furnace.addSmeltingRecipe(e.input.copy(), e.output.copy(), e.xp);
                    JeiCompat.unhideSmeltingRecipe(e.input, e.output);
                }
                removed.clear();
            }
        });
        return 0;
    }

    private static int handleRemoveByOutput(Lua state, ReloadTracker tracker) {
        String outputSpec = state.toString(1);
        if (outputSpec == null) {
            state.error("Usage: furnace.removeByOutput(output)");
            return 0;
        }

        final ItemStack target;
        try {
            target = ItemParser.parseItemStack(outputSpec, true);
        } catch (IllegalArgumentException e) {
            state.error("furnace.removeByOutput: " + e.getMessage());
            return 0;
        }

        final List<SmeltingEntry> removed = new ArrayList<>();
        tracker.record(new ReloadTracker.RevertableAction() {
            @Override
            public String description() {
                return "furnace.removeByOutput(" + outputSpec + ")";
            }

            @Override
            public void apply() {
                removed.clear();
                FurnaceRecipes furnace = FurnaceRecipes.instance();
                furnace.getSmeltingList().entrySet().removeIf(entry -> {
                    if (matchesStack(target, entry.getValue())) {
                        float xp = furnace.getSmeltingExperience(entry.getValue());
                        SmeltingEntry se = new SmeltingEntry(entry.getKey(), entry.getValue(), xp);
                        removed.add(se);
                        JeiCompat.hideSmeltingRecipe(se.input, se.output);
                        return true;
                    }
                    return false;
                });
            }

            @Override
            public void revert() {
                FurnaceRecipes furnace = FurnaceRecipes.instance();
                for (SmeltingEntry e : removed) {
                    furnace.addSmeltingRecipe(e.input.copy(), e.output.copy(), e.xp);
                    JeiCompat.unhideSmeltingRecipe(e.input, e.output);
                }
                removed.clear();
            }
        });
        return 0;
    }

    private static int handleRemoveAll(Lua state, ReloadTracker tracker) {
        final List<SmeltingEntry> snapshot = new ArrayList<>();
        tracker.record(new ReloadTracker.RevertableAction() {
            @Override
            public String description() {
                return "furnace.removeAll()";
            }

            @Override
            public void apply() {
                snapshot.clear();
                FurnaceRecipes furnace = FurnaceRecipes.instance();
                Map<ItemStack, ItemStack> list = furnace.getSmeltingList();
                for (Map.Entry<ItemStack, ItemStack> entry : list.entrySet()) {
                    float xp = furnace.getSmeltingExperience(entry.getValue());
                    SmeltingEntry se = new SmeltingEntry(entry.getKey(), entry.getValue(), xp);
                    snapshot.add(se);
                    JeiCompat.hideSmeltingRecipe(se.input, se.output);
                }
                list.clear();
            }

            @Override
            public void revert() {
                FurnaceRecipes furnace = FurnaceRecipes.instance();
                for (SmeltingEntry e : snapshot) {
                    furnace.addSmeltingRecipe(e.input.copy(), e.output.copy(), e.xp);
                    JeiCompat.unhideSmeltingRecipe(e.input, e.output);
                }
                snapshot.clear();
            }
        });
        return 0;
    }

    private static boolean matchesStack(ItemStack filter, ItemStack candidate) {
        if (filter.getItem() != candidate.getItem()) {
            return false;
        }
        return filter.getMetadata() == 32767 || filter.getMetadata() == candidate.getMetadata();
    }
}
