package dk.pixelsmp.uhc;

import org.bukkit.Location;

import java.util.UUID;

public final class PlayerData {

    private final UUID uuid;
    private final String name;
    private boolean alive = true;
    private int kills = 0;
    private boolean inArena = false;
    /** null = solo. Forberedt til teams. */
    private Integer teamId = null;
    private Location deathLocation;

    public PlayerData(UUID uuid, String name) {
        this.uuid = uuid;
        this.name = name;
    }

    public UUID getUuid() { return uuid; }
    public String getName() { return name; }
    public boolean isAlive() { return alive; }
    public void setAlive(boolean alive) { this.alive = alive; }
    public int getKills() { return kills; }
    public void addKill() { this.kills++; }
    public boolean isInArena() { return inArena; }
    public void setInArena(boolean inArena) { this.inArena = inArena; }
    public Integer getTeamId() { return teamId; }
    public void setTeamId(Integer teamId) { this.teamId = teamId; }
    public Location getDeathLocation() { return deathLocation; }
    public void setDeathLocation(Location deathLocation) { this.deathLocation = deathLocation; }
}
