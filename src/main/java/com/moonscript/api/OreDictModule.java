package com.moonscript.api;

import com.moonscript.lifecycle.ReloadTracker;
import net.minecraft.item.ItemStack;
import net.minecraft.util.NonNullList;
import net.minecraftforge.oredict.OreDictionary;
import party.iroiro.luajava.JFunction;
import party.iroiro.luajava.Lua;

import java.util.ArrayList;
import java.util.List;

public final class OreDictModule {
    private OreDictModule() {}

    public static void install(Lua L, ReloadTracker tracker) {
        L.createTable(0, 6);

        L.push((JFunction) state -> handleAdd(state, tracker));
        L.setField(-2, "add");

        L.push((JFunction) state -> handleRemove(state, tracker));
        L.setField(-2, "remove");

        L.push((JFunction) state -> handleClear(state, tracker));
        L.setField(-2, "clear");

        L.push((JFunction) OreDictModule::handleGetItems);
        L.setField(-2, "getItems");

        L.push((JFunction) OreDictModule::handleGetNames);
        L.setField(-2, "getNames");

        L.push((JFunction) OreDictModule::handleExists);
        L.setField(-2, "exists");

        L.setGlobal("oredict");
    }

    private static int handleAdd(Lua state, ReloadTracker tracker) {
        String oreName = state.toString(1);
        String itemSpec = state.toString(2);
        if (oreName == null || oreName.trim().isEmpty() || itemSpec == null) {
            state.error("Usage: oredict.add(oreName, itemSpec)");
            return 0;
        }

        final ItemStack stack;
        try {
            stack = ItemParser.parseItemStack(itemSpec, true);
        } catch (IllegalArgumentException e) {
            state.error("oredict.add: " + e.getMessage());
            return 0;
        }

        final String key = oreName.trim();
        tracker.record(new ReloadTracker.RevertableAction() {
            @Override
            public String description() {
                return "oredict.add(" + key + ", " + itemSpec + ")";
            }

            @Override
            public void apply() {
                OreDictionary.registerOre(key, stack.copy());
            }

            @Override
            public void revert() {
                NonNullList<ItemStack> ores = OreDictionary.getOres(key, false);
                ores.removeIf(existing -> OreDictionary.itemMatches(stack, existing, false));
            }
        });
        return 0;
    }

    private static int handleRemove(Lua state, ReloadTracker tracker) {
        String oreName = state.toString(1);
        String itemSpec = state.toString(2);
        if (oreName == null || oreName.trim().isEmpty() || itemSpec == null) {
            state.error("Usage: oredict.remove(oreName, itemSpec)");
            return 0;
        }

        final ItemStack target;
        try {
            target = ItemParser.parseItemStack(itemSpec, true);
        } catch (IllegalArgumentException e) {
            state.error("oredict.remove: " + e.getMessage());
            return 0;
        }

        final String key = oreName.trim();
        final List<ItemStack> removed = new ArrayList<>();

        tracker.record(new ReloadTracker.RevertableAction() {
            @Override
            public String description() {
                return "oredict.remove(" + key + ", " + itemSpec + ")";
            }

            @Override
            public void apply() {
                removed.clear();
                NonNullList<ItemStack> ores = OreDictionary.getOres(key, false);
                ores.removeIf(existing -> {
                    if (OreDictionary.itemMatches(target, existing, false)) {
                        removed.add(existing.copy());
                        return true;
                    }
                    return false;
                });
            }

            @Override
            public void revert() {
                for (ItemStack s : removed) {
                    OreDictionary.registerOre(key, s.copy());
                }
                removed.clear();
            }
        });
        return 0;
    }

    private static int handleClear(Lua state, ReloadTracker tracker) {
        String oreName = state.toString(1);
        if (oreName == null || oreName.trim().isEmpty()) {
            state.error("Usage: oredict.clear(oreName)");
            return 0;
        }

        final String key = oreName.trim();
        final List<ItemStack> snapshot = new ArrayList<>();

        tracker.record(new ReloadTracker.RevertableAction() {
            @Override
            public String description() {
                return "oredict.clear(" + key + ")";
            }

            @Override
            public void apply() {
                snapshot.clear();
                NonNullList<ItemStack> ores = OreDictionary.getOres(key, false);
                for (ItemStack s : ores) {
                    snapshot.add(s.copy());
                }
                ores.clear();
            }

            @Override
            public void revert() {
                for (ItemStack s : snapshot) {
                    OreDictionary.registerOre(key, s.copy());
                }
                snapshot.clear();
            }
        });
        return 0;
    }

    private static int handleGetItems(Lua state) {
        String oreName = state.toString(1);
        if (oreName == null || oreName.trim().isEmpty()) {
            state.error("Usage: oredict.getItems(oreName)");
            return 0;
        }

        NonNullList<ItemStack> items = OreDictionary.getOres(oreName.trim(), false);
        state.createTable(items.size(), 0);
        for (int i = 0; i < items.size(); i++) {
            state.push(i + 1);
            state.push(ItemParser.formatStack(items.get(i)));
            state.rawSet(-3);
        }
        return 1;
    }

    private static int handleGetNames(Lua state) {
        String itemSpec = state.toString(1);
        if (itemSpec == null) {
            state.error("Usage: oredict.getNames(itemSpec)");
            return 0;
        }

        ItemStack stack;
        try {
            stack = ItemParser.parseItemStack(itemSpec, false);
        } catch (IllegalArgumentException e) {
            state.error("oredict.getNames: " + e.getMessage());
            return 0;
        }

        int[] ids = OreDictionary.getOreIDs(stack);
        state.createTable(ids.length, 0);
        for (int i = 0; i < ids.length; i++) {
            state.push(i + 1);
            state.push(OreDictionary.getOreName(ids[i]));
            state.rawSet(-3);
        }
        return 1;
    }

    private static int handleExists(Lua state) {
        String oreName = state.toString(1);
        if (oreName == null || oreName.trim().isEmpty()) {
            state.push(false);
            return 1;
        }
        state.push(OreDictionary.doesOreNameExist(oreName.trim()));
        return 1;
    }
}
