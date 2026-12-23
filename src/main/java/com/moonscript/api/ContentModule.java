package com.moonscript.api;

import com.moonscript.core.MoonScriptMod;
import com.moonscript.core.ScriptLogger;
import net.minecraft.block.Block;
import net.minecraft.block.SoundType;
import net.minecraft.block.material.Material;
import net.minecraft.client.renderer.block.model.ModelResourceLocation;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.creativetab.CreativeTabs;
import net.minecraft.item.EnumRarity;
import net.minecraft.item.Item;
import net.minecraft.item.ItemBlock;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraft.world.World;
import net.minecraftforge.client.event.ModelRegistryEvent;
import net.minecraftforge.client.model.ModelLoader;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegistryEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import party.iroiro.luajava.JFunction;
import party.iroiro.luajava.Lua;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class ContentModule {
    private static final List<Item> PENDING_ITEMS = new ArrayList<>();
    private static final List<Block> PENDING_BLOCKS = new ArrayList<>();
    private static volatile boolean busRegistered = false;

    private ContentModule() {}

    public static void install(Lua L) {
        ensureBusRegistered();

        L.createTable(0, 2);
        L.push((JFunction) ContentModule::handleItem);
        L.setField(-2, "item");
        L.push((JFunction) ContentModule::handleBlock);
        L.setField(-2, "block");
        L.setGlobal("content");
    }

    private static synchronized void ensureBusRegistered() {
        if (!busRegistered) {
            MinecraftForge.EVENT_BUS.register(new RegistryBridge());
            busRegistered = true;
        }
    }

    /**
     * content.item("steel_ingot", {
     *     stackSize = 64,
     *     tab = "materials",
     *     rarity = "uncommon",
     *     glow = false,
     *     tooltip = "Custom ingot"
     * })
     */
    private static int handleItem(Lua state) {
        String rawId = state.toString(1);
        if (rawId == null || rawId.trim().isEmpty()) {
            state.error("Usage: content.item(id, [optionsTable])");
            return 0;
        }

        int stackSize = 64;
        String tab = "misc";
        String rarity = "common";
        boolean glow = false;
        String tooltip = null;

        if (state.getTop() >= 2 && state.isTable(2)) {
            stackSize = getIntOpt(state, 2, "stackSize", 64);
            tab = getStringOpt(state, 2, "tab", "misc");
            rarity = getStringOpt(state, 2, "rarity", "common");
            glow = getBoolOpt(state, 2, "glow", false);
            tooltip = getStringOpt(state, 2, "tooltip", null);
        }

        ResourceLocation regName = toResourceLocation(rawId);
        final boolean hasGlow = glow;
        final EnumRarity enumRarity = parseRarity(rarity);
        final String tipText = tooltip;

        Item item = new Item() {
            @Override
            public boolean hasEffect(ItemStack stack) {
                return hasGlow || super.hasEffect(stack);
            }

            @Override
            public EnumRarity getRarity(ItemStack stack) {
                return enumRarity;
            }

            @Override
            @SideOnly(Side.CLIENT)
            public void addInformation(ItemStack stack, @Nullable World worldIn,
                                       List<String> tooltipList, ITooltipFlag flagIn) {
                if (tipText != null && !tipText.isEmpty()) {
                    tooltipList.add(tipText);
                }
            }
        };

        item.setRegistryName(regName);
        item.setTranslationKey(regName.getNamespace() + "." + regName.getPath());
        item.setMaxStackSize(Math.max(1, Math.min(64, stackSize)));
        item.setCreativeTab(parseCreativeTab(tab));

        PENDING_ITEMS.add(item);
        ScriptLogger.info("[content] Queued item: %s", regName);

        state.push(regName.toString());
        return 1;
    }

    /**
     * content.block("steel_block", {
     *     material = "iron",
     *     hardness = 5.0,
     *     resistance = 10.0,
     *     harvestTool = "pickaxe",
     *     harvestLevel = 2,
     *     light = 0.0,
     *     tab = "buildingBlocks"
     * })
     */
    private static int handleBlock(Lua state) {
        String rawId = state.toString(1);
        if (rawId == null || rawId.trim().isEmpty()) {
            state.error("Usage: content.block(id, [optionsTable])");
            return 0;
        }

        String materialName = "rock";
        float hardness = 2.0f;
        float resistance = 10.0f;
        String harvestTool = "pickaxe";
        int harvestLevel = 0;
        float light = 0.0f;
        String tab = "buildingBlocks";

        if (state.getTop() >= 2 && state.isTable(2)) {
            materialName = getStringOpt(state, 2, "material", "rock");
            hardness = getFloatOpt(state, 2, "hardness", 2.0f);
            resistance = getFloatOpt(state, 2, "resistance", 10.0f);
            harvestTool = getStringOpt(state, 2, "harvestTool", "pickaxe");
            harvestLevel = getIntOpt(state, 2, "harvestLevel", 0);
            light = getFloatOpt(state, 2, "light", 0.0f);
            tab = getStringOpt(state, 2, "tab", "buildingBlocks");
        }

        ResourceLocation regName = toResourceLocation(rawId);
        Material mat = parseMaterial(materialName);

        Block block = new Block(mat) {
            {
                setSoundType(soundForMaterial(mat));
            }
        };
        block.setRegistryName(regName);
        block.setTranslationKey(regName.getNamespace() + "." + regName.getPath());
        block.setHardness(hardness);
        block.setResistance(resistance);
        block.setLightLevel(Math.max(0.0f, Math.min(1.0f, light)));
        block.setCreativeTab(parseCreativeTab(tab));
        if (harvestTool != null && !harvestTool.isEmpty()) {
            block.setHarvestLevel(harvestTool, harvestLevel);
        }

        ItemBlock itemBlock = new ItemBlock(block);
        itemBlock.setRegistryName(regName);

        PENDING_BLOCKS.add(block);
        PENDING_ITEMS.add(itemBlock);
        ScriptLogger.info("[content] Queued block: %s", regName);

        state.push(regName.toString());
        return 1;
    }

    private static ResourceLocation toResourceLocation(String raw) {
        String s = raw.trim().toLowerCase(Locale.ROOT);
        String defaultNs = MoonScriptMod.getRunConfig() != null
            ? MoonScriptMod.getRunConfig().packId
            : MoonScriptMod.MOD_ID;
        return s.contains(":")
            ? new ResourceLocation(s)
            : new ResourceLocation(defaultNs, s);
    }

    private static String getStringOpt(Lua state, int tableIdx, String key, String def) {
        state.getField(tableIdx, key);
        String val = state.isNil(-1) ? def : state.toString(-1);
        state.pop(1);
        return val != null ? val : def;
    }

    private static int getIntOpt(Lua state, int tableIdx, String key, int def) {
        state.getField(tableIdx, key);
        int val = state.isNil(-1) ? def : (int) state.toInteger(-1);
        state.pop(1);
        return val;
    }

    private static float getFloatOpt(Lua state, int tableIdx, String key, float def) {
        state.getField(tableIdx, key);
        float val = state.isNil(-1) ? def : (float) state.toNumber(-1);
        state.pop(1);
        return val;
    }

    private static boolean getBoolOpt(Lua state, int tableIdx, String key, boolean def) {
        state.getField(tableIdx, key);
        boolean val = state.isNil(-1) ? def : state.toBoolean(-1);
        state.pop(1);
        return val;
    }

    private static Material parseMaterial(String name) {
        switch (name.toLowerCase(Locale.ROOT)) {
            case "iron":
            case "metal": return Material.IRON;
            case "wood": return Material.WOOD;
            case "dirt":
            case "ground": return Material.GROUND;
            case "sand": return Material.SAND;
            case "glass": return Material.GLASS;
            case "cloth":
            case "wool": return Material.CLOTH;
            default: return Material.ROCK;
        }
    }

    private static SoundType soundForMaterial(Material mat) {
        if (mat == Material.IRON) return SoundType.METAL;
        if (mat == Material.WOOD) return SoundType.WOOD;
        if (mat == Material.GROUND) return SoundType.GROUND;
        if (mat == Material.SAND) return SoundType.SAND;
        if (mat == Material.GLASS) return SoundType.GLASS;
        if (mat == Material.CLOTH) return SoundType.CLOTH;
        return SoundType.STONE;
    }

    private static EnumRarity parseRarity(String name) {
        switch (name.toLowerCase(Locale.ROOT)) {
            case "uncommon": return EnumRarity.UNCOMMON;
            case "rare": return EnumRarity.RARE;
            case "epic": return EnumRarity.EPIC;
            default: return EnumRarity.COMMON;
        }
    }

    private static CreativeTabs parseCreativeTab(String name) {
        switch (name.toLowerCase(Locale.ROOT)) {
            case "buildingblocks":
            case "building": return CreativeTabs.BUILDING_BLOCKS;
            case "decorations": return CreativeTabs.DECORATIONS;
            case "redstone": return CreativeTabs.REDSTONE;
            case "transportation": return CreativeTabs.TRANSPORTATION;
            case "food": return CreativeTabs.FOOD;
            case "tools": return CreativeTabs.TOOLS;
            case "combat": return CreativeTabs.COMBAT;
            case "brewing": return CreativeTabs.BREWING;
            case "materials": return CreativeTabs.MATERIALS;
            default: return CreativeTabs.MISC;
        }
    }

    public static final class RegistryBridge {
        @SubscribeEvent
        public void onRegisterBlocks(RegistryEvent.Register<Block> event) {
            for (Block block : PENDING_BLOCKS) {
                event.getRegistry().register(block);
            }
        }

        @SubscribeEvent
        public void onRegisterItems(RegistryEvent.Register<Item> event) {
            for (Item item : PENDING_ITEMS) {
                event.getRegistry().register(item);
            }
        }

        @SubscribeEvent
        @SideOnly(Side.CLIENT)
        public void onRegisterModels(ModelRegistryEvent event) {
            for (Item item : PENDING_ITEMS) {
                ResourceLocation name = item.getRegistryName();
                if (name != null) {
                    ModelLoader.setCustomModelResourceLocation(
                        item, 0, new ModelResourceLocation(name, "inventory")
                    );
                }
            }
        }
    }
}
