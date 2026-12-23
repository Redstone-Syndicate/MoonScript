package com.moonscript.core;

import com.moonscript.client.MoonScriptResourcePack;
import com.moonscript.command.MoonScriptCommand;
import com.moonscript.lifecycle.ScriptManager;
import com.moonscript.lifecycle.ScriptPhase;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.FMLInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPostInitializationEvent;
import net.minecraftforge.fml.common.event.FMLPreInitializationEvent;
import net.minecraftforge.fml.common.event.FMLServerStartingEvent;
import net.minecraftforge.fml.relauncher.Side;

import java.nio.file.Path;

@Mod(
    modid = MoonScriptMod.MOD_ID,
    name = MoonScriptMod.NAME,
    version = MoonScriptMod.VERSION,
    acceptedMinecraftVersions = "[1.12.2]"
)
public final class MoonScriptMod {
    public static final String MOD_ID = "moonscript";
    public static final String NAME = "MoonScript";
    public static final String VERSION = "0.1.0";

    private static SandboxConfig config;
    private static RunConfig runConfig;
    private static ScriptManager scriptManager;

    public static SandboxConfig getConfig() {
        return config;
    }

    public static RunConfig getRunConfig() {
        return runConfig;
    }

    public static ScriptManager getScriptManager() {
        return scriptManager;
    }

    @Mod.EventHandler
    public void onPreInit(FMLPreInitializationEvent event) {
        Path gameDir = event.getModConfigurationDirectory().toPath().getParent();
        Path scriptsRoot = gameDir.resolve("moonscript");

        config = SandboxConfig.load(event.getSuggestedConfigurationFile().toPath());
        ScriptLogger.init(gameDir.resolve("logs").resolve("moonscript.log"));
        runConfig = RunConfig.loadOrCreate(scriptsRoot);

        scriptManager = new ScriptManager(scriptsRoot, config, runConfig);
        scriptManager.ensureDirectories();

        if (event.getSide() == Side.CLIENT) {
            MoonScriptResourcePack.install(scriptsRoot, runConfig.packName, runConfig.packId);
        }

        ScriptLogger.info("MoonScript %s initializing pack '%s' (id: %s, v%s).",
            VERSION, runConfig.packName, runConfig.packId, runConfig.version);

        ScriptManager.ReloadResult result = scriptManager.loadPhase(ScriptPhase.PRE_INIT);
        if (!result.isSuccess()) {
            ScriptLogger.error("preInit finished with %d error(s).", result.getErrors().size());
        }
    }

    @Mod.EventHandler
    public void onInit(FMLInitializationEvent event) {
        ScriptManager.ReloadResult result = scriptManager.loadPhase(ScriptPhase.INIT);
        if (!result.isSuccess()) {
            ScriptLogger.error("init finished with %d error(s).", result.getErrors().size());
        }
    }

    @Mod.EventHandler
    public void onPostInit(FMLPostInitializationEvent event) {
        scriptManager.reloadPhase(ScriptPhase.POST_INIT);
        if (event.getSide() == Side.CLIENT) {
            scriptManager.reloadPhase(ScriptPhase.CLIENT);
        }
    }

    @Mod.EventHandler
    public void onServerStarting(FMLServerStartingEvent event) {
        event.registerServerCommand(new MoonScriptCommand(scriptManager));
    }
}
