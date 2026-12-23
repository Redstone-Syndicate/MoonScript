package com.moonscript.api;

import com.moonscript.compat.JeiCompat;
import com.moonscript.core.MoonScriptMod;
import com.moonscript.lifecycle.ReloadTracker;
import net.minecraft.inventory.InventoryCrafting;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.FurnaceRecipes;
import net.minecraft.item.crafting.IRecipe;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.registry.ForgeRegistries;
import net.minecraftforge.oredict.OreDictionary;
import net.minecraftforge.oredict.ShapedOreRecipe;
import net.minecraftforge.oredict.ShapelessOreRecipe;
import net.minecraftforge.registries.ForgeRegistry;
import net.minecraftforge.registries.IForgeRegistryEntry;
import net.minecraftforge.registries.IForgeRegistryModifiable;
import party.iroiro.luajava.JFunction;
import party.iroiro.luajava.Lua;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class RecipesModule {
    private static final Map<ResourceLocation, IRecipe> ORIGINAL_RECIPES = new HashMap<>();

    private RecipesModule() {}

    public static void install(Lua L, ReloadTracker tracker) {
        L.createTable(0, 4);

        L.push((JFunction) state -> handleRemove(state, tracker));
        L.setField(-2, "remove");

        L.push((JFunction) state -> handleAddShaped(state, tracker));
        L.setField(-2, "addShaped");

        L.push((JFunction) state -> handleAddShapeless(state, tracker));
        L.setField(-2, "addShapeless");

        L.push((JFunction) state -> handleAddSmelting(state, tracker));
        L.setField(-2, "addSmelting");

        L.setGlobal("recipes");
    }

    /**
     * recipes.remove("minecraft:iron_pickaxe")
     */
    private static int handleRemove(Lua state, ReloadTracker tracker) {
        String id = state.toString(1);
        if (id == null || id.trim().isEmpty()) {
            state.error("recipes.remove(id) expects a recipe registry name string");
            return 0;
        }

        final ResourceLocation key = new ResourceLocation(id.trim());
        final IForgeRegistryModifiable<IRecipe> registry = getModifiableRecipes();

        // Jangan simpan DummyRecipe sebagai resep asli
        IRecipe found = registry.getValue(key);
        if (found != null && !(found instanceof DummyRecipe)) {
            ORIGINAL_RECIPES.putIfAbsent(key, found);
        } else {
            found = ORIGINAL_RECIPES.get(key);
        }

        if (found == null) {
            state.error("recipes.remove: recipe not found -> " + key);
            return 0;
        }

        final IRecipe existing = found;
        final IRecipe dummy = new DummyRecipe(key);

        tracker.record(new ReloadTracker.RevertableAction() {
            @Override
            public String description() {
                return "recipes.remove(" + key + ")";
            }

            @Override
            public void apply() {
                withUnlockedRegistry(() -> {
                    registry.remove(key);
                    registry.register(dummy);
                });
                JeiCompat.hideCraftingRecipe(existing);
            }

            @Override
            public void revert() {
                withUnlockedRegistry(() -> {
                    if (registry.getValue(key) != null) {
                        registry.remove(key);
                    }
                    registry.register(existing);
                });
                JeiCompat.unhideCraftingRecipe(existing);
            }
        });
        return 0;
    }

    /**
     * recipes.addShaped("mod:id", "minecraft:diamond*1", { "CC", "CC" }, { C = "minecraft:coal" })
     */
    private static int handleAddShaped(Lua state, ReloadTracker tracker) {
        String recipeId = state.toString(1);
        String outputSpec = state.toString(2);
        if (recipeId == null || outputSpec == null || !state.isTable(3) || !state.isTable(4)) {
            state.error("Usage: recipes.addShaped(id, output, patternTable, keyTable)");
            return 0;
        }

        ItemStack output;
        try {
            output = parseItemStack(outputSpec, false);
        } catch (IllegalArgumentException e) {
            state.error("recipes.addShaped: " + e.getMessage());
            return 0;
        }

        List<Object> params = new ArrayList<>();
        for (int i = 1; ; i++) {
            state.rawGetI(3, i);
            if (state.isNil(-1)) {
                state.pop(1);
                break;
            }
            String row = state.toString(-1);
            state.pop(1);
            if (row == null) {
                state.error("recipes.addShaped: pattern row " + i + " must be a string");
                return 0;
            }
            params.add(row);
        }

        state.pushNil();
        while (state.next(4) != 0) {
            String keyStr = state.toString(-2);
            String valStr = state.toString(-1);
            state.pop(1);

            if (keyStr == null || keyStr.length() != 1 || valStr == null) {
                state.error("recipes.addShaped: key must be a 1-char string and value a string");
                return 0;
            }
            try {
                params.add(keyStr.charAt(0));
                params.add(parseIngredient(valStr));
            } catch (IllegalArgumentException e) {
                state.error("recipes.addShaped: " + e.getMessage());
                return 0;
            }
        }

        final ResourceLocation regName = toResourceLocation(recipeId);
        final ShapedOreRecipe recipe = new ShapedOreRecipe(
            new ResourceLocation(MoonScriptMod.MOD_ID),
            output,
            params.toArray()
        );
        recipe.setRegistryName(regName);

        registerRecipeAction(tracker, "recipes.addShaped(" + regName + ")", regName, recipe);
        return 0;
    }

    /**
     * recipes.addShapeless("mod:id", "minecraft:string*4", { "minecraft:wool:*" })
     */
    private static int handleAddShapeless(Lua state, ReloadTracker tracker) {
        String recipeId = state.toString(1);
        String outputSpec = state.toString(2);
        if (recipeId == null || outputSpec == null || !state.isTable(3)) {
            state.error("Usage: recipes.addShapeless(id, output, ingredientsTable)");
            return 0;
        }

        ItemStack output;
        try {
            output = parseItemStack(outputSpec, false);
        } catch (IllegalArgumentException e) {
            state.error("recipes.addShapeless: " + e.getMessage());
            return 0;
        }

        List<Object> ingredients = new ArrayList<>();
        for (int i = 1; ; i++) {
            state.rawGetI(3, i);
            if (state.isNil(-1)) {
                state.pop(1);
                break;
            }
            String spec = state.toString(-1);
            state.pop(1);
            if (spec == null) {
                state.error("recipes.addShapeless: ingredient " + i + " must be a string");
                return 0;
            }
            try {
                ingredients.add(parseIngredient(spec));
            } catch (IllegalArgumentException e) {
                state.error("recipes.addShapeless: " + e.getMessage());
                return 0;
            }
        }

        final ResourceLocation regName = toResourceLocation(recipeId);
        final ShapelessOreRecipe recipe = new ShapelessOreRecipe(
            new ResourceLocation(MoonScriptMod.MOD_ID),
            output,
            ingredients.toArray()
        );
        recipe.setRegistryName(regName);

        registerRecipeAction(tracker, "recipes.addShapeless(" + regName + ")", regName, recipe);
        return 0;
    }

    /**
     * recipes.addSmelting("minecraft:rotten_flesh", "minecraft:leather", 0.5)
     */
    private static int handleAddSmelting(Lua state, ReloadTracker tracker) {
        String inputSpec = state.toString(1);
        String outputSpec = state.toString(2);
        float xp = state.getTop() >= 3 ? (float) state.toNumber(3) : 0.0f;

        if (inputSpec == null || outputSpec == null) {
            state.error("Usage: recipes.addSmelting(input, output, [xp])");
            return 0;
        }

        final ItemStack input;
        final ItemStack output;
        try {
            input = parseItemStack(inputSpec, true);
            output = parseItemStack(outputSpec, false);
        } catch (IllegalArgumentException e) {
            state.error("recipes.addSmelting: " + e.getMessage());
            return 0;
        }

        tracker.record(new ReloadTracker.RevertableAction() {
            @Override
            public String description() {
                return "recipes.addSmelting(" + inputSpec + " -> " + outputSpec + ")";
            }

            @Override
            public void apply() {
                FurnaceRecipes.instance().addSmeltingRecipe(input.copy(), output.copy(), xp);
            }

            @Override
            public void revert() {
                Map<ItemStack, ItemStack> list = FurnaceRecipes.instance().getSmeltingList();
                list.entrySet().removeIf(entry ->
                    entry.getKey().getItem() == input.getItem()
                        && entry.getKey().getMetadata() == input.getMetadata()
                        && ItemStack.areItemStacksEqual(entry.getValue(), output)
                );
            }
        });
        return 0;
    }

    private static void registerRecipeAction(ReloadTracker tracker, String desc,
                                             ResourceLocation regName, IRecipe recipe) {
        final IForgeRegistryModifiable<IRecipe> registry = getModifiableRecipes();
        IRecipe current = registry.getValue(regName);
        if (current != null && !(current instanceof DummyRecipe)) {
            ORIGINAL_RECIPES.putIfAbsent(regName, current);
        }
        final IRecipe replaced = ORIGINAL_RECIPES.get(regName);

        tracker.record(new ReloadTracker.RevertableAction() {
            @Override
            public String description() {
                return desc;
            }

            @Override
            public void apply() {
                withUnlockedRegistry(() -> {
                    if (registry.getValue(regName) != null) {
                        registry.remove(regName);
                    }
                    registry.register(recipe);
                });
                if (replaced != null) {
                    JeiCompat.hideCraftingRecipe(replaced);
                }
                JeiCompat.addCraftingRecipe(recipe);
            }

            @Override
            public void revert() {
                withUnlockedRegistry(() -> {
                    if (registry.getValue(regName) != null) {
                        registry.remove(regName);
                    }
                    if (replaced != null) {
                        registry.register(replaced);
                    }
                });
                JeiCompat.removeCustomCraftingRecipe(recipe);
                if (replaced != null) {
                    JeiCompat.unhideCraftingRecipe(replaced);
                }
            }
        });
    }

    private static void withUnlockedRegistry(Runnable action) {
        IForgeRegistryModifiable<IRecipe> raw = getModifiableRecipes();
        if (raw instanceof ForgeRegistry) {
            ForgeRegistry<IRecipe> forgeReg = (ForgeRegistry<IRecipe>) raw;
            boolean wasLocked = forgeReg.isLocked();
            if (wasLocked) {
                forgeReg.unfreeze();
            }
            try {
                action.run();
            } finally {
                if (wasLocked) {
                    forgeReg.freeze();
                }
            }
        } else {
            action.run();
        }
    }

    private static IForgeRegistryModifiable<IRecipe> getModifiableRecipes() {
        return (IForgeRegistryModifiable<IRecipe>) ForgeRegistries.RECIPES;
    }

    private static ResourceLocation toResourceLocation(String raw) {
        String trimmed = raw.trim();
        return trimmed.contains(":")
            ? new ResourceLocation(trimmed)
            : new ResourceLocation(MoonScriptMod.MOD_ID, trimmed);
    }

    private static Object parseIngredient(String spec) {
        String s = spec.trim();
        if (s.startsWith("ore:")) {
            String oreName = s.substring(4).trim();
            if (oreName.isEmpty()) {
                throw new IllegalArgumentException("empty OreDictionary name in '" + spec + "'");
            }
            return oreName;
        }
        return parseItemStack(s, true);
    }

    private static ItemStack parseItemStack(String raw, boolean allowWildcard) {
        String s = raw.trim();
        int count = 1;

        int starIdx = s.lastIndexOf('*');
        if (starIdx > 0 && starIdx < s.length() - 1) {
            String maybeCount = s.substring(starIdx + 1).trim();
            if (maybeCount.matches("\\d+")) {
                count = Math.max(1, Integer.parseInt(maybeCount));
                s = s.substring(0, starIdx).trim();
            }
        }

        String[] parts = s.split(":");
        if (parts.length < 2 || parts.length > 3) {
            throw new IllegalArgumentException("invalid item format '" + raw + "'");
        }

        ResourceLocation itemId = new ResourceLocation(parts[0], parts[1]);
        Item item = ForgeRegistries.ITEMS.getValue(itemId);
        if (item == null) {
            throw new IllegalArgumentException("item not found '" + itemId + "'");
        }

        int meta = 0;
        if (parts.length == 3) {
            if ("*".equals(parts[2])) {
                if (!allowWildcard) {
                    throw new IllegalArgumentException("wildcard metadata not allowed for output '" + raw + "'");
                }
                meta = OreDictionary.WILDCARD_VALUE;
            } else {
                try {
                    meta = Integer.parseInt(parts[2]);
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("invalid metadata in '" + raw + "'");
                }
            }
        }

        return new ItemStack(item, count, meta);
    }

    private static final class DummyRecipe
            extends IForgeRegistryEntry.Impl<IRecipe>
            implements IRecipe {
        DummyRecipe(ResourceLocation name) {
            setRegistryName(name);
        }

        @Override
        public boolean matches(InventoryCrafting inv, World worldIn) {
            return false;
        }

        @Override
        public ItemStack getCraftingResult(InventoryCrafting inv) {
            return ItemStack.EMPTY;
        }

        @Override
        public boolean canFit(int width, int height) {
            return false;
        }

        @Override
        public ItemStack getRecipeOutput() {
            return ItemStack.EMPTY;
        }
    }
}
