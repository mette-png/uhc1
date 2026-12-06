package dk.pixelsmp.uhc;

public enum GameState {
    WAITING,
    STARTING,
    GRACE,
    ACTIVE,
    DEATHMATCH_COUNTDOWN,
    DEATHMATCH,
    ENDING;

    /** Spillet er i gang (spillere kan dø og blive elimineret). */
    public boolean isRunning() {
        return this == GRACE || this == ACTIVE || this == DEATHMATCH_COUNTDOWN || this == DEATHMATCH;
    }

    /** Spillere må ikke bevæge sig. */
    public boolean isFrozen() {
        return this == STARTING || this == DEATHMATCH_COUNTDOWN;
    }

    /** Spillere tager ingen skade. */
    public boolean isSafe() {
        return this == WAITING || this == STARTING || this == DEATHMATCH_COUNTDOWN || this == ENDING;
    }
}
