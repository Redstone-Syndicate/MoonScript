package com.moonscript.client;

import com.moonscript.core.ScriptLogger;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.FolderResourcePack;
import net.minecraft.client.resources.IResourcePack;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

@SideOnly(Side.CLIENT)
public final class MoonScriptResourcePack extends FolderResourcePack {
    private final String packName;

    public MoonScriptResourcePack(Path rootDir, String packName) {
        super(rootDir.toFile());
        this.packName = packName;
    }

    @Override
    public String getPackName() {
        return packName;
    }

    public static void install(Path scriptsRoot, String packName, String defaultNamespace) {
        if (FMLCommonHandler.instance().getSide() != Side.CLIENT) {
            return;
        }
        try {
            ensureAssetFolders(scriptsRoot, packName, defaultNamespace);

            Minecraft mc = Minecraft.getMinecraft();
            Field field = findDefaultResourcePacksField();
            if (field == null) {
                ScriptLogger.warn("[ResourcePack] Could not find defaultResourcePacks field.");
                return;
            }
            field.setAccessible(true);

            @SuppressWarnings("unchecked")
            List<IResourcePack> packs = (List<IResourcePack>) field.get(mc);
            packs.add(new MoonScriptResourcePack(scriptsRoot, packName));

            ScriptLogger.info("[ResourcePack] Registered '%s' from %s", packName, scriptsRoot);
        } catch (Throwable t) {
            ScriptLogger.error("[ResourcePack] Failed to register resource pack: %s", t.getMessage());
        }
    }

    private static void ensureAssetFolders(Path root, String packName, String namespace) throws IOException {
        Path assets = root.resolve("assets").resolve(namespace);
        Files.createDirectories(assets.resolve("textures").resolve("items"));
        Files.createDirectories(assets.resolve("textures").resolve("blocks"));
        Files.createDirectories(assets.resolve("models").resolve("item"));
        Files.createDirectories(assets.resolve("models").resolve("block"));
        Files.createDirectories(assets.resolve("blockstates"));
        Files.createDirectories(assets.resolve("lang"));

        Path mcmeta = root.resolve("pack.mcmeta");
        if (!Files.exists(mcmeta)) {
            String json = "{\n"
                + "  \"pack\": {\n"
                + "    \"pack_format\": 3,\n"
                + "    \"description\": \"" + packName.replace("\"", "\\\"") + "\"\n"
                + "  }\n"
                + "}\n";
            Files.write(mcmeta, json.getBytes(StandardCharsets.UTF_8));
        }
    }

    private static Field findDefaultResourcePacksField() {
        for (String name : new String[]{"defaultResourcePacks", "field_110449_ao"}) {
            try {
                return Minecraft.class.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
            }
        }
        return null;
    }
}
