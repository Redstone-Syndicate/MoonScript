package com.moonscript.command;

import com.moonscript.compat.JeiCompat;
import com.moonscript.lifecycle.ScriptManager;
import com.moonscript.lifecycle.ScriptPhase;
import com.moonscript.lsp.MoonScriptLspServer;
import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.TextFormatting;
import net.minecraftforge.fml.common.FMLCommonHandler;
import net.minecraftforge.fml.relauncher.Side;

import javax.annotation.Nullable;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public final class MoonScriptCommand extends CommandBase {
    private static final List<String> ALIASES = Collections.singletonList("ms");
    private static final List<String> SUBCOMMANDS = Arrays.asList("reload", "status", "lsp", "help");
    private static final List<String> LSP_SUBCOMMANDS = Arrays.asList("start", "stop", "status");

    private final ScriptManager scriptManager;

    public MoonScriptCommand(ScriptManager scriptManager) {
        this.scriptManager = scriptManager;
    }

    @Override
    public String getName() {
        return "moonscript";
    }

    @Override
    public List<String> getAliases() {
        return ALIASES;
    }

    @Override
    public String getUsage(ICommandSender sender) {
        return "/moonscript <reload|status|lsp <start|stop|status>|help>";
    }

    @Override
    public int getRequiredPermissionLevel() {
        return 2;
    }

    @Override
    public void execute(MinecraftServer server, ICommandSender sender, String[] args) throws CommandException {
        String sub = args.length == 0 ? "help" : args[0].toLowerCase();
        switch (sub) {
            case "reload":
                handleReload(sender);
                break;
            case "status":
                handleStatus(sender);
                break;
            case "lsp":
                handleLsp(sender, args);
                break;
            default:
                sender.sendMessage(new TextComponentString(
                    TextFormatting.AQUA + "[MoonScript] " + TextFormatting.WHITE
                        + "Usage: /ms reload | status | lsp <start|stop|status> | help"));
                break;
        }
    }

    private void handleReload(ICommandSender sender) {
        ScriptManager.ReloadResult postResult = scriptManager.reloadPhase(ScriptPhase.POST_INIT);
        ScriptManager.ReloadResult clientResult = null;
        if (FMLCommonHandler.instance().getSide() == Side.CLIENT) {
            clientResult = scriptManager.reloadPhase(ScriptPhase.CLIENT);
        }

        if (postResult.isSuccess() && (clientResult == null || clientResult.isSuccess())) {
            JeiCompat.requestReload();
            sender.sendMessage(new TextComponentString(
                TextFormatting.GREEN + "[MoonScript] Reloaded postInit ("
                    + postResult.getLoadedScripts() + " script, "
                    + postResult.getAppliedActions() + " action) in "
                    + postResult.getDurationMs() + " ms."));
        } else {
            sender.sendMessage(new TextComponentString(
                TextFormatting.RED + "[MoonScript] Reload finished with errors. Check logs/moonscript.log."));
            for (String err : postResult.getErrors()) {
                sender.sendMessage(new TextComponentString(TextFormatting.RED + " - " + err));
            }
            if (clientResult != null) {
                for (String err : clientResult.getErrors()) {
                    sender.sendMessage(new TextComponentString(TextFormatting.RED + " - " + err));
                }
            }
        }
    }

    private void handleStatus(ICommandSender sender) {
        sender.sendMessage(new TextComponentString(
            TextFormatting.AQUA + "[MoonScript] Active actions — "
                + "preInit: " + scriptManager.getActiveActionCount(ScriptPhase.PRE_INIT)
                + ", init: " + scriptManager.getActiveActionCount(ScriptPhase.INIT)
                + ", postInit: " + scriptManager.getActiveActionCount(ScriptPhase.POST_INIT)
                + ", client: " + scriptManager.getActiveActionCount(ScriptPhase.CLIENT)));
    }

    private void handleLsp(ICommandSender sender, String[] args) {
        String action = args.length >= 2 ? args[1].toLowerCase() : "status";
        switch (action) {
            case "start":
                int port = MoonScriptLspServer.DEFAULT_PORT;
                if (args.length >= 3) {
                    try {
                        port = Integer.parseInt(args[2]);
                    } catch (NumberFormatException e) {
                        sender.sendMessage(new TextComponentString(
                            TextFormatting.RED + "[MoonScript LSP] Port tidak valid: " + args[2]));
                        return;
                    }
                }
                if (MoonScriptLspServer.start(port)) {
                    sender.sendMessage(new TextComponentString(
                        TextFormatting.GREEN + "[MoonScript LSP] Aktif di 127.0.0.1:" + port
                            + " (client: socat STDIO TCP:127.0.0.1:" + port + ")"));
                } else {
                    sender.sendMessage(new TextComponentString(
                        TextFormatting.YELLOW + "[MoonScript LSP] Sudah berjalan atau port " + port + " terpakai."));
                }
                break;
            case "stop":
                if (MoonScriptLspServer.stop()) {
                    sender.sendMessage(new TextComponentString(
                        TextFormatting.YELLOW + "[MoonScript LSP] Server dihentikan."));
                } else {
                    sender.sendMessage(new TextComponentString(
                        TextFormatting.GRAY + "[MoonScript LSP] Tidak sedang berjalan."));
                }
                break;
            default:
                if (MoonScriptLspServer.isRunning()) {
                    int activePort = MoonScriptLspServer.getActivePort();
                    sender.sendMessage(new TextComponentString(
                        TextFormatting.GREEN + "[MoonScript LSP] Running on 127.0.0.1:" + activePort));
                } else {
                    sender.sendMessage(new TextComponentString(
                        TextFormatting.GRAY + "[MoonScript LSP] Stopped. Gunakan /ms lsp start [port]"));
                }
                break;
        }
    }

    @Override
    public List<String> getTabCompletions(MinecraftServer server, ICommandSender sender,
                                          String[] args, @Nullable BlockPos targetPos) {
        if (args.length == 1) {
            return getListOfStringsMatchingLastWord(args, SUBCOMMANDS);
        }
        if (args.length == 2 && "lsp".equalsIgnoreCase(args[0])) {
            return getListOfStringsMatchingLastWord(args, LSP_SUBCOMMANDS);
        }
        return Collections.emptyList();
    }
}
