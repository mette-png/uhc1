package dk.pixelsmp.uhc;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.FoodLevelChangeEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;

public final class GameListener implements Listener {

    private final UHCPlugin plugin;
    private final GameManager game;

    public GameListener(UHCPlugin plugin, GameManager game) {
        this.plugin = plugin;
        this.game = game;
    }

    // ---------------- Join / quit ----------------

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        try {
            game.handleJoin(e.getPlayer());
        } catch (Throwable t) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "Fejl i join-håndtering", t);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        try {
            game.handleQuit(e.getPlayer());
        } catch (Throwable t) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "Fejl i quit-håndtering", t);
        }
    }

    // ---------------- Frys spillere under nedtællinger ----------------

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void onMove(PlayerMoveEvent e) {
        if (!game.getState().isFrozen()) return;
        if (!e.hasChangedPosition()) return; // kun hoved-rotation er tilladt

        PlayerData d = game.getData(e.getPlayer().getUniqueId());
        if (d == null || !d.isAlive()) return;

        Location from = e.getFrom();
        Location to = e.getTo();
        Location fixed = from.clone();
        fixed.setYaw(to.getYaw());
        fixed.setPitch(to.getPitch());
        e.setTo(fixed);
    }

    // ---------------- Skade og PvP ----------------

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        GameState s = game.getState();
        if (!s.isSafe()) return;

        e.setCancelled(true);

        // Hvis nogen falder i void i lobby/slutfase, så red dem tilbage
        if (e.getCause() == EntityDamageEvent.DamageCause.VOID && (s == GameState.WAITING || s == GameState.ENDING)) {
            Location loc = (s == GameState.WAITING) ? plugin.getLoc("lobby") : game.spectatorLocation();
            if (loc != null) {
                Bukkit.getScheduler().runTask(plugin, () -> p.teleport(loc));
            }
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void onPvp(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player victim)) return;

        Player attacker = null;
        Entity damager = e.getDamager();
        if (damager instanceof Player p) {
            attacker = p;
        } else if (damager instanceof Projectile proj && proj.getShooter() instanceof Player p) {
            attacker = p;
        }
        if (attacker == null) return;

        // PvP er slået fra (grace, nedtællinger, lobby, slutfase)
        if (!game.isPvpEnabled()) {
            e.setCancelled(true);
            return;
        }
        // Forberedt til teams: ingen friendly fire
        if (game.areTeammates(attacker.getUniqueId(), victim.getUniqueId())) {
            e.setCancelled(true);
        }
    }

    // ---------------- UHC-regler ----------------

    /** Ingen naturlig regeneration - kun gyldne æbler, potions osv. */
    @EventHandler(ignoreCancelled = true)
    public void onRegen(EntityRegainHealthEvent e) {
        if (!(e.getEntity() instanceof Player)) return;
        if (!game.getState().isRunning()) return;

        EntityRegainHealthEvent.RegainReason r = e.getRegainReason();
        if (r == EntityRegainHealthEvent.RegainReason.SATIATED
                || r == EntityRegainHealthEvent.RegainReason.REGEN) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onFood(FoodLevelChangeEvent e) {
        if (!(e.getEntity() instanceof Player)) return;
        if (game.getState().isSafe()) {
            e.setCancelled(true);
        }
    }

    // ---------------- Død og respawn ----------------

    @EventHandler(priority = EventPriority.NORMAL)
    public void onDeath(PlayerDeathEvent e) {
        try {
            Player victim = e.getEntity();
            if (!game.getState().isRunning()) return;
            PlayerData d = game.getData(victim.getUniqueId());
            if (d == null || !d.isAlive()) return;

            game.handleDeath(victim, victim.getKiller());
        } catch (Throwable t) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "Fejl i død-håndtering", t);
        }
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        try {
            Player p = e.getPlayer();
            GameState s = game.getState();
            PlayerData d = game.getData(p.getUniqueId());

            if (s == GameState.WAITING) {
                Location lobby = plugin.getLoc("lobby");
                if (lobby != null) e.setRespawnLocation(lobby);
                return;
            }

            if (d != null && !d.isAlive()) {
                Location loc = d.getDeathLocation();
                if (loc == null || loc.getWorld() == null
                        || loc.getY() < loc.getWorld().getMinHeight()) {
                    loc = game.spectatorLocation();
                }
                if (loc != null) e.setRespawnLocation(loc);
                Bukkit.getScheduler().runTask(plugin, () -> p.setGameMode(GameMode.SPECTATOR));
            }
        } catch (Throwable t) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "Fejl i respawn-håndtering", t);
        }
    }
}
