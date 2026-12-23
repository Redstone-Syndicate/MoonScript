package com.moonscript.api;

import com.moonscript.core.ScriptLogger;
import com.moonscript.lifecycle.ReloadTracker;
import net.minecraft.block.Block;
import net.minecraft.block.state.IBlockState;
import net.minecraft.block.state.pattern.BlockMatcher;
import net.minecraft.init.Blocks;
import net.minecraft.util.ResourceLocation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.chunk.IChunkProvider;
import net.minecraft.world.gen.IChunkGenerator;
import net.minecraft.world.gen.feature.WorldGenMinable;
import net.minecraftforge.fml.common.IWorldGenerator;
import net.minecraftforge.fml.common.registry.ForgeRegistries;
import net.minecraftforge.fml.common.registry.GameRegistry;
import party.iroiro.luajava.JFunction;
import party.iroiro.luajava.Lua;

import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;

public final class WorldGenModule {
    private static final class OreRule {
        final String id;
        final IBlockState oreState;
        final Block replaceBlock;
        final int minY;
        final int maxY;
        final int veinSize;
        final int chances;
        final Set<Integer> dimensions;
        final WorldGenMinable generator;

        OreRule(String id, IBlockState oreState, Block replaceBlock,
                int minY, int maxY, int veinSize, int chances, Set<Integer> dimensions) {
            this.id = id;
            this.oreState = oreState;
            this.replaceBlock = replaceBlock;
            this.minY = Math.max(0, minY);
            this.maxY = Math.min(255, Math.max(this.minY, maxY));
            this.veinSize = Math.max(1, veinSize);
            this.chances = Math.max(1, chances);
            this.dimensions = dimensions;
            this.generator = new WorldGenMinable(
                oreState,
                this.veinSize,
                BlockMatcher.forBlock(replaceBlock)
            );
        }
    }

    private static final List<OreRule> RULES = new CopyOnWriteArrayList<>();
    private static volatile boolean generatorRegistered = false;

    private WorldGenModule() {}

    public static void install(Lua L, ReloadTracker tracker) {
        ensureRegistered();

        L.createTable(0, 1);
        L.push((JFunction) state -> handleAddOre(state, tracker));
        L.setField(-2, "addOre");
        L.setGlobal("worldgen");
    }

    private static synchronized void ensureRegistered() {
        if (!generatorRegistered) {
            GameRegistry.registerWorldGenerator(new LuaWorldGenerator(), 5);
            generatorRegistered = true;
        }
    }

    /**
     * worldgen.addOre("steel_vein", "moonscript:steel_block", {
     *     minY = 12,
     *     maxY = 64,
     *     size = 8,
     *     chances = 10,
     *     dimensions = { 0 },
     *     replace = "minecraft:stone"
     * })
     */
    private static int handleAddOre(Lua state, ReloadTracker tracker) {
        String id = state.toString(1);
        String blockSpec = state.toString(2);
        if (id == null || id.trim().isEmpty() || blockSpec == null) {
            state.error("Usage: worldgen.addOre(id, blockSpec, [optionsTable])");
            return 0;
        }

        IBlockState oreState;
        try {
            oreState = parseBlockState(blockSpec);
        } catch (IllegalArgumentException e) {
            state.error("worldgen.addOre: " + e.getMessage());
            return 0;
        }

        int minY = 0;
        int maxY = 64;
        int size = 8;
        int chances = 8;
        Block replaceBlock = Blocks.STONE;
        Set<Integer> dims = new HashSet<>();

        if (state.getTop() >= 3 && state.isTable(3)) {
            minY = getIntOpt(state, 3, "minY", 0);
            maxY = getIntOpt(state, 3, "maxY", 64);
            size = getIntOpt(state, 3, "size", 8);
            chances = getIntOpt(state, 3, "chances", 8);

            String replaceSpec = getStringOpt(state, 3, "replace", "minecraft:stone");
            try {
                replaceBlock = parseBlockState(replaceSpec).getBlock();
            } catch (IllegalArgumentException e) {
                state.error("worldgen.addOre replace: " + e.getMessage());
                return 0;
            }

            state.getField(3, "dimensions");
            if (state.isTable(-1)) {
                int dimTableIdx = state.getTop();
                for (int i = 1; ; i++) {
                    state.rawGetI(dimTableIdx, i);
                    if (state.isNil(-1)) {
                        state.pop(1);
                        break;
                    }
                    dims.add((int) state.toInteger(-1));
                    state.pop(1);
                }
            }
            state.pop(1);
        }

        if (dims.isEmpty()) {
            dims.add(0); // Default Overworld
        }

        final OreRule rule = new OreRule(id.trim(), oreState, replaceBlock, minY, maxY, size, chances, dims);
        tracker.record(new ReloadTracker.RevertableAction() {
            @Override
            public String description() {
                return "worldgen.addOre(" + rule.id + ")";
            }

            @Override
            public void apply() {
                RULES.add(rule);
                ScriptLogger.info("[worldgen] Registered ore '%s' (Y %d-%d, size %d, chances %d, dims %s)",
                    rule.id, rule.minY, rule.maxY, rule.veinSize, rule.chances, rule.dimensions);
            }

            @Override
            public void revert() {
                RULES.remove(rule);
            }
        });
        return 0;
    }

    @SuppressWarnings("deprecation")
    private static IBlockState parseBlockState(String raw) {
        String s = raw.trim();
        String[] parts = s.split(":");
        if (parts.length < 2 || parts.length > 3) {
            throw new IllegalArgumentException("invalid block format '" + raw + "'");
        }
        ResourceLocation blockId = new ResourceLocation(parts[0], parts[1]);
        Block block = ForgeRegistries.BLOCKS.getValue(blockId);
        if (block == null || block == Blocks.AIR) {
            throw new IllegalArgumentException("block not found '" + blockId + "'");
        }
        int meta = 0;
        if (parts.length == 3) {
            try {
                meta = Integer.parseInt(parts[2]);
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("invalid metadata in '" + raw + "'");
            }
        }
        return block.getStateFromMeta(meta);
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

    private static final class LuaWorldGenerator implements IWorldGenerator {
        @Override
        public void generate(Random random, int chunkX, int chunkZ, World world,
                             IChunkGenerator chunkGenerator, IChunkProvider chunkProvider) {
            if (RULES.isEmpty()) {
                return;
            }
            int dim = world.provider.getDimension();
            int baseX = chunkX * 16;
            int baseZ = chunkZ * 16;

            for (OreRule rule : RULES) {
                if (!rule.dimensions.contains(dim)) {
                    continue;
                }
                int range = rule.maxY - rule.minY + 1;
                for (int i = 0; i < rule.chances; i++) {
                    int x = baseX + random.nextInt(16);
                    int y = rule.minY + random.nextInt(range);
                    int z = baseZ + random.nextInt(16);
                    rule.generator.generate(world, random, new BlockPos(x, y, z));
                }
            }
        }
    }
}
