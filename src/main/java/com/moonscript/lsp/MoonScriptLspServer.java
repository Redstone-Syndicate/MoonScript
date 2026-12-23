package com.moonscript.lsp;

import com.google.gson.*;
import com.moonscript.core.MoonScriptMod;
import com.moonscript.core.ScriptLogger;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fluids.FluidRegistry;
import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.fml.common.ModContainer;
import net.minecraftforge.fml.common.registry.ForgeRegistries;
import net.minecraftforge.oredict.OreDictionary;

import java.io.*;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.*;

public final class MoonScriptLspServer {
    public static final int DEFAULT_PORT = 25575;

    private static final Gson GSON = new Gson();
    private static final JsonParser PARSER = new JsonParser();

    private static volatile MoonScriptLspServer instance;

    private final int port;
    private volatile boolean running;
    private ServerSocket serverSocket;
    private Thread acceptThread;

    private static final class ApiSymbol {
        final String label;
        final String signature;
        final String doc;
        final int kind; // 3 = Function, 6 = Variable, 9 = Module

        ApiSymbol(String label, String signature, String doc, int kind) {
            this.label = label;
            this.signature = signature;
            this.doc = doc;
            this.kind = kind;
        }
    }

    private static final List<ApiSymbol> API_SYMBOLS = Arrays.asList(
        // Global
        new ApiSymbol("MOON_PHASE", "MOON_PHASE: string", "Fase aktif saat skrip berjalan (preInit, init, postInit, client).", 6),
        new ApiSymbol("PACK", "PACK: { name, id, author, version, debug }", "Metadata pack dari moonscript/runConfig.json.", 6),
        new ApiSymbol("mods", "mods: table", "Namespace modul kompatibilitas mod pihak ketiga.", 9),
        new ApiSymbol("require", "require(specifier: string) -> any", "Memuat modul Lua dari folder moonscript/lib/ atau root moonscript/.", 3),

        // log
        new ApiSymbol("log", "log", "Utilitas logging MoonScript ke logs/moonscript.log.", 9),
        new ApiSymbol("log.info", "log.info(message: string)", "Tulis log level INFO.", 3),
        new ApiSymbol("log.warn", "log.warn(message: string)", "Tulis log level WARN.", 3),
        new ApiSymbol("log.error", "log.error(message: string)", "Tulis log level ERROR.", 3),

        // recipes
        new ApiSymbol("recipes", "recipes", "Manipulasi resep crafting (hot-reload + sync HEI/JEI).", 9),
        new ApiSymbol("recipes.remove", "recipes.remove(recipeId: string)", "Menonaktifkan resep crafting memakai DummyRecipe (aman untuk advancement).", 3),
        new ApiSymbol("recipes.addShaped", "recipes.addShaped(id: string, output: string, pattern: string[], keys: table)", "Menambahkan ShapedOreRecipe baru.", 3),
        new ApiSymbol("recipes.addShapeless", "recipes.addShapeless(id: string, output: string, ingredients: string[])", "Menambahkan ShapelessOreRecipe baru.", 3),
        new ApiSymbol("recipes.addSmelting", "recipes.addSmelting(input: string, output: string, xp?: number)", "Menambahkan resep smelting furnace.", 3),

        // furnace
        new ApiSymbol("furnace", "furnace", "Manipulasi resep furnace (hot-reload + sync HEI/JEI minecraft.smelting).", 9),
        new ApiSymbol("furnace.add", "furnace.add(input: string, output: string, xp?: number)", "Menambahkan resep furnace baru.", 3),
        new ApiSymbol("furnace.removeByInput", "furnace.removeByInput(input: string)", "Menghapus resep furnace berdasarkan item input.", 3),
        new ApiSymbol("furnace.removeByOutput", "furnace.removeByOutput(output: string)", "Menghapus resep furnace berdasarkan item output.", 3),
        new ApiSymbol("furnace.removeAll", "furnace.removeAll()", "Menghapus semua resep furnace.", 3),

        // oredict
        new ApiSymbol("oredict", "oredict", "Manipulasi OreDictionary (hot-reload).", 9),
        new ApiSymbol("oredict.add", "oredict.add(oreName: string, itemSpec: string)", "Mendaftarkan item ke entri OreDictionary.", 3),
        new ApiSymbol("oredict.remove", "oredict.remove(oreName: string, itemSpec: string)", "Menghapus item dari entri OreDictionary.", 3),
        new ApiSymbol("oredict.clear", "oredict.clear(oreName: string)", "Mengosongkan semua item dari entri OreDictionary.", 3),
        new ApiSymbol("oredict.getItems", "oredict.getItems(oreName: string) -> string[]", "Mengembalikan daftar item pada oreName.", 3),
        new ApiSymbol("oredict.getNames", "oredict.getNames(itemSpec: string) -> string[]", "Mengembalikan semua oreName milik item.", 3),
        new ApiSymbol("oredict.exists", "oredict.exists(oreName: string) -> boolean", "Mengecek apakah oreName terdaftar.", 3),

        // items
        new ApiSymbol("items", "items", "Inspeksi dan utilitas item registry.", 9),
        new ApiSymbol("items.exists", "items.exists(itemSpec: string) -> boolean", "Mengecek apakah item ada di ForgeRegistries.ITEMS.", 3),
        new ApiSymbol("items.getName", "items.getName(itemSpec: string) -> string", "Mengembalikan nama tampilan (localized) item.", 3),
        new ApiSymbol("items.getMaxStackSize", "items.getMaxStackSize(itemSpec: string) -> integer", "Mengembalikan max stack size item.", 3),
        new ApiSymbol("items.setMaxStackSize", "items.setMaxStackSize(itemSpec: string, size: 1..64)", "Mengubah max stack size item (revertable saat reload).", 3),
        new ApiSymbol("items.getAll", "items.getAll(modid?: string) -> string[]", "Mengembalikan semua ID item (opsional filter modid).", 3),

        // events
        new ApiSymbol("events", "events", "Dispatcher event Forge ke callback Lua.", 9),
        new ApiSymbol("events.on", "events.on(eventName: string, callback: fun(ctx: table))", "Mendaftarkan listener event (block_break, right_click_block, player_join, entity_death).", 3),

        // tooltips
        new ApiSymbol("tooltips", "tooltips", "Modifikasi tooltip item (khusus client/).", 9),
        new ApiSymbol("tooltips.add", "tooltips.add(itemSpec: string, text: string)", "Menambahkan baris tooltip (mendukung kode warna §).", 3),
        new ApiSymbol("tooltips.clear", "tooltips.clear(itemSpec: string)", "Menghapus semua baris tooltip kecuali nama item.", 3),

        // content
        new ApiSymbol("content", "content", "Registrasi item/block kustom (khusus preInit/).", 9),
        new ApiSymbol("content.item", "content.item(id: string, opts?: { stackSize, tab, rarity, glow, tooltip }) -> string", "Mendaftarkan item custom baru.", 3),
        new ApiSymbol("content.block", "content.block(id: string, opts?: { material, hardness, resistance, harvestTool, harvestLevel, light, tab }) -> string", "Mendaftarkan block + ItemBlock custom baru.", 3),

        // worldgen
        new ApiSymbol("worldgen", "worldgen", "Generator ore/block di chunk baru.", 9),
        new ApiSymbol("worldgen.addOre", "worldgen.addOre(id: string, blockSpec: string, opts?: { minY, maxY, size, chances, dimensions, replace })", "Menambahkan generasi vein ore/block baru.", 3)
    );

