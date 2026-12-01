package pl.lobbyparkour;

import org.bukkit.Bukkit;
import org.bukkit.configuration.ConfigurationSection;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Okna czasowe topek (sezon / dzien / tydzien / miesiac), resety i nagrody. */
public final class PeriodManager {
    private static final long DAY_MS = 86_400_000L;

    private final ParkourPlugin plugin;
    private volatile ZoneId zone = ZoneId.systemDefault();
    private volatile long seasonStart;
    private volatile long seasonEnd;
    private final Map<Category, Long> overrides = new ConcurrentHashMap<>();
    private final Map<Category, Long> tracked = new ConcurrentHashMap<>();

    public PeriodManager(ParkourPlugin plugin) {
        this.plugin = plugin;
    }

    public void reloadConfig() {
        try {
            zone = ZoneId.of(plugin.getConfig().getString("settings.timezone", "Europe/Warsaw"));
        } catch (Exception ex) {
            plugin.getLogger().warning("Nieprawidłowa strefa czasowa w config.yml, używam systemowej.");
            zone = ZoneId.systemDefault();
        }
    }

    private long seasonLengthMs() {
        return Math.max(1, plugin.getConfig().getLong("season.length-days", 30)) * DAY_MS;
    }

    /** Wczytuje stan z bazy (wywolywane przy starcie, blokuje - OK). */
    public void load() throws Exception {
        reloadConfig();
        Database db = plugin.database();
        Map<String, String> meta = db.call(db::loadMeta);
        long now = System.currentTimeMillis();
        seasonStart = parse(meta.get("season_start"), -1);
        seasonEnd = parse(meta.get("season_end"), -1);
        if (seasonStart < 0 || seasonEnd <= 0) {
            seasonStart = now;
            seasonEnd = now + seasonLengthMs();
            saveMeta("season_start", String.valueOf(seasonStart));
            saveMeta("season_end", String.valueOf(seasonEnd));
        }
        for (Category c : Category.values()) {
            if (c == Category.SEASONAL) continue;
            long o = parse(meta.get("override_" + c.key()), 0);
            if (o > 0) overrides.put(c, o);
            long t = parse(meta.get("tracked_" + c.key()), -1);
            if (t > 0) tracked.put(c, t);
        }
    }

    private static long parse(String s, long def) {
        if (s == null) return def;
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private void saveMeta(String key, String value) {
        plugin.database().execute(() -> plugin.database().setMeta(key, value));
    }

    // ---------- okna czasowe ----------

    private long naturalStart(Category c, long now) {
        ZonedDateTime z = Instant.ofEpochMilli(now).atZone(zone);
        LocalDate d = z.toLocalDate();
        return switch (c) {
            case DAILY -> d.atStartOfDay(zone).toInstant().toEpochMilli();
            case WEEKLY -> d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                    .atStartOfDay(zone).toInstant().toEpochMilli();
            case MONTHLY -> d.withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli();
            case SEASONAL -> seasonStart;
        };
    }

    private long naturalNext(Category c, long now) {
        ZonedDateTime z = Instant.ofEpochMilli(now).atZone(zone);
        LocalDate d = z.toLocalDate();
        return switch (c) {
            case DAILY -> d.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
            case WEEKLY -> d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY)).plusWeeks(1)
                    .atStartOfDay(zone).toInstant().toEpochMilli();
            case MONTHLY -> d.withDayOfMonth(1).plusMonths(1).atStartOfDay(zone).toInstant().toEpochMilli();
            case SEASONAL -> seasonEnd;
        };
    }

    /** Poczatek aktualnego okna topki (z uwzglednieniem recznych resetow). */
    public long start(Category c) {
        if (c == Category.SEASONAL) return seasonStart;
        return Math.max(naturalStart(c, System.currentTimeMillis()), overrides.getOrDefault(c, 0L));
    }

    public long latestStart() {
        long max = 0;
        for (Category c : Category.values()) max = Math.max(max, start(c));
        return max;
    }

    public long millisUntilReset(Category c) {
        long now = System.currentTimeMillis();
        return Math.max(0, naturalNext(c, now) - now);
    }

    // ---------- reczne zmiany ----------

    public void reset(Category c) {
        long now = System.currentTimeMillis();
        if (c == Category.SEASONAL) {
            seasonStart = now;
            seasonEnd = now + seasonLengthMs();
            saveMeta("season_start", String.valueOf(seasonStart));
            saveMeta("season_end", String.valueOf(seasonEnd));
        } else {
            overrides.put(c, now);
            saveMeta("override_" + c.key(), String.valueOf(now));
        }
    }

    public void resetAll() {
        for (Category c : Category.values()) reset(c);
    }

    public void setSeasonDays(int days) {
        seasonEnd = System.currentTimeMillis() + days * DAY_MS;
        saveMeta("season_end", String.valueOf(seasonEnd));
    }

    // ---------- konserwacja (watek bazy): rollover sezonu, nagrody, czyszczenie ----------

    public void maintenance() throws Exception {
        Database db = plugin.database();
        long now = System.currentTimeMillis();

        if (now >= seasonEnd) {
            List<RankEntry> ranking = db.ranking(seasonStart, seasonEnd);
            long len = seasonLengthMs();
            long ns = seasonEnd;
            long ne = ns + len;
            while (ne <= now) {
                ns = ne;
                ne += len;
            }
            seasonStart = ns;
            seasonEnd = ne;
            db.setMeta("season_start", String.valueOf(seasonStart));
            db.setMeta("season_end", String.valueOf(seasonEnd));
            scheduleRewards(Category.SEASONAL, ranking);
        }

        for (Category c : Category.values()) {
            if (c == Category.SEASONAL) continue;
            long cur = naturalStart(c, now);
            Long prev = tracked.get(c);
            if (prev == null) {
                tracked.put(c, cur);
                db.setMeta("tracked_" + c.key(), String.valueOf(cur));
                continue;
            }
            if (cur > prev) {
                long from = Math.max(prev, overrides.getOrDefault(c, 0L));
                if (from < cur) scheduleRewards(c, db.ranking(from, cur));
                tracked.put(c, cur);
                db.setMeta("tracked_" + c.key(), String.valueOf(cur));
            }
        }

        // Zostawiamy dane na tyle dlugo, by dalo sie nagrodzic poprzedni miesiac.
        db.deleteBefore(Math.min(seasonStart, now - 70L * DAY_MS));
        plugin.leaderboard().refreshInternal();
    }

    private void scheduleRewards(Category c, List<RankEntry> ranking) {
        if (ranking.isEmpty()) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            ConfigurationSection sec = plugin.getConfig().getConfigurationSection("rewards.top." + c.key());
            if (sec == null) return;
            for (String key : sec.getKeys(false)) {
                int pos;
                try {
                    pos = Integer.parseInt(key);
                } catch (NumberFormatException ex) {
                    continue;
                }
                if (pos < 1 || pos > ranking.size()) continue;
                RankEntry e = ranking.get(pos - 1);
                plugin.runCommands(sec.getStringList(key), e.name(), pos, plugin.categoryName(c), e.timeMs());
            }
        });
    }
}
