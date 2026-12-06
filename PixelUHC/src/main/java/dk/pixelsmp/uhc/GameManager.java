package dk.pixelsmp.uhc;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Hele spillets logik. Alt kører på main-tråden, styret af ÉN gentagende
 * timer (tick() hvert sekund), så der ikke kan opstå flere konkurrerende timere.
 */
public final class GameManager {

    private final UHCPlugin plugin;
    private final ScoreboardHandler scoreboards;
    private final Map<UUID, PlayerData> players = new HashMap<>();
    private final Map<UUID, Long> disconnected = new HashMap<>();

    private GameState state = GameState.WAITING;
    private boolean pvpEnabled = false;

    /** Bruges til STARTING, DEATHMATCH_COUNTDOWN og ENDING. */
    private int remaining = 0;
    private int graceRemaining = 0;
    private int deathmatchRemaining = 0;

    private BukkitTask ticker;

    public GameManager(UHCPlugin plugin) {
        this.plugin = plugin;
        this.scoreboards = new ScoreboardHandler(plugin);
        setPvp(false);
        this.ticker = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 20L);
    }

    // ------------------------------------------------------------------
    // Getters
    // ------------------------------------------------------------------

    public GameState getState() { return state; }
    public boolean isPvpEnabled() { return pvpEnabled; }
    public PlayerData getData(UUID id) { return players.get(id); }
    public ScoreboardHandler getScoreboards() { return scoreboards; }

    public int getAliveCount() {
        int c = 0;
        for (PlayerData d : players.values()) if (d.isAlive()) c++;
        return c;
    }

    /** Forberedt til teams: i solo er ingen holdkammerater. */
    public boolean areTeammates(UUID a, UUID b) {
        PlayerData da = players.get(a);
        PlayerData db = players.get(b);
        if (da == null || db == null) return false;
        if (da.getTeamId() == null || db.getTeamId() == null) return false;
        return da.getTeamId().equals(db.getTeamId());
    }

    /** Forberedt til teams: i solo er listen tom. */
    public List<String> getTeammateNames(UUID id) {
        return Collections.emptyList();
    }

    // ------------------------------------------------------------------
    // Start / stop
    // ------------------------------------------------------------------

    /** Returnerer en fejlbesked, eller null hvis spillet startede. */
    public String start() {
        if (state != GameState.WAITING) return "Der er allerede et spil i gang.";

        Location start = plugin.getLoc("start");
        Location dm = plugin.getLoc("deathmatch");
        if (start == null) return "Lokationen 'start' er ugyldig. Tjek config.yml (findes verdenen?).";
        if (dm == null) return "Lokationen 'deathmatch' er ugyldig. Tjek config.yml (findes verdenen?).";

        FileConfiguration cfg = plugin.getConfig();
        int min = cfg.getInt("min-spillere", 2);
        if (Bukkit.getOnlinePlayers().size() < min) {
            return "Der skal mindst være " + min + " spillere online for at starte.";
        }

        players.clear();
        disconnected.clear();

        for (Player p : Bukkit.getOnlinePlayers()) {
            PlayerData d = new PlayerData(p.getUniqueId(), p.getName());
            players.put(p.getUniqueId(), d);
            resetPlayer(p, GameMode.SURVIVAL);
            p.teleport(start);
        }

        state = GameState.STARTING;
        remaining = Math.max(1, cfg.getInt("tider.start-nedtaelling", 10));
        setPvp(false);
        broadcast("Spillet starter om " + remaining + " sekunder!");
        return null;
    }

    /** Afbryder spillet og sender alle til lobbyen. */
    public void stop() {
        resetToLobby();
    }

    private void resetToLobby() {
        state = GameState.WAITING;
        setPvp(false);
        players.clear();
        disconnected.clear();
        remaining = 0;
        graceRemaining = 0;
        deathmatchRemaining = 0;

        GameMode gm = lobbyGameMode();
        Location lobby = plugin.getLoc("lobby");
        for (Player p : Bukkit.getOnlinePlayers()) {
            try {
                resetPlayer(p, gm);
                if (lobby != null) p.teleport(lobby);
            } catch (Exception ex) {
                plugin.getLogger().warning("Kunne ikke nulstille " + p.getName() + ": " + ex.getMessage());
            }
        }
    }

    public void shutdown() {
        if (ticker != null) ticker.cancel();
        scoreboards.clearAll();
    }

    // ------------------------------------------------------------------
    // Hovedløkke (hvert sekund)
    // ------------------------------------------------------------------

    private void tick() {
        try {
            switch (state) {
                case STARTING -> tickStarting();
                case GRACE -> tickGrace();
                case ACTIVE -> tickActive();
                case DEATHMATCH_COUNTDOWN -> tickDeathmatchCountdown();
                case ENDING -> tickEnding();
                default -> { }
            }
        } catch (Throwable t) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "Fejl i spil-timeren (state=" + state + ")", t);
        }

        try {
            checkDisconnects();
        } catch (Throwable t) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "Fejl i frakoblings-tjek", t);
        }

        updateScoreboards();
    }

    private void tickStarting() {
        if (remaining <= 0) {
            beginGrace();
            return;
        }
        countdownTitle(remaining, "Gør dig klar!");
        remaining--;
    }

    private void beginGrace() {
        FileConfiguration cfg = plugin.getConfig();
        graceRemaining = Math.max(1, cfg.getInt("tider.grace-periode", 600));
        deathmatchRemaining = graceRemaining + Math.max(1, cfg.getInt("tider.til-deathmatch-efter-grace", 1200));
        state = GameState.GRACE;
        setPvp(false);

        titleAll(Component.text("START!", NamedTextColor.GREEN, TextDecoration.BOLD),
                Component.text("Grace-periode: " + fmt(graceRemaining), NamedTextColor.YELLOW));
        soundAll(Sound.ENTITY_PLAYER_LEVELUP, 1f, 1f);
        broadcast("Spillet er startet! PvP er slået fra i " + fmt(graceRemaining) + ".");
    }

    private void tickGrace() {
        graceRemaining--;
        deathmatchRemaining--;

        if (graceRemaining <= 0) {
            state = GameState.ACTIVE;
            setPvp(true);
            titleAll(Component.text("PvP er TIL!", NamedTextColor.RED, TextDecoration.BOLD),
                    Component.text("Grace-perioden er slut", NamedTextColor.GRAY));
            soundAll(Sound.ENTITY_ENDER_DRAGON_GROWL, 0.6f, 1f);
            broadcast("Grace-perioden er slut! PvP er nu slået TIL.");
            return;
        }
        if (graceRemaining == 60 || graceRemaining == 30 || graceRemaining == 10 || graceRemaining <= 5) {
            broadcast("PvP aktiveres om " + fmt(graceRemaining) + ".");
        }
    }

    private void tickActive() {
        deathmatchRemaining--;
        if (deathmatchRemaining <= 0) {
            beginDeathmatchCountdown();
            return;
        }
        int r = deathmatchRemaining;
        if (r == 300 || r == 60 || r == 30 || r == 10 || r <= 5) {
            broadcast("Deathmatch starter om " + fmt(r) + ".");
        }
    }

    private void beginDeathmatchCountdown() {
        Location dm = plugin.getLoc("deathmatch");
        state = GameState.DEATHMATCH_COUNTDOWN;
        remaining = Math.max(1, plugin.getConfig().getInt("tider.deathmatch-nedtaelling", 10));
        setPvp(false);
        broadcast("DEATHMATCH! Alle teleporteres til arenaen.");

        if (dm == null) {
            plugin.getLogger().severe("Deathmatch-lokationen er ugyldig! Spillere blev ikke teleporteret.");
            return;
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            PlayerData d = players.get(p.getUniqueId());
            try {
                p.teleport(dm);
                if (d != null && d.isAlive()) d.setInArena(true);
            } catch (Exception ex) {
                plugin.getLogger().warning("Kunne ikke teleportere " + p.getName() + ": " + ex.getMessage());
            }
        }
    }

    private void tickDeathmatchCountdown() {
        if (remaining <= 0) {
            state = GameState.DEATHMATCH;
            setPvp(true);
            titleAll(Component.text("KÆMP!", NamedTextColor.RED, TextDecoration.BOLD),
                    Component.text("Sidste mand i live vinder", NamedTextColor.GRAY));
            soundAll(Sound.ENTITY_ENDER_DRAGON_GROWL, 1f, 1f);
            checkWin();
            return;
        }
        countdownTitle(remaining, "Deathmatch");
        remaining--;
    }

    private void tickEnding() {
        remaining--;
        if (remaining <= 0) {
            resetToLobby();
        }
    }

    // ------------------------------------------------------------------
    // Eliminering og sejr
    // ------------------------------------------------------------------

    /** Kaldes fra listener når en deltager dør. */
    public void handleDeath(Player victim, Player killer) {
        PlayerData d = players.get(victim.getUniqueId());
        if (d == null || !d.isAlive()) return;

        d.setAlive(false);
        d.setDeathLocation(victim.getLocation());

        if (killer != null && !killer.getUniqueId().equals(victim.getUniqueId())) {
            PlayerData kd = players.get(killer.getUniqueId());
            if (kd != null) {
                kd.addKill();
                killer.sendMessage(msg("Du dræbte " + victim.getName() + "! (" + kd.getKills() + " kills)"));
            }
        }

        broadcast(victim.getName() + " er elimineret! " + getAliveCount() + " spillere tilbage.");

        // Vent til næste tick så death-eventet kan blive færdigt
        Bukkit.getScheduler().runTask(plugin, this::checkWin);
    }

    private void checkWin() {
        if (!state.isRunning()) return;

        PlayerData winner = null;
        int alive = 0;
        for (PlayerData d : players.values()) {
            if (d.isAlive()) {
                alive++;
                winner = d;
            }
        }
        if (alive > 1) return;

        state = GameState.ENDING;
        remaining = Math.max(1, plugin.getConfig().getInt("tider.slut-forsinkelse", 15));
        setPvp(false);

        if (alive == 0 || winner == null) {
            titleAll(Component.text("UAFGJORT", NamedTextColor.YELLOW, TextDecoration.BOLD),
                    Component.text("Ingen overlevede", NamedTextColor.GRAY));
            broadcast("Spillet endte uafgjort - ingen overlevede.");
        } else {
            titleAll(Component.text(winner.getName(), NamedTextColor.GOLD, TextDecoration.BOLD),
                    Component.text("har vundet med " + winner.getKills() + " kills!", NamedTextColor.YELLOW));
            broadcast(winner.getName() + " har vundet spillet med " + winner.getKills() + " kills!");
        }
        soundAll(Sound.ENTITY_PLAYER_LEVELUP, 1f, 1f);
    }

    private void checkDisconnects() {
        if (!state.isRunning() || disconnected.isEmpty()) return;

        long limit = plugin.getConfig().getInt("tider.genforbindelses-tid", 120) * 1000L;
        long now = System.currentTimeMillis();
        boolean changed = false;

        Iterator<Map.Entry<UUID, Long>> it = disconnected.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Long> e = it.next();
            if (now - e.getValue() >= limit) {
                it.remove();
                PlayerData d = players.get(e.getKey());
                if (d != null && d.isAlive()) {
                    d.setAlive(false);
                    broadcast(d.getName() + " er elimineret (afbrød forbindelsen). "
                            + getAliveCount() + " spillere tilbage.");
                    changed = true;
                }
            }
        }
        if (changed) checkWin();
    }

    // ------------------------------------------------------------------
    // Join / quit / respawn
    // ------------------------------------------------------------------

    public void handleJoin(Player p) {
        UUID id = p.getUniqueId();
        PlayerData d = players.get(id);

        if (state == GameState.WAITING) {
            resetPlayer(p, lobbyGameMode());
            Location lobby = plugin.getLoc("lobby");
            if (lobby != null && plugin.getConfig().getBoolean("lobby.teleport-ved-join", true)) {
                p.teleport(lobby);
            }
            return;
        }

        if (d != null && d.isAlive()) {
            disconnected.remove(id);
            p.setGameMode(GameMode.SURVIVAL);
            if (state == GameState.STARTING) {
                Location start = plugin.getLoc("start");
                if (start != null) p.teleport(start);
            } else if ((state == GameState.DEATHMATCH_COUNTDOWN || state == GameState.DEATHMATCH) && !d.isInArena()) {
                Location dm = plugin.getLoc("deathmatch");
                if (dm != null) {
                    p.teleport(dm);
                    d.setInArena(true);
                }
            }
            broadcast(p.getName() + " er tilbage i spillet.");
            return;
        }

        // Alle andre (døde deltagere og tilskuere) bliver spectators
        p.setGameMode(GameMode.SPECTATOR);
        Location loc = spectatorLocation();
        if (loc != null) p.teleport(loc);
        p.sendMessage(msg("Spillet er i gang. Du er tilskuer."));
    }

    public void handleQuit(Player p) {
        scoreboards.remove(p);
        UUID id = p.getUniqueId();
        PlayerData d = players.get(id);
        if (d == null || !d.isAlive()) return;

        if (state == GameState.STARTING) {
            players.remove(id);
            Bukkit.getScheduler().runTask(plugin, () -> {
                int min = plugin.getConfig().getInt("min-spillere", 2);
                if (state == GameState.STARTING && players.size() < min) {
                    broadcast("Start afbrudt - for få spillere.");
                    resetToLobby();
                }
            });
        } else if (state.isRunning()) {
            disconnected.put(id, System.currentTimeMillis());
            int sek = plugin.getConfig().getInt("tider.genforbindelses-tid", 120);
            broadcast(p.getName() + " forlod spillet og har " + sek + " sekunder til at vende tilbage.");
        }
    }

    /** Hvor døde spillere / tilskuere skal være. */
    public Location spectatorLocation() {
        Location loc;
        if (state == GameState.DEATHMATCH_COUNTDOWN || state == GameState.DEATHMATCH) {
            loc = plugin.getLoc("deathmatch");
        } else {
            loc = plugin.getLoc("start");
        }
        if (loc == null) loc = plugin.getLoc("lobby");
        return loc;
    }

    // ------------------------------------------------------------------
    // Scoreboard
    // ------------------------------------------------------------------

    private void updateScoreboards() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            try {
                scoreboards.update(p, buildLines(p));
            } catch (Throwable t) {
                plugin.getLogger().log(java.util.logging.Level.WARNING,
                        "Kunne ikke opdatere scoreboard for " + p.getName(), t);
            }
        }
    }

    private List<Component> buildLines(Player p) {
        List<Component> l = new ArrayList<>();
        PlayerData d = players.get(p.getUniqueId());

        l.add(Component.empty());

        // Forberedt til teams: vises kun når teams er aktiveret og spilleren har holdkammerater
        if (plugin.getConfig().getBoolean("teams.aktiveret", false)) {
            List<String> mates = getTeammateNames(p.getUniqueId());
            if (!mates.isEmpty()) {
                l.add(line("Hold: ", String.join(", ", mates), NamedTextColor.AQUA));
            }
        }

        l.add(line("Kills: ", String.valueOf(d != null ? d.getKills() : 0), NamedTextColor.WHITE));

        int tilbage = (state == GameState.WAITING) ? Bukkit.getOnlinePlayers().size() : getAliveCount();
        l.add(line("Spillere tilbage: ", String.valueOf(tilbage), NamedTextColor.WHITE));

        switch (state) {
            case WAITING -> l.add(Component.text("Venter på start...", NamedTextColor.YELLOW));
            case STARTING -> l.add(line("Starter om: ", Math.max(remaining, 0) + "s", NamedTextColor.YELLOW));
            case GRACE -> {
                l.add(line("Deathmatch om: ", fmt(Math.max(deathmatchRemaining, 0)), NamedTextColor.YELLOW));
                l.add(line("Grace slutter: ", fmt(Math.max(graceRemaining, 0)), NamedTextColor.GREEN));
            }
            case ACTIVE -> l.add(line("Deathmatch om: ", fmt(Math.max(deathmatchRemaining, 0)), NamedTextColor.YELLOW));
            case DEATHMATCH_COUNTDOWN -> l.add(line("Kampen starter: ", Math.max(remaining, 0) + "s", NamedTextColor.RED));
            case DEATHMATCH -> l.add(Component.text("DEATHMATCH!", NamedTextColor.RED, TextDecoration.BOLD));
            case ENDING -> l.add(Component.text("Spillet er slut", NamedTextColor.GOLD));
        }

        l.add(Component.empty());
        // Scoreboardet kan ikke ændre skriftstørrelse, så IP'en gøres dæmpet og kursiv
        l.add(Component.text(plugin.getConfig().getString("scoreboard.ip", "pixelsmp.dk"),
                NamedTextColor.DARK_GRAY, TextDecoration.ITALIC));
        return l;
    }

    private static Component line(String label, String value, NamedTextColor valueColor) {
        return Component.text(label, NamedTextColor.GRAY)
                .append(Component.text(value, valueColor));
    }

    // ------------------------------------------------------------------
    // Hjælpere
    // ------------------------------------------------------------------

    private void setPvp(boolean enabled) {
        pvpEnabled = enabled;
        for (World w : Bukkit.getWorlds()) {
            try {
                w.setPVP(enabled);
            } catch (Exception ex) {
                plugin.getLogger().warning("Kunne ikke sætte PvP i " + w.getName() + ": " + ex.getMessage());
            }
        }
    }

    private GameMode lobbyGameMode() {
        String s = plugin.getConfig().getString("lobby.gamemode", "ADVENTURE");
        try {
            return GameMode.valueOf(s.toUpperCase());
        } catch (IllegalArgumentException ex) {
            return GameMode.ADVENTURE;
        }
    }

    public void resetPlayer(Player p, GameMode gm) {
        try {
            p.closeInventory();
            p.getInventory().clear();
            p.setItemOnCursor(null);
            for (PotionEffect e : new ArrayList<>(p.getActivePotionEffects())) {
                p.removePotionEffect(e.getType());
            }
            p.setHealth(20.0);
            p.setFoodLevel(20);
            p.setSaturation(20f);
            p.setExhaustion(0f);
            p.setLevel(0);
            p.setExp(0f);
            p.setFireTicks(0);
            p.setFallDistance(0f);
            p.setGameMode(gm);
        } catch (Exception ex) {
            plugin.getLogger().warning("Fejl ved nulstilling af " + p.getName() + ": " + ex.getMessage());
        }
    }

    private void countdownTitle(int n, String sub) {
        NamedTextColor c = n <= 3 ? NamedTextColor.RED : NamedTextColor.YELLOW;
        titleAll(Component.text(String.valueOf(n), c, TextDecoration.BOLD),
                Component.text(sub, NamedTextColor.GRAY));
        soundAll(Sound.BLOCK_NOTE_BLOCK_PLING, 1f, n <= 3 ? 1.5f : 1f);
    }

    private void titleAll(Component title, Component subtitle) {
        Title t = Title.title(title, subtitle,
                Title.Times.times(Duration.ofMillis(0), Duration.ofMillis(900), Duration.ofMillis(100)));
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.showTitle(t);
        }
    }

    private void soundAll(Sound sound, float volume, float pitch) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            p.playSound(p.getLocation(), sound, volume, pitch);
        }
    }

    public static Component msg(String text) {
        return Component.text("UHC", NamedTextColor.GOLD, TextDecoration.BOLD)
                .append(Component.text(" » ", NamedTextColor.DARK_GRAY))
                .append(Component.text(text, NamedTextColor.GRAY));
    }

    private void broadcast(String text) {
        Bukkit.broadcast(msg(text));
    }

    private static String fmt(int totalSeconds) {
        int s = Math.max(totalSeconds, 0);
        return String.format("%02d:%02d", s / 60, s % 60);
    }
}
