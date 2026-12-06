package dk.pixelsmp.uhc;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;

import java.util.ArrayList;
import java.util.List;

public final class UHCCommand implements TabExecutor {

    private static final List<String> SUBS = List.of("start", "stop", "status", "reload");

    private final UHCPlugin plugin;
    private final GameManager game;

    public UHCCommand(UHCPlugin plugin, GameManager game) {
        this.plugin = plugin;
        this.game = game;
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (!sender.hasPermission("uhc.admin")) {
            sender.sendMessage(GameManager.msg("Du har ikke adgang til den kommando."));
            return true;
        }
        if (args.length == 0) {
            sender.sendMessage(GameManager.msg("Brug: /uhc <start|stop|status|reload>"));
            return true;
        }

        switch (args[0].toLowerCase()) {
            case "start" -> {
                String error = game.start();
                if (error != null) sender.sendMessage(GameManager.msg(error));
            }
            case "stop" -> {
                if (game.getState() == GameState.WAITING) {
                    sender.sendMessage(GameManager.msg("Der er intet spil i gang."));
                } else {
                    game.stop();
                    sender.sendMessage(GameManager.msg("Spillet blev stoppet."));
                }
            }
            case "status" -> {
                sender.sendMessage(GameManager.msg("Status: " + game.getState()
                        + " | Levende: " + game.getAliveCount()
                        + " | PvP: " + (game.isPvpEnabled() ? "til" : "fra")));
            }
            case "reload" -> {
                if (game.getState() != GameState.WAITING) {
                    sender.sendMessage(GameManager.msg("Config kan kun genindlæses mens der ikke er et spil i gang."));
                } else {
                    plugin.reloadConfig();
                    sender.sendMessage(GameManager.msg("Config genindlæst."));
                }
            }
            default -> sender.sendMessage(GameManager.msg("Ukendt kommando. Brug: /uhc <start|stop|status|reload>"));
        }
        return true;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1 && sender.hasPermission("uhc.admin")) {
            for (String s : SUBS) {
                if (s.startsWith(args[0].toLowerCase())) out.add(s);
            }
        }
        return out;
    }
}