    private static final String[] EVENT_NAMES = {
        "block_break", "right_click_block", "player_join", "entity_death"
    };

    private MoonScriptLspServer(int port) {
        this.port = port;
    }

    public static synchronized boolean start(int port) {
        if (instance != null && instance.running) {
            return false;
        }
        MoonScriptLspServer server = new MoonScriptLspServer(port);
        if (!server.openSocket()) {
            return false;
        }
        instance = server;
        server.startAcceptLoop();
        return true;
    }

    public static synchronized boolean stop() {
        if (instance == null || !instance.running) {
            return false;
        }
        instance.shutdown();
        instance = null;
        return true;
    }

    public static boolean isRunning() {
        return instance != null && instance.running;
    }

    public static int getActivePort() {
        return instance != null ? instance.port : DEFAULT_PORT;
    }

    private boolean openSocket() {
        try {
            serverSocket = new ServerSocket(port, 8, InetAddress.getByName("127.0.0.1"));
            running = true;
            ScriptLogger.info("[LSP] Listening on 127.0.0.1:%d (connect via: socat STDIO TCP:127.0.0.1:%d)", port, port);
            return true;
        } catch (IOException e) {
            ScriptLogger.error("[LSP] Failed to bind port %d: %s", port, e.getMessage());
            return false;
        }
    }

