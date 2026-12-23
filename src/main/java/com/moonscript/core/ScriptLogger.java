package com.moonscript.core;

import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.Logger;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;

public final class ScriptLogger {
    private static final Logger LOG = LogManager.getLogger(MoonScriptMod.NAME);
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static Path logFile;

    private ScriptLogger() {}

    public static void init(Path path) {
        logFile = path;
        try {
            if (path.getParent() != null) {
                Files.createDirectories(path.getParent());
            }
            Files.write(path, new byte[0],
                StandardOpenOption.CREATE,
                StandardOpenOption.TRUNCATE_EXISTING);
        } catch (IOException e) {
            LOG.warn("Could not initialize MoonScript log file: {}", path, e);
        }
    }

    public static void info(String format, Object... args) {
        String msg = String.format(format, args);
        write("INFO", msg);
        if (shouldMirror()) {
            LOG.info(msg);
        }
    }

    public static void warn(String format, Object... args) {
        String msg = String.format(format, args);
        write("WARN", msg);
        if (shouldMirror()) {
            LOG.warn(msg);
        }
    }

    public static void error(String format, Object... args) {
        String msg = String.format(format, args);
        write("ERROR", msg);
        if (shouldMirror()) {
            LOG.error(msg);
        }
    }

    private static boolean shouldMirror() {
        SandboxConfig cfg = MoonScriptMod.getConfig();
        return cfg == null || cfg.logToConsole;
    }

    private static synchronized void write(String level, String message) {
        if (logFile == null) return;
        String line = String.format("[%s] [%s] %s%n",
            LocalTime.now().format(TIME_FMT), level, message);
        try {
            Files.write(logFile, line.getBytes(StandardCharsets.UTF_8),
                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) {
        }
    }
}
