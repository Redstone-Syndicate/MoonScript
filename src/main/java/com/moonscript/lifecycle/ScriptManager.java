package com.moonscript.lifecycle;

import com.moonscript.core.RunConfig;
import com.moonscript.core.SandboxConfig;
import com.moonscript.core.ScriptLogger;
import com.moonscript.vm.LuaErrorFormatter;
import com.moonscript.vm.SandboxContext;
import com.moonscript.vm.SandboxFactory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Stream;

public final class ScriptManager {
    public static final class ReloadResult {
        private final ScriptPhase phase;
        private final int loadedScripts;
        private final int appliedActions;
        private final long durationMs;
        private final List<String> errors;

        public ReloadResult(ScriptPhase phase, int loadedScripts, int appliedActions,
                            long durationMs, List<String> errors) {
            this.phase = phase;
            this.loadedScripts = loadedScripts;
            this.appliedActions = appliedActions;
            this.durationMs = durationMs;
            this.errors = Collections.unmodifiableList(errors);
        }

        public ScriptPhase getPhase() { return phase; }
        public int getLoadedScripts() { return loadedScripts; }
        public int getAppliedActions() { return appliedActions; }
        public long getDurationMs() { return durationMs; }
        public List<String> getErrors() { return errors; }
        public boolean isSuccess() { return errors.isEmpty(); }
    }

    private final Path scriptsRoot;
    private final SandboxConfig config;
    private final RunConfig runConfig;
    private final Map<ScriptPhase, SandboxContext> activeContexts = new EnumMap<>(ScriptPhase.class);
    private final Map<ScriptPhase, ReloadTracker> activeTrackers = new EnumMap<>(ScriptPhase.class);

    public ScriptManager(Path scriptsRoot, SandboxConfig config, RunConfig runConfig) {
        this.scriptsRoot = scriptsRoot;
        this.config = config;
        this.runConfig = runConfig;
    }

    public Path getScriptsRoot() {
        return scriptsRoot;
    }

    public void ensureDirectories() {
        try {
            Files.createDirectories(scriptsRoot.resolve("lib"));
            for (List<String> dirs : runConfig.loaders.values()) {
                for (String dir : dirs) {
                    Files.createDirectories(scriptsRoot.resolve(dir).normalize());
                }
            }
        } catch (IOException e) {
            ScriptLogger.error("Failed to create MoonScript directories: %s", e.getMessage());
        }
    }

    public ReloadResult loadPhase(ScriptPhase phase) {
        return reloadPhase(phase);
    }

    public synchronized ReloadResult reloadPhase(ScriptPhase phase) {
        long start = System.currentTimeMillis();
        List<Path> scripts = new ArrayList<>();
        for (String folder : runConfig.getFoldersForPhase(phase.getFolderName())) {
            Path dir = scriptsRoot.resolve(folder).normalize();
            if (dir.startsWith(scriptsRoot.toAbsolutePath().normalize())) {
                scripts.addAll(discoverScripts(dir));
            }
        }

        List<String> errors = new ArrayList<>();
        ReloadTracker nextTracker = new ReloadTracker();
        SandboxContext nextCtx = SandboxFactory.create(phase, scriptsRoot, nextTracker);
        int loadedCount = 0;

        for (Path script : scripts) {
            String relName = scriptsRoot.relativize(script).toString().replace('\\', '/');
            try {
                byte[] bytes = Files.readAllBytes(script);
                String code = new String(bytes, StandardCharsets.UTF_8);
                nextCtx.getLua().run(code);
                loadedCount++;
            } catch (Exception e) {
                String formatted = LuaErrorFormatter.format(relName, e);
                errors.add(formatted);
                ScriptLogger.error("%s", formatted);
                if (config.strictMode) {
                    nextCtx.close();
                    long elapsed = System.currentTimeMillis() - start;
                    ScriptLogger.warn("Reload aborted for phase '%s' (active state preserved).",
                        phase.getFolderName());
                    return new ReloadResult(phase, loadedCount, 0, elapsed, errors);
                }
            }
        }

        ReloadTracker previousTracker = activeTrackers.get(phase);
        SandboxContext previousCtx = activeContexts.get(phase);
        if (previousTracker != null && phase.isReloadable()) {
            previousTracker.revertAll();
        }

        try {
            nextTracker.applyAll();
            activeContexts.put(phase, nextCtx);
            activeTrackers.put(phase, nextTracker);
            if (previousCtx != null) {
                previousCtx.close();
            }
        } catch (Exception applyError) {
            String formatted = LuaErrorFormatter.format(phase.getFolderName(), applyError);
            errors.add(formatted);
            ScriptLogger.error("Apply failed, rolling back phase '%s': %s",
                phase.getFolderName(), formatted);
            nextTracker.revertAll();
            nextCtx.close();
            if (previousTracker != null && phase.isReloadable()) {
                try {
                    previousTracker.applyAll();
                } catch (Exception rollbackError) {
                    ScriptLogger.error("Rollback failed for phase '%s': %s",
                        phase.getFolderName(), rollbackError.getMessage());
                }
            }
        }

        long elapsed = System.currentTimeMillis() - start;
        ScriptLogger.info("Phase '%s': %d script(s), %d action(s) in %d ms (%d error(s)).",
            phase.getFolderName(), loadedCount, nextTracker.getAppliedCount(), elapsed, errors.size());
        return new ReloadResult(phase, loadedCount, nextTracker.getAppliedCount(), elapsed, errors);
    }

    public int getActiveActionCount(ScriptPhase phase) {
        ReloadTracker tracker = activeTrackers.get(phase);
        return tracker == null ? 0 : tracker.getAppliedCount();
    }

    private List<Path> discoverScripts(Path dir) {
        List<Path> found = new ArrayList<>();
        if (!Files.isDirectory(dir)) {
            return found;
        }
        try (Stream<Path> stream = Files.walk(dir)) {
            stream.filter(Files::isRegularFile)
                  .filter(p -> p.toString().endsWith(".lua"))
                  .sorted(Comparator.comparing(Path::toString))
                  .forEach(found::add);
        } catch (IOException e) {
            ScriptLogger.error("Failed to scan script directory '%s': %s", dir, e.getMessage());
        }
        return found;
    }
}
