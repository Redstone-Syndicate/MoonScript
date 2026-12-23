package com.moonscript.api;

import com.moonscript.lifecycle.ReloadTracker;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.common.registry.ForgeRegistries;
import party.iroiro.luajava.JFunction;
import party.iroiro.luajava.Lua;

import java.util.ArrayList;
import java.util.List;

public final class ItemsModule {
    private ItemsModule() {}

    public static void install(Lua L, ReloadTracker tracker) {
        L.createTable(0, 5);

        L.push((JFunction) ItemsModule::handleExists);
        L.setField(-2, "exists");

        L.push((JFunction) ItemsModule::handleGetName);
        L.setField(-2, "getName");

        L.push((JFunction) ItemsModule::handleGetMaxStackSize);
        L.setField(-2, "getMaxStackSize");

        L.push((JFunction) state -> handleSetMaxStackSize(state, tracker));
        L.setField(-2, "setMaxStackSize");

        L.push((JFunction) ItemsModule::handleGetAll);
        L.setField(-2, "getAll");

        L.setGlobal("items");
    }

    private static int handleExists(Lua state) {
        String spec = state.toString(1);
        if (spec == null || spec.trim().isEmpty()) {
            state.push(false);
            return 1;
        }
        try {
            ItemParser.parseItemStack(spec, true);
            state.push(true);
        } catch (IllegalArgumentException e) {
            state.push(false);
        }
        return 1;
    }

    private static int handleGetName(Lua state) {
        String spec = state.toString(1);
        if (spec == null) {
            state.error("Usage: items.getName(itemSpec)");
            return 0;
        }
        try {
            ItemStack stack = ItemParser.parseItemStack(spec, false);
            state.push(stack.getDisplayName());
            return 1;
        } catch (IllegalArgumentException e) {
            state.error("items.getName: " + e.getMessage());
            return 0;
        }
    }

    private static int handleGetMaxStackSize(Lua state) {
        String spec = state.toString(1);
        if (spec == null) {
            state.error("Usage: items.getMaxStackSize(itemSpec)");
            return 0;
        }
        try {
            ItemStack stack = ItemParser.parseItemStack(spec, false);
            state.push(stack.getMaxStackSize());
            return 1;
        } catch (IllegalArgumentException e) {
            state.error("items.getMaxStackSize: " + e.getMessage());
            return 0;
        }
    }

    private static int handleSetMaxStackSize(Lua state, ReloadTracker tracker) {
        String spec = state.toString(1);
        int newSize = (int) state.toInteger(2);
        if (spec == null || newSize < 1 || newSize > 64) {
            state.error("Usage: items.setMaxStackSize(itemSpec, 1..64)");
            return 0;
        }

        final Item item;
        try {
            item = ItemParser.parseItemStack(spec, false).getItem();
        } catch (IllegalArgumentException e) {
            state.error("items.setMaxStackSize: " + e.getMessage());
            return 0;
        }

        final int previousSize = item.getItemStackLimit(new ItemStack(item));
        tracker.record(new ReloadTracker.RevertableAction() {
            @Override
            public String description() {
                return "items.setMaxStackSize(" + spec + ", " + newSize + ")";
            }

            @Override
            public void apply() {
                item.setMaxStackSize(newSize);
            }

            @Override
            public void revert() {
                item.setMaxStackSize(previousSize);
            }
        });
        return 0;
    }

    private static int handleGetAll(Lua state) {
        String modFilter = state.getTop() >= 1 ? state.toString(1) : null;
        List<String> ids = new ArrayList<>();

        for (ResourceLocation key : ForgeRegistries.ITEMS.getKeys()) {
            if (modFilter == null || modFilter.isEmpty() || key.getNamespace().equals(modFilter)) {
                ids.add(key.toString());
            }
        }

        state.createTable(ids.size(), 0);
        for (int i = 0; i < ids.size(); i++) {
            state.push(i + 1);
            state.push(ids.get(i));
            state.rawSet(-3);
        }
        return 1;
    }
}
