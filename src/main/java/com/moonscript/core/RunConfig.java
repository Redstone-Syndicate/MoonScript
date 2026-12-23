package com.moonscript.core;

import com.google.gson.*;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public final class RunConfig {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final JsonParser PARSER = new JsonParser();

    public final String packName;
    public final String packId;
    public final String author;
    public final String version;
    public final boolean debug;
    public final Map<String, List<String>> loaders;

    private RunConfig(String packName, String packId, String author, String version,
                      boolean debug, Map<String, List<String>> loaders) {
        this.packName = packName;
        this.packId = sanitizeId(packId);
        this.author = author;
        this.version = version;
        this.debug = debug;
        this.loaders = loaders;
    }

    public List<String> getFoldersForPhase(String phaseName) {
        return loaders.getOrDefault(phaseName, Collections.singletonList(phaseName + "/"));
    }

    public static RunConfig loadOrCreate(Path scriptsRoot) {
        Path file = scriptsRoot.resolve("runConfig.json");
        try {
            Files.createDirectories(scriptsRoot);
            if (!Files.exists(file)) {
                RunConfig defaults = createDefault();
                write(file, defaults);
                return defaults;
            }

            String json = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
            JsonObject obj = PARSER.parse(json).getAsJsonObject();

            String packName = getString(obj, "packName", "MoonScript Pack");
            String packId = getString(obj, "packId", MoonScriptMod.MOD_ID);
            String author = getString(obj, "author", "");
            String version = getString(obj, "version", "1.0.0");
            boolean debug = obj.has("debug") && obj.get("debug").getAsBoolean();

            Map<String, List<String>> loaders = defaultLoaders();
            if (obj.has("loaders") && obj.get("loaders").isJsonObject()) {
                JsonObject loadersObj = obj.getAsJsonObject("loaders");
                for (Map.Entry<String, JsonElement> entry : loadersObj.entrySet()) {
                    if (entry.getValue().isJsonArray()) {
                        List<String> dirs = new ArrayList<>();
                        for (JsonElement el : entry.getValue().getAsJsonArray()) {
                            String dir = el.getAsString().trim();
                            if (!dir.isEmpty()) {
                                dirs.add(dir);
                            }
                        }
                        loaders.put(entry.getKey(), dirs);
                    }
                }
            }

            return new RunConfig(packName, packId, author, version, debug, loaders);
        } catch (Exception e) {
            ScriptLogger.error("Failed to load runConfig.json, using defaults: %s", e.getMessage());
            return createDefault();
        }
    }

    private static RunConfig createDefault() {
        return new RunConfig(
            "MoonScript Pack",
            MoonScriptMod.MOD_ID,
            "",
            "1.0.0",
            false,
            defaultLoaders()
        );
    }

    private static Map<String, List<String>> defaultLoaders() {
        Map<String, List<String>> map = new LinkedHashMap<>();
        map.put("preInit", Collections.singletonList("preInit/"));
        map.put("init", Collections.singletonList("init/"));
        map.put("postInit", Collections.singletonList("postInit/"));
        map.put("client", Collections.singletonList("client/"));
        return map;
    }

    private static void write(Path file, RunConfig cfg) throws IOException {
        JsonObject root = new JsonObject();
        root.addProperty("packName", cfg.packName);
        root.addProperty("packId", cfg.packId);
        root.addProperty("author", cfg.author);
        root.addProperty("version", cfg.version);
        root.addProperty("debug", cfg.debug);

        JsonObject loadersObj = new JsonObject();
        for (Map.Entry<String, List<String>> entry : cfg.loaders.entrySet()) {
            JsonArray arr = new JsonArray();
            for (String dir : entry.getValue()) {
                arr.add(new JsonPrimitive(dir));
            }
            loadersObj.add(entry.getKey(), arr);
        }
        root.add("loaders", loadersObj);

        Files.write(file, GSON.toJson(root).getBytes(StandardCharsets.UTF_8));
    }

    private static String getString(JsonObject obj, String key, String def) {
        if (obj.has(key) && obj.get(key).isJsonPrimitive()) {
            String val = obj.get(key).getAsString().trim();
            return val.isEmpty() ? def : val;
        }
        return def;
    }

    private static String sanitizeId(String raw) {
        String clean = raw.trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "");
        return clean.isEmpty() ? MoonScriptMod.MOD_ID : clean;
    }
}
