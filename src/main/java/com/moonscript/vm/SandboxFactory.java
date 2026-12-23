package com.moonscript.vm;

import com.moonscript.api.*;
import com.moonscript.core.MoonScriptMod;
import com.moonscript.core.RunConfig;
import com.moonscript.core.ScriptLogger;
import com.moonscript.lifecycle.ReloadTracker;
import com.moonscript.lifecycle.ScriptPhase;
import party.iroiro.luajava.JFunction;
import party.iroiro.luajava.Lua;
import party.iroiro.luajava.luajit.LuaJit;

import java.nio.file.Path;

public final class SandboxFactory {
    private SandboxFactory() {}

    public static SandboxContext create(ScriptPhase phase, Path scriptsRoot, ReloadTracker tracker) {
        Lua L = new LuaJit();

        // Whitelist stdlib aman — jangan buka io, os, package, debug, ffi, atau java
        L.openLibrary("base");
        L.openLibrary("table");
        L.openLibrary("string");
        L.openLibrary("math");
        L.openLibrary("bit");

        L.pushNil();
        L.setGlobal("dofile");
        L.pushNil();
        L.setGlobal("loadfile");
        L.pushNil();
        L.setGlobal("package");

        SafeRequire.install(L, scriptsRoot);

        L.push(phase.getFolderName());
        L.setGlobal("MOON_PHASE");

        RunConfig rc = MoonScriptMod.getRunConfig();
        if (rc != null) {
            L.createTable(0, 5);
            L.push(rc.packName);
            L.setField(-2, "name");
            L.push(rc.packId);
            L.setField(-2, "id");
            L.push(rc.author);
            L.setField(-2, "author");
            L.push(rc.version);
            L.setField(-2, "version");
            L.push(rc.debug);
            L.setField(-2, "debug");
            L.setGlobal("PACK");
        }

        L.createTable(0, 0);
        L.setGlobal("mods");

        installLogTable(L, phase);

        // Modul API MoonScript
        if (phase == ScriptPhase.PRE_INIT) {
            ContentModule.install(L);
        }
        RecipesModule.install(L, tracker);
        FurnaceModule.install(L, tracker);
        OreDictModule.install(L, tracker);
        ItemsModule.install(L, tracker);
        EventsModule.install(L, tracker);
        WorldGenModule.install(L, tracker);
        if (phase == ScriptPhase.CLIENT) {
            TooltipsModule.install(L, tracker);
        }

        return new SandboxContext(L);
    }

    private static void installLogTable(Lua L, ScriptPhase phase) {
        String tag = "[" + phase.getFolderName() + "] ";
        L.createTable(0, 3);

        L.push((JFunction) state -> {
            ScriptLogger.info("%s%s", tag, state.toString(1));
            return 0;
        });
        L.setField(-2, "info");

        L.push((JFunction) state -> {
            ScriptLogger.warn("%s%s", tag, state.toString(1));
            return 0;
        });
        L.setField(-2, "warn");

        L.push((JFunction) state -> {
            ScriptLogger.error("%s%s", tag, state.toString(1));
            return 0;
        });
        L.setField(-2, "error");

        L.setGlobal("log");
    }
}
