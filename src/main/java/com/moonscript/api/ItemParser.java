package com.moonscript.api;

import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.common.registry.ForgeRegistries;
import net.minecraftforge.oredict.OreDictionary;

public final class ItemParser {
    private ItemParser() {}

    public static Object parseIngredient(String spec) {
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

    public static ItemStack parseItemStack(String raw, boolean allowWildcard) {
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

    public static String formatStack(ItemStack stack) {
        if (stack.isEmpty() || stack.getItem().getRegistryName() == null) {
            return "minecraft:air";
        }
        String base = stack.getItem().getRegistryName().toString();
        int meta = stack.getMetadata();
        if (meta == OreDictionary.WILDCARD_VALUE) {
            return base + ":*";
        }
        return meta == 0 ? base : base + ":" + meta;
    }
}
