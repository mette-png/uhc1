package dk.pixelsmp.uhc;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.plugin.java.JavaPlugin;

public final class UHCPlugin extends JavaPlugin {

    private GameManager game;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        game = new GameManager(this);

        getServer().getPluginManager().registerEvents(new GameListener(this, game), this);

        PluginCommand cmd = getCommand("uhc");
        if (cmd != null) {
            UHCCommand handler = new UHCCommand(this, game);
            cmd.setExecutor(handler);
            cmd.setTabCompleter(handler);
        } else {
            getLogger().severe("Kommandoen /uhc kunne ikke registreres - tjek plugin.yml");
        }

        // Spillere der allerede er online (fx efter /reload) bliver sat op som i lobbyen
        for (org.bukkit.entity.Player p : Bukkit.getOnlinePlayers()) {
            game.handleJoin(p);
        }

        getLogger().info("PixelUHC er aktiveret.");
    }

    @Override
    public void onDisable() {
        if (game != null) game.shutdown();
    }

    /**
     * Læser en lokation fra config.yml (lokationer.&lt;navn&gt;).
     * Returnerer null hvis den mangler, eller verdenen ikke findes.
     */
    public Location getLoc(String name) {
        ConfigurationSection s = getConfig().getConfigurationSection("lokationer." + name);
        if (s == null) return null;
        World w = Bukkit.getWorld(s.getString("world", "world"));
        if (w == null) return null;
        return new Location(w,
                s.getDouble("x", 0),
                s.getDouble("y", 0),
                s.getDouble("z", 0),
                (float) s.getDouble("yaw", 0),
                (float) s.getDouble("pitch", 0));
    }
}
