package pl.lobbyparkour;

import org.bukkit.configuration.file.FileConfiguration;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.logging.Level;

/** Cache topek w pamieci (placeholdery czytaja stad, nigdy z bazy). */
public final class Leaderboard {
    public record FinishResult(Long previousBest, long best, boolean record, int position) {}

    private final ParkourPlugin plugin;
    private final Map<Category, Ranking> rankings = new ConcurrentHashMap<>();

    public Leaderboard(ParkourPlugin plugin) {
        this.plugin = plugin;
    }

    public Ranking get(Category c) {
        return rankings.getOrDefault(c, Ranking.EMPTY);
    }

    public void refresh() {
        plugin.database().execute(this::refreshInternal);
    }

    /** Tylko z watku bazy. */
    void refreshInternal() {
        Database db = plugin.database();
        PeriodManager periods = plugin.periods();
        for (Category c : Category.values()) {
            try {
                rankings.put(c, new Ranking(db.ranking(periods.start(c), Long.MAX_VALUE)));
            } catch (Exception ex) {
                plugin.getLogger().log(Level.SEVERE, "Nie udało się odświeżyć topki " + c.key(), ex);
            }
        }
    }

    /** Zapisuje wynik (async) i oddaje rezultat na glownym watku. */
    public void submit(UUID id, String name, long timeMs, Consumer<FinishResult> callback) {
        Database db = plugin.database();
        PeriodManager periods = plugin.periods();
        db.async(() -> {
            Long previous = db.bestTime(id, periods.start(Category.SEASONAL));
            db.setName(id, name);
            if (!db.dominated(id, timeMs, periods.latestStart())) {
                db.insertRun(id, timeMs, System.currentTimeMillis());
            }
            refreshInternal();
            boolean record = previous == null || timeMs < previous;
            long best = previous == null ? timeMs : Math.min(previous, timeMs);
            return new FinishResult(previous, best, record, get(Category.SEASONAL).positionOf(id));
        }).thenAccept(result -> {
            try {
                plugin.getServer().getScheduler().runTask(plugin, () -> callback.accept(result));
            } catch (Exception ignored) {
                // plugin wylaczony
            }
        });
    }

    /** Sformatowana (&-kody) linia topki. */
    public String line(Category c, int pos) {
        FileConfiguration cfg = plugin.getConfig();
        String color = cfg.getString("top.colors." + pos, cfg.getString("top.colors.default", "&f"));
        RankEntry e = get(c).get(pos);
        if (e == null) {
            return cfg.getString("top.empty-line", "{color}{position}. &f---")
                    .replace("{color}", color)
                    .replace("{position}", String.valueOf(pos));
        }
        return cfg.getString("top.line", "{color}{position}. &f{name} &f({time})")
                .replace("{color}", color)
                .replace("{position}", String.valueOf(pos))
                .replace("{name}", e.name())
                .replace("{time}", plugin.timeText(e.timeMs()));
    }
}