    private void startAcceptLoop() {
        acceptThread = new Thread(() -> {
            while (running) {
                try {
                    Socket client = serverSocket.accept();
                    ScriptLogger.info("[LSP] Client connected: %s", client.getRemoteSocketAddress());
                    Thread clientThread = new Thread(() -> handleClient(client), "MoonScript-LSP-Client");
                    clientThread.setDaemon(true);
                    clientThread.start();
                } catch (IOException e) {
                    if (running) {
                        ScriptLogger.warn("[LSP] Accept error: %s", e.getMessage());
                    }
                }
            }
        }, "MoonScript-LSP-Server");
        acceptThread.setDaemon(true);
        acceptThread.start();
    }

    private void shutdown() {
        running = false;
        try {
            if (serverSocket != null && !serverSocket.isClosed()) {
                serverSocket.close();
            }
        } catch (IOException ignored) {
        }
        ScriptLogger.info("[LSP] Server stopped.");
    }

    private void handleClient(Socket socket) {
        Map<String, String> documents = new HashMap<>();
        try (InputStream in = new BufferedInputStream(socket.getInputStream());
             OutputStream out = new BufferedOutputStream(socket.getOutputStream())) {

            while (running && !socket.isClosed()) {
                String jsonBody = readMessage(in);
                if (jsonBody == null) {
                    break;
                }

                JsonObject msg = PARSER.parse(jsonBody).getAsJsonObject();
                String method = msg.has("method") ? msg.get("method").getAsString() : "";
                JsonElement id = msg.get("id");

                switch (method) {
                    case "initialize":
                        sendResponse(out, id, buildInitializeResult());
                        break;
                    case "textDocument/didOpen":
                        handleDidOpen(msg, documents);
                        break;
                    case "textDocument/didChange":
                        handleDidChange(msg, documents);
                        break;
                    case "textDocument/didClose":
                        handleDidClose(msg, documents);
                        break;
                    case "textDocument/completion":
                        sendResponse(out, id, buildCompletionResult(msg, documents));
                        break;
                    case "textDocument/hover":
                        sendResponse(out, id, buildHoverResult(msg, documents));
                        break;
                    case "shutdown":
                        sendResponse(out, id, JsonNull.INSTANCE);
                        break;
                    case "exit":
                        return;
                    default:
                        if (id != null && !id.isJsonNull()) {
                            sendResponse(out, id, JsonNull.INSTANCE);
                        }
                        break;
                }
            }
        } catch (Exception e) {
            if (running) {
                ScriptLogger.warn("[LSP] Client session closed: %s", e.getMessage());
            }
        } finally {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    private JsonObject buildInitializeResult() {
        JsonObject caps = new JsonObject();
        JsonObject completion = new JsonObject();
        JsonArray triggers = new JsonArray();
        for (String t : new String[]{".", ":", "\"", "'", "@"}) {
            triggers.add(new JsonPrimitive(t));
        }
        completion.add("triggerCharacters", triggers);
        caps.add("completionProvider", completion);
        caps.addProperty("hoverProvider", true);
        caps.addProperty("textDocumentSync", 1); // Full sync

        JsonObject info = new JsonObject();
        info.addProperty("name", "MoonScript LSP");
        info.addProperty("version", MoonScriptMod.VERSION);

        JsonObject result = new JsonObject();
        result.add("capabilities", caps);
        result.add("serverInfo", info);
        return result;
    }

    private void handleDidOpen(JsonObject msg, Map<String, String> documents) {
        JsonObject doc = msg.getAsJsonObject("params").getAsJsonObject("textDocument");
        documents.put(doc.get("uri").getAsString(), doc.get("text").getAsString());
    }

    private void handleDidChange(JsonObject msg, Map<String, String> documents) {
        JsonObject params = msg.getAsJsonObject("params");
        String uri = params.getAsJsonObject("textDocument").get("uri").getAsString();
        JsonArray changes = params.getAsJsonArray("contentChanges");
        if (changes != null && changes.size() > 0) {
            JsonObject last = changes.get(changes.size() - 1).getAsJsonObject();
            if (last.has("text")) {
                documents.put(uri, last.get("text").getAsString());
            }
        }
    }

    private void handleDidClose(JsonObject msg, Map<String, String> documents) {
        String uri = msg.getAsJsonObject("params").getAsJsonObject("textDocument").get("uri").getAsString();
        documents.remove(uri);
    }

    private JsonObject buildCompletionResult(JsonObject msg, Map<String, String> documents) {
        String linePrefix = getLinePrefix(msg, documents);
        boolean insideString = countQuotes(linePrefix) % 2 == 1;

        JsonArray items = new JsonArray();
        if (insideString) {
            if (linePrefix.contains("ore:")) {
                addOreCompletions(items);
            } else if (linePrefix.contains("potion:")) {
                addRegistryCompletions(items, ForgeRegistries.POTIONS.getKeys(), "potion:", "Potion ID", 300);
            } else if (linePrefix.contains("biome:")) {
                addRegistryCompletions(items, ForgeRegistries.BIOMES.getKeys(), "biome:", "Biome ID", 300);
            } else if (linePrefix.contains("enchant:")) {
                addRegistryCompletions(items, ForgeRegistries.ENCHANTMENTS.getKeys(), "enchant:", "Enchantment ID", 300);
            } else if (linePrefix.contains("entity:")) {
                addRegistryCompletions(items, ForgeRegistries.ENTITIES.getKeys(), "entity:", "Entity ID", 400);
            } else if (linePrefix.contains("fluid:")) {
                addFluidCompletions(items);
            } else if (linePrefix.contains("events.on(")) {
                for (String ev : EVENT_NAMES) {
                    items.add(makeItem(ev, 21, "MoonScript Event", null));
                }
            } else if (linePrefix.contains("recipes.remove(")) {
                addRegistryCompletions(items, ForgeRegistries.RECIPES.getKeys(), "", "Recipe ID", 500);
            } else if (linePrefix.contains("worldgen.addOre(")) {
                addRegistryCompletions(items, ForgeRegistries.BLOCKS.getKeys(), "", "Block ID", 500);
            } else if (linePrefix.contains("items.getAll(")) {
                addModIdCompletions(items);
            } else {
                addRegistryCompletions(items, ForgeRegistries.ITEMS.getKeys(), "", "Item ID", 600);
                addRegistryCompletions(items, ForgeRegistries.BLOCKS.getKeys(), "", "Block ID", 300);
            }
        } else {
            for (ApiSymbol sym : API_SYMBOLS) {
                items.add(makeItem(sym.label, sym.kind, sym.signature, sym.doc));
            }
        }

        JsonObject result = new JsonObject();
        result.addProperty("isIncomplete", insideString);
        result.add("items", items);
        return result;
    }

    private JsonElement buildHoverResult(JsonObject msg, Map<String, String> documents) {
        String word = getWordAtCursor(msg, documents);
        if (word.isEmpty()) {
            return JsonNull.INSTANCE;
        }
        for (ApiSymbol sym : API_SYMBOLS) {
            if (sym.label.equals(word)) {
                JsonObject contents = new JsonObject();
                contents.addProperty("kind", "markdown");
                contents.addProperty("value", "```lua\n" + sym.signature + "\n```\n" + sym.doc);

                JsonObject hover = new JsonObject();
                hover.add("contents", contents);
                return hover;
            }
        }
        return JsonNull.INSTANCE;
    }

    private void addRegistryCompletions(JsonArray out, Collection<ResourceLocation> keys,
                                        String prefix, String detail, int limit) {
        int count = 0;
        for (ResourceLocation id : keys) {
            out.add(makeItem(prefix + id.toString(), 12, detail, null));
            if (++count >= limit) break;
        }
    }

    private void addOreCompletions(JsonArray out) {
        for (String name : OreDictionary.getOreNames()) {
            out.add(makeItem("ore:" + name, 12, "OreDictionary", null));
        }
    }

    private void addFluidCompletions(JsonArray out) {
        for (String name : FluidRegistry.getRegisteredFluids().keySet()) {
            out.add(makeItem("fluid:" + name, 12, "Fluid ID", null));
        }
    }

    private void addModIdCompletions(JsonArray out) {
        for (ModContainer mod : Loader.instance().getActiveModList()) {
            out.add(makeItem(mod.getModId(), 9, "Mod: " + mod.getName(), null));
        }
    }

    private JsonObject makeItem(String label, int kind, String detail, String doc) {
        JsonObject item = new JsonObject();
        item.addProperty("label", label);
        item.addProperty("kind", kind);
        item.addProperty("detail", detail);
        if (doc != null && !doc.isEmpty()) {
            item.addProperty("documentation", doc);
        }
        return item;
    }

    private String getLine(JsonObject msg, Map<String, String> documents) {
        try {
            JsonObject params = msg.getAsJsonObject("params");
            String uri = params.getAsJsonObject("textDocument").get("uri").getAsString();
            int lineNum = params.getAsJsonObject("position").get("line").getAsInt();
            String text = documents.get(uri);
            if (text == null) return "";
            String[] lines = text.split("\n", -1);
            return (lineNum >= 0 && lineNum < lines.length) ? lines[lineNum] : "";
        } catch (Exception ignored) {
            return "";
        }
    }

    private String getLinePrefix(JsonObject msg, Map<String, String> documents) {
        try {
            String line = getLine(msg, documents);
            int charNum = msg.getAsJsonObject("params").getAsJsonObject("position").get("character").getAsInt();
            int end = Math.max(0, Math.min(charNum, line.length()));
            return line.substring(0, end);
        } catch (Exception ignored) {
            return "";
        }
    }

    private String getWordAtCursor(JsonObject msg, Map<String, String> documents) {
        try {
            String line = getLine(msg, documents);
            int col = msg.getAsJsonObject("params").getAsJsonObject("position").get("character").getAsInt();
            if (line.isEmpty()) return "";
            int idx = Math.max(0, Math.min(col, line.length() - 1));
            int start = idx;
            while (start > 0 && isSymbolChar(line.charAt(start - 1))) start--;
            int end = idx;
            while (end < line.length() && isSymbolChar(line.charAt(end))) end++;
            return line.substring(start, end);
        } catch (Exception ignored) {
            return "";
        }
    }

    private boolean isSymbolChar(char c) {
        return Character.isLetterOrDigit(c) || c == '_' || c == '.';
    }

    private int countQuotes(String s) {
        int count = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"' && (i == 0 || s.charAt(i - 1) != '\\')) {
                count++;
            }
        }
        return count;
    }

