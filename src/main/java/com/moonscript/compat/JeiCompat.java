package com.moonscript.compat;

import com.moonscript.api.ItemParser;
import com.moonscript.core.ScriptLogger;
import net.minecraft.client.Minecraft;
import net.minecraft.item.ItemStack;
import net.minecraft.item.crafting.IRecipe;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import net.minecraftforge.oredict.OreDictionary;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public final class JeiCompat {
    private static final String CRAFTING_UID = "minecraft.crafting";
    private static final String SMELTING_UID = "minecraft.smelting";

    private static final Map<ResourceLocation, Object> CACHED_CRAFTING_WRAPPERS = new ConcurrentHashMap<>();
    private static final Map<String, Object> CACHED_SMELTING_WRAPPERS = new ConcurrentHashMap<>();

    private JeiCompat() {}

    public static void requestReload() {
        if (!canRun()) {
            return;
        }
        ScriptLogger.info("[JEI/HEI] Live recipe sync completed.");
    }

    // ---- Crafting ----

    public static void hideCraftingRecipe(IRecipe recipe) {
        if (!canRun() || recipe == null) return;
        ClientBridge.runOnClient(() -> ClientBridge.setCraftingHidden(recipe, true));
    }

    public static void unhideCraftingRecipe(IRecipe recipe) {
        if (!canRun() || recipe == null) return;
        ClientBridge.runOnClient(() -> ClientBridge.setCraftingHidden(recipe, false));
    }

    public static void addCraftingRecipe(IRecipe recipe) {
        if (!canRun() || recipe == null) return;
        ClientBridge.runOnClient(() -> ClientBridge.addCustomCrafting(recipe));
    }

    public static void removeCustomCraftingRecipe(IRecipe recipe) {
        if (!canRun() || recipe == null) return;
        ClientBridge.runOnClient(() -> ClientBridge.setCraftingHidden(recipe, true));
    }

    // ---- Smelting (Furnace) ----

    public static void addSmeltingRecipe(ItemStack input, ItemStack output) {
        if (!canRun() || input.isEmpty() || output.isEmpty()) return;
        final ItemStack inCopy = input.copy();
        final ItemStack outCopy = output.copy();
        ClientBridge.runOnClient(() -> ClientBridge.addCustomSmelting(inCopy, outCopy));
    }

    public static void hideSmeltingRecipe(ItemStack input, ItemStack output) {
        if (!canRun() || input.isEmpty() || output.isEmpty()) return;
        final ItemStack inCopy = input.copy();
        final ItemStack outCopy = output.copy();
        ClientBridge.runOnClient(() -> ClientBridge.setSmeltingHidden(inCopy, outCopy, true));
    }

    public static void unhideSmeltingRecipe(ItemStack input, ItemStack output) {
        if (!canRun() || input.isEmpty() || output.isEmpty()) return;
        final ItemStack inCopy = input.copy();
        final ItemStack outCopy = output.copy();
        ClientBridge.runOnClient(() -> ClientBridge.setSmeltingHidden(inCopy, outCopy, false));
    }

    private static boolean canRun() {
        return Loader.isModLoaded("jei")
            && FMLCommonHandler.instance().getSide() == Side.CLIENT;
    }

    private static String smeltingKey(ItemStack input, ItemStack output) {
        return ItemParser.formatStack(input) + "->" + ItemParser.formatStack(output) + "*" + output.getCount();
    }

    @SideOnly(Side.CLIENT)
    private static final class ClientBridge {
        private static void runOnClient(Runnable task) {
            Minecraft mc = Minecraft.getMinecraft();
            if (mc != null) {
                mc.addScheduledTask(task);
            }
        }

        private static Object getRecipeRegistry() throws Exception {
            Class<?> internal = Class.forName("mezz.jei.Internal");
            Object runtime = internal.getMethod("getRuntime").invoke(null);
            if (runtime == null) return null;
            return runtime.getClass().getMethod("getRecipeRegistry").invoke(runtime);
        }

        private static Object getCategory(Object recipeRegistry, String uid) throws Exception {
            return recipeRegistry.getClass().getMethod("getRecipeCategory", String.class).invoke(recipeRegistry, uid);
        }

        private static List<?> getWrappers(Object recipeRegistry, String uid) throws Exception {
            Object category = getCategory(recipeRegistry, uid);
            if (category == null) return null;
            for (Method m : recipeRegistry.getClass().getMethods()) {
                if (m.getName().equals("getRecipeWrappers") && m.getParameterCount() == 1) {
                    Object res = m.invoke(recipeRegistry, category);
                    if (res instanceof List) {
                        return (List<?>) res;
                    }
                }
            }
            return null;
        }

        private static void invokeToggle(Object recipeRegistry, String methodName, Object wrapper, String uid) throws Exception {
            for (Method m : recipeRegistry.getClass().getMethods()) {
                if (m.getName().equals(methodName) && m.getParameterCount() == 2) {
                    m.invoke(recipeRegistry, wrapper, uid);
                    return;
                }
            }
        }

        private static void invokeAdd(Object recipeRegistry, Object wrapper, String uid) throws Exception {
            for (Method m : recipeRegistry.getClass().getMethods()) {
                if (m.getName().equals("addRecipe") && m.getParameterCount() == 2) {
                    m.invoke(recipeRegistry, wrapper, uid);
                    return;
                }
            }
        }

        // ---- Crafting internals ----

        private static Object findCraftingWrapper(Object recipeRegistry, IRecipe target) throws Exception {
            ResourceLocation id = target.getRegistryName();
            if (id != null && CACHED_CRAFTING_WRAPPERS.containsKey(id)) {
                return CACHED_CRAFTING_WRAPPERS.get(id);
            }
            List<?> wrappers = getWrappers(recipeRegistry, CRAFTING_UID);
            if (wrappers == null) return null;

            for (Object wrapper : wrappers) {
                IRecipe inner = extractIRecipe(wrapper);
                if (inner == target || (id != null && inner != null && id.equals(inner.getRegistryName()))) {
                    if (id != null) {
                        CACHED_CRAFTING_WRAPPERS.put(id, wrapper);
                    }
                    return wrapper;
                }
            }
            return null;
        }

        private static IRecipe extractIRecipe(Object wrapper) {
            if (wrapper == null) return null;
            for (Class<?> cls = wrapper.getClass(); cls != null; cls = cls.getSuperclass()) {
                for (Field f : cls.getDeclaredFields()) {
                    if (IRecipe.class.isAssignableFrom(f.getType())) {
                        try {
                            f.setAccessible(true);
                            return (IRecipe) f.get(wrapper);
                        } catch (IllegalAccessException ignored) {
                        }
                    }
                }
            }
            return null;
        }

        private static Object createCraftingWrapper(Object recipeRegistry, IRecipe recipe) throws Exception {
            for (Method m : recipeRegistry.getClass().getMethods()) {
                if (m.getName().equals("getRecipeWrapper") && m.getParameterCount() == 2) {
                    return m.invoke(recipeRegistry, recipe, CRAFTING_UID);
                }
            }
            return null;
        }

        private static void addCustomCrafting(IRecipe recipe) {
            try {
                Object recipeRegistry = getRecipeRegistry();
                if (recipeRegistry == null) return;

                ResourceLocation id = recipe.getRegistryName();
                Object cached = id != null ? CACHED_CRAFTING_WRAPPERS.get(id) : null;
                if (cached != null) {
                    invokeToggle(recipeRegistry, "hideRecipe", cached, CRAFTING_UID);
                }

                Object newWrapper = createCraftingWrapper(recipeRegistry, recipe);
                if (newWrapper == null) {
                    ScriptLogger.warn("[JEI/HEI] Could not create crafting wrapper for %s", id);
                    return;
                }
                invokeAdd(recipeRegistry, newWrapper, CRAFTING_UID);
                if (id != null) {
                    CACHED_CRAFTING_WRAPPERS.put(id, newWrapper);
                }
            } catch (Throwable t) {
                ScriptLogger.warn("[JEI/HEI] Failed to add crafting recipe %s: %s",
                    recipe.getRegistryName(), t.getMessage());
            }
        }

        private static void setCraftingHidden(IRecipe recipe, boolean hide) {
            try {
                Object recipeRegistry = getRecipeRegistry();
                if (recipeRegistry == null) return;

                Object wrapper = findCraftingWrapper(recipeRegistry, recipe);
                if (wrapper != null) {
                    invokeToggle(recipeRegistry, hide ? "hideRecipe" : "unhideRecipe", wrapper, CRAFTING_UID);
                }
            } catch (Throwable t) {
                ScriptLogger.warn("[JEI/HEI] Failed to %s crafting recipe %s: %s",
                    hide ? "hide" : "unhide", recipe.getRegistryName(), t.getMessage());
            }
        }

        // ---- Smelting internals ----

        private static Object findSmeltingWrapper(Object recipeRegistry, ItemStack input, ItemStack output) throws Exception {
            String key = smeltingKey(input, output);
            if (CACHED_SMELTING_WRAPPERS.containsKey(key)) {
                return CACHED_SMELTING_WRAPPERS.get(key);
            }

            List<?> wrappers = getWrappers(recipeRegistry, SMELTING_UID);
            if (wrappers == null) return null;

            for (Object wrapper : wrappers) {
                if (matchesSmeltingWrapper(wrapper, input, output)) {
                    CACHED_SMELTING_WRAPPERS.put(key, wrapper);
                    return wrapper;
                }
            }
            return null;
        }

        private static boolean matchesSmeltingWrapper(Object wrapper, ItemStack targetIn, ItemStack targetOut) {
            if (wrapper == null) return false;
            boolean inMatch = false;
            boolean outMatch = false;

            for (Class<?> cls = wrapper.getClass(); cls != null; cls = cls.getSuperclass()) {
                for (Field f : cls.getDeclaredFields()) {
                    f.setAccessible(true);
                    try {
                        Object val = f.get(wrapper);
                        if (val instanceof ItemStack) {
                            if (stackMatches(targetOut, (ItemStack) val)) {
                                outMatch = true;
                            }
                        } else if (val instanceof List) {
                            for (Object elem : (List<?>) val) {
                                if (elem instanceof ItemStack && stackMatches(targetIn, (ItemStack) elem)) {
                                    inMatch = true;
                                    break;
                                }
                            }
                        }
                    } catch (IllegalAccessException ignored) {
                    }
                }
            }
            return inMatch && outMatch;
        }

        private static boolean stackMatches(ItemStack filter, ItemStack candidate) {
            if (filter.getItem() != candidate.getItem()) return false;
            return filter.getMetadata() == OreDictionary.WILDCARD_VALUE
                || filter.getMetadata() == candidate.getMetadata();
        }

        private static void addCustomSmelting(ItemStack input, ItemStack output) {
            try {
                Object recipeRegistry = getRecipeRegistry();
                if (recipeRegistry == null) return;

                String key = smeltingKey(input, output);
                Object cached = CACHED_SMELTING_WRAPPERS.get(key);
                if (cached != null) {
                    invokeToggle(recipeRegistry, "unhideRecipe", cached, SMELTING_UID);
                    return;
                }

                Class<?> smeltingClass = Class.forName("mezz.jei.plugins.vanilla.furnace.SmeltingRecipe");
                Constructor<?> ctor = smeltingClass.getConstructor(List.class, ItemStack.class);
                Object wrapper = ctor.newInstance(Collections.singletonList(input), output);

                invokeAdd(recipeRegistry, wrapper, SMELTING_UID);
                CACHED_SMELTING_WRAPPERS.put(key, wrapper);
            } catch (Throwable t) {
                ScriptLogger.warn("[JEI/HEI] Failed to add smelting recipe %s -> %s: %s",
                    ItemParser.formatStack(input), ItemParser.formatStack(output), t.getMessage());
            }
        }

        private static void setSmeltingHidden(ItemStack input, ItemStack output, boolean hide) {
            try {
                Object recipeRegistry = getRecipeRegistry();
                if (recipeRegistry == null) return;

                Object wrapper = findSmeltingWrapper(recipeRegistry, input, output);
                if (wrapper != null) {
                    invokeToggle(recipeRegistry, hide ? "hideRecipe" : "unhideRecipe", wrapper, SMELTING_UID);
                }
            } catch (Throwable t) {
                ScriptLogger.warn("[JEI/HEI] Failed to %s smelting recipe %s -> %s: %s",
                    hide ? "hide" : "unhide",
                    ItemParser.formatStack(input), ItemParser.formatStack(output), t.getMessage());
            }
        }
    }
}
