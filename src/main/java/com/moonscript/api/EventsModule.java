package com.moonscript.api;

import com.moonscript.core.ScriptLogger;
import com.moonscript.lifecycle.ReloadTracker;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.Entity;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentString;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.living.LivingDeathEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.world.BlockEvent;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.PlayerEvent;
import party.iroiro.luajava.JFunction;
import party.iroiro.luajava.Lua;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

public final class EventsModule {
    private static final class ListenerEntry {
        final Lua lua;
        final int callbackRef;
        volatile boolean active;

        ListenerEntry(Lua lua, int callbackRef) {
            this.lua = lua;
            this.callbackRef = callbackRef;
            this.active = true;
        }
    }

    private static final Map<String, List<ListenerEntry>> LISTENERS = new ConcurrentHashMap<>();
    private static volatile boolean busRegistered = false;

    private EventsModule() {}

    public static void install(Lua L, ReloadTracker tracker) {
        ensureBusRegistered();

        L.createTable(0, 1);
        L.push((JFunction) state -> handleOn(state, tracker));
        L.setField(-2, "on");
        L.setGlobal("events");
    }

    private static synchronized void ensureBusRegistered() {
        if (!busRegistered) {
            MinecraftForge.EVENT_BUS.register(new ForgeBridge());
            busRegistered = true;
        }
    }

    /**
     * events.on("block_break", function(ctx) ... end)
     */
    private static int handleOn(Lua state, ReloadTracker tracker) {
        String eventName = state.toString(1);
        if (eventName == null || eventName.trim().isEmpty() || !state.isFunction(2)) {
            state.error("Usage: events.on(eventName, callbackFunction)");
            return 0;
        }

        final String key = eventName.trim().toLowerCase(Locale.ROOT);
        state.pushValue(2);
        final int ref = state.ref();
        final ListenerEntry entry = new ListenerEntry(state, ref);

        tracker.record(new ReloadTracker.RevertableAction() {
            @Override
            public String description() {
                return "events.on(" + key + ")";
            }

            @Override
            public void apply() {
                entry.active = true;
                LISTENERS.computeIfAbsent(key, k -> new CopyOnWriteArrayList<>()).add(entry);
            }

            @Override
            public void revert() {
                entry.active = false;
                List<ListenerEntry> list = LISTENERS.get(key);
                if (list != null) {
                    list.remove(entry);
                }
            }
        });
        return 0;
    }

    private static void dispatch(String eventName, ContextBuilder builder) {
        List<ListenerEntry> list = LISTENERS.get(eventName);
        if (list == null || list.isEmpty()) {
            return;
        }

        for (ListenerEntry entry : list) {
            if (!entry.active) continue;
            Lua L = entry.lua;
            synchronized (L) {
                if (!entry.active) continue;
                int topBefore = L.getTop();
                try {
                    L.refGet(entry.callbackRef);
                    L.createTable(0, 6);
                    builder.populate(L);
                    L.pCall(1, 0);
                } catch (Throwable t) {
                    ScriptLogger.error("[events:%s] Callback error: %s", eventName, t.getMessage());
                } finally {
                    L.setTop(topBefore);
                }
            }
        }
    }

    private static void pushPlayerHelpers(Lua L, EntityPlayer player) {
        if (player == null) return;
        L.createTable(0, 4);

        L.push(player.getName());
        L.setField(-2, "name");

        L.push(player.isSneaking());
        L.setField(-2, "isSneaking");

        L.push(player.isCreative());
        L.setField(-2, "isCreative");

        L.push((JFunction) state -> {
            String msg = state.toString(1);
            if (msg != null) {
                player.sendMessage(new TextComponentString(msg));
            }
            return 0;
        });
        L.setField(-2, "sendMessage");

        L.setField(-2, "player");
    }

    private static void pushBlockInfo(Lua L, IBlockState blockState, BlockPos pos) {
        L.createTable(0, 5);
        String id = blockState.getBlock().getRegistryName() != null
            ? blockState.getBlock().getRegistryName().toString()
            : "minecraft:air";
        L.push(id);
        L.setField(-2, "id");
        L.push(pos.getX());
        L.setField(-2, "x");
        L.push(pos.getY());
        L.setField(-2, "y");
        L.push(pos.getZ());
        L.setField(-2, "z");
        L.setField(-2, "block");
    }

    @FunctionalInterface
    private interface ContextBuilder {
        void populate(Lua L);
    }

    public static final class ForgeBridge {
        @SubscribeEvent
        public void onBlockBreak(BlockEvent.BreakEvent event) {
            if (event.getWorld().isRemote) return;
            dispatch("block_break", L -> {
                pushPlayerHelpers(L, event.getPlayer());
                pushBlockInfo(L, event.getState(), event.getPos());
                L.push((JFunction) state -> {
                    event.setCanceled(true);
                    return 0;
                });
                L.setField(-2, "cancel");
            });
        }

        @SubscribeEvent
        public void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
            if (event.getWorld().isRemote) return;
            dispatch("right_click_block", L -> {
                pushPlayerHelpers(L, event.getEntityPlayer());
                pushBlockInfo(L, event.getWorld().getBlockState(event.getPos()), event.getPos());
                L.push(ItemParser.formatStack(event.getItemStack()));
                L.setField(-2, "item");
                L.push((JFunction) state -> {
                    event.setCanceled(true);
                    return 0;
                });
                L.setField(-2, "cancel");
            });
        }

        @SubscribeEvent
        public void onPlayerJoin(PlayerEvent.PlayerLoggedInEvent event) {
            dispatch("player_join", L -> pushPlayerHelpers(L, event.player));
        }

        @SubscribeEvent
        public void onEntityDeath(LivingDeathEvent event) {
            if (event.getEntityLiving().world.isRemote) return;
            Entity target = event.getEntityLiving();
            String id = net.minecraft.entity.EntityList.getKey(target) != null
                ? net.minecraft.entity.EntityList.getKey(target).toString()
                : target.getName();

            dispatch("entity_death", L -> {
                L.push(id);
                L.setField(-2, "entity");
                L.push(event.getSource().getDamageType());
                L.setField(-2, "damageType");
                if (event.getSource().getTrueSource() instanceof EntityPlayer) {
                    pushPlayerHelpers(L, (EntityPlayer) event.getSource().getTrueSource());
                }
            });
        }
    }
}
