package com.moonscript.api;

import com.moonscript.lifecycle.ReloadTracker;
import net.minecraft.item.ItemStack;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.entity.player.ItemTooltipEvent;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import net.minecraftforge.oredict.OreDictionary;
import party.iroiro.luajava.JFunction;
import party.iroiro.luajava.Lua;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

public final class TooltipsModule {
    private static final class TooltipRule {
        final ItemStack target;
        final String text;
        final boolean clearAll;

        TooltipRule(ItemStack target, String text, boolean clearAll) {
            this.target = target.copy();
            this.text = text;
            this.clearAll = clearAll;
        }

        boolean matches(ItemStack stack) {
            if (stack.isEmpty() || target.getItem() != stack.getItem()) {
                return false;
            }
            return target.getMetadata() == OreDictionary.WILDCARD_VALUE
                || target.getMetadata() == stack.getMetadata();
        }
    }

    private static final List<TooltipRule> RULES = new CopyOnWriteArrayList<>();
    private static volatile boolean busRegistered = false;

    private TooltipsModule() {}

    public static void install(Lua L, ReloadTracker tracker) {
        if (FMLCommonHandler.instance().getSide() != Side.CLIENT) {
            return;
        }
        ClientBridge.ensureBusRegistered();

        L.createTable(0, 2);

        L.push((JFunction) state -> handleAdd(state, tracker));
        L.setField(-2, "add");

        L.push((JFunction) state -> handleClear(state, tracker));
        L.setField(-2, "clear");

        L.setGlobal("tooltips");
    }

    private static int handleAdd(Lua state, ReloadTracker tracker) {
        String spec = state.toString(1);
        String line = state.toString(2);
        if (spec == null || line == null) {
            state.error("Usage: tooltips.add(itemSpec, text)");
            return 0;
        }

        final ItemStack target;
        try {
            target = ItemParser.parseItemStack(spec, true);
        } catch (IllegalArgumentException e) {
            state.error("tooltips.add: " + e.getMessage());
            return 0;
        }

        final TooltipRule rule = new TooltipRule(target, line, false);
        tracker.record(new ReloadTracker.RevertableAction() {
            @Override
            public String description() {
                return "tooltips.add(" + spec + ")";
            }

            @Override
            public void apply() {
                RULES.add(rule);
            }

            @Override
            public void revert() {
                RULES.remove(rule);
            }
        });
        return 0;
    }

    private static int handleClear(Lua state, ReloadTracker tracker) {
        String spec = state.toString(1);
        if (spec == null) {
            state.error("Usage: tooltips.clear(itemSpec)");
            return 0;
        }

        final ItemStack target;
        try {
            target = ItemParser.parseItemStack(spec, true);
        } catch (IllegalArgumentException e) {
            state.error("tooltips.clear: " + e.getMessage());
            return 0;
        }

        final TooltipRule rule = new TooltipRule(target, "", true);
        tracker.record(new ReloadTracker.RevertableAction() {
            @Override
            public String description() {
                return "tooltips.clear(" + spec + ")";
            }

            @Override
            public void apply() {
                RULES.add(rule);
            }

            @Override
            public void revert() {
                RULES.remove(rule);
            }
        });
        return 0;
    }

    @SideOnly(Side.CLIENT)
    private static final class ClientBridge {
        private static synchronized void ensureBusRegistered() {
            if (!busRegistered) {
                MinecraftForge.EVENT_BUS.register(new ClientBridge());
                busRegistered = true;
            }
        }

        @SubscribeEvent
        public void onTooltip(ItemTooltipEvent event) {
            if (RULES.isEmpty() || event.getItemStack().isEmpty()) {
                return;
            }
            List<String> lines = event.getToolTip();
            ItemStack stack = event.getItemStack();

            for (TooltipRule rule : RULES) {
                if (!rule.matches(stack)) continue;
                if (rule.clearAll) {
                    // Sisakan nama item di baris ke-0
                    if (lines.size() > 1) {
                        lines.subList(1, lines.size()).clear();
                    }
                } else {
                    lines.add(rule.text);
                }
            }
        }
    }
}
