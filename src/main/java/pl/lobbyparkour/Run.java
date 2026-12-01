package pl.lobbyparkour;

import org.bukkit.Location;

import java.util.UUID;

/** Stan jednego biegu gracza (tylko glowny watek). */
public final class Run {
    final UUID uuid;
    long startNanos = System.nanoTime();
    int reached = 0;
    Location checkpointLocation;
    boolean previousAllowFlight;
    long lastItemUse;
    long lastWarn;

    Run(UUID uuid, Location startLocation) {
        this.uuid = uuid;
        this.checkpointLocation = startLocation;
    }

    public int reached() {
        return reached;
    }

    public long elapsedMs() {
        return (System.nanoTime() - startNanos) / 1_000_000L;
    }
}
