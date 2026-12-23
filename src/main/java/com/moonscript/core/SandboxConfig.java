package com.moonscript.core;

import net.minecraftforge.common.config.Configuration;

import java.nio.file.Path;

public final class SandboxConfig {
    public final long scriptTimeoutMillis;
    public final boolean strictMode;
    public final boolean logToConsole;

    private SandboxConfig(long scriptTimeoutMillis, boolean strictMode, boolean logToConsole) {
        this.scriptTimeoutMillis = scriptTimeoutMillis;
        this.strictMode = strictMode;
        this.logToConsole = logToConsole;
    }

    public static SandboxConfig load(Path configFile) {
        Configuration cfg = new Configuration(configFile.toFile());
        cfg.load();

        long timeoutMs = cfg.getInt(
            "scriptTimeoutMillis",
            "sandbox",
            2500,
            100,
            30000,
            "Maximum wall-clock milliseconds allowed for a single script file load."
        );
        boolean strict = cfg.getBoolean(
            "strictMode",
            "sandbox",
            true,
            "Abort the entire phase reload if any script fails to compile or execute."
        );
        boolean consoleLog = cfg.getBoolean(
            "logToConsole",
            "logging",
            true,
            "Mirror MoonScript logs to the main Minecraft console."
        );

        if (cfg.hasChanged()) {
            cfg.save();
        }
        return new SandboxConfig(timeoutMs, strict, consoleLog);
    }
}
