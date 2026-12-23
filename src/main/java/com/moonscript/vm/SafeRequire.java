package com.moonscript.vm;

import party.iroiro.luajava.JFunction;
import party.iroiro.luajava.Lua;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;

public final class SafeRequire {
    private SafeRequire() {}

    public static void install(Lua L, Path scriptsRoot) {
        final Path root = scriptsRoot.toAbsolutePath().normalize();
        final Path libRoot = root.resolve("lib").normalize();
        final Map<String, Integer> cacheRefs = new HashMap<>();

        L.push((JFunction) state -> {
            String moduleName = state.toString(1);
            if (moduleName == null || moduleName.isEmpty()) {
                state.error("require() expects a non-empty module name");
                return 0;
            }

            if (cacheRefs.containsKey(moduleName)) {
                state.refGet(cacheRefs.get(moduleName));
                return 1;
            }

            String rel = moduleName.replace('.', '/') + ".lua";
            Path candidate = libRoot.resolve(rel).normalize();
            if (!candidate.startsWith(root) || !Files.isRegularFile(candidate)) {
                candidate = root.resolve(rel).normalize();
            }

            if (!candidate.startsWith(root) || !Files.isRegularFile(candidate)) {
                state.error("Module not found or blocked: " + moduleName);
                return 0;
            }

            try {
                byte[] source = Files.readAllBytes(candidate);
                String code = new String(source, StandardCharsets.UTF_8);
                int topBefore = state.getTop();
                state.run(code);

                if (state.getTop() <= topBefore) {
                    state.push(true);
                }

                // Simpan hasil module ke registry Lua agar aman saat dipanggil ulang
                state.pushValue(-1);
                int ref = state.ref();
                cacheRefs.put(moduleName, ref);
                return 1;
            } catch (Exception e) {
                state.error("Failed to load module '" + moduleName + "': " + e.getMessage());
                return 0;
            }
        });

        L.setGlobal("require");
    }
}