    private String readMessage(InputStream in) throws IOException {
        int contentLength = -1;
        String line;
        while ((line = readHeaderLine(in)) != null) {
            if (line.isEmpty()) {
                break;
            }
            if (line.toLowerCase(Locale.ROOT).startsWith("content-length:")) {
                contentLength = Integer.parseInt(line.substring("content-length:".length()).trim());
            }
        }
        if (contentLength <= 0) {
            return null;
        }
        byte[] buffer = new byte[contentLength];
        int offset = 0;
        while (offset < contentLength) {
            int read = in.read(buffer, offset, contentLength - offset);
            if (read == -1) return null;
            offset += read;
        }
        return new String(buffer, StandardCharsets.UTF_8);
    }

    private String readHeaderLine(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') {
                byte[] bytes = buf.toByteArray();
                int len = bytes.length;
                if (len > 0 && bytes[len - 1] == '\r') {
                    len--;
                }
                return new String(bytes, 0, len, StandardCharsets.UTF_8);
            }
            buf.write(b);
        }
        return buf.size() == 0 ? null : new String(buf.toByteArray(), StandardCharsets.UTF_8);
    }

    private synchronized void sendResponse(OutputStream out, JsonElement id, JsonElement result) throws IOException {
        JsonObject resp = new JsonObject();
        resp.addProperty("jsonrpc", "2.0");
        resp.add("id", id == null ? JsonNull.INSTANCE : id);
        resp.add("result", result == null ? JsonNull.INSTANCE : result);

        byte[] body = GSON.toJson(resp).getBytes(StandardCharsets.UTF_8);
        String header = "Content-Length: " + body.length + "\r\n\r\n";
        out.write(header.getBytes(StandardCharsets.US_ASCII));
        out.write(body);
        out.flush();
    }
}
