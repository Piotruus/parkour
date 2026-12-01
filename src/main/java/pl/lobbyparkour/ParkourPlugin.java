package pl.lobbyparkour;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class ParkourPlugin extends JavaPlugin {
    private Database database;
    private PeriodManager periods;
    private Leaderboard leaderboard;
    private Course course;
    private RunManager runs;
    private InventoryStore inventories;
    private ParkourExpansion expansion;
    private BukkitTask refreshTask;
    private BukkitTask maintenanceTask;
    private final Map<UUID, Category> selected = new ConcurrentHashMap<>();

    @Override
    public void onEnable() {
        saveDefaultConfig();

        course = new Course(this);
        course.load();

        database = new Database(getLogger());
        try {
            database.open(new File(getDataFolder(), "parkour.db"));
        } catch (Exception ex) {
            getLogger().severe("Nie można otworzyć bazy danych SQLite: " + ex.getMessage());
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        periods = new PeriodManager(this);
        try {
            periods.load();
        } catch (Exception ex) {
            getLogger().severe("Nie można wczytać danych sezonu: " + ex.getMessage());
            getServer().getPluginManager().disablePlugin(this);
            return;
        }

        leaderboard = new Leaderboard(this);
        inventories = new InventoryStore(this);
        runs = new RunManager(this);

        getServer().getPluginManager().registerEvents(new ParkourListener(this), this);

        PluginCommand cmd = getCommand("parkour");
        if (cmd != null) {
            ParkourCommand handler = new ParkourCommand(this);
            cmd.setExecutor(handler);
            cmd.setTabCompleter(handler);
        }

        if (Bukkit.getPluginManager().getPlugin("PlaceholderAPI") != null) {
            expansion = new ParkourExpansion(this);
            expansion.register();
            getLogger().info("Zarejestrowano placeholdery PlaceholderAPI (%parkour_...%).");
        } else {
            getLogger().warning("Brak PlaceholderAPI - placeholdery topki nie będą działać.");
        }

        long refreshTicks = Math.max(1, getConfig().getLong("settings.refresh-seconds", 5)) * 20L;
        refreshTask = getServer().getScheduler().runTaskTimer(this, () -> leaderboard.refresh(), 20L, refreshTicks);
        maintenanceTask = getServer().getScheduler().runTaskTimer(this,
                () -> database.execute(periods::maintenance), 200L, 400L);
        leaderboard.refresh();
    }

    @Override
    public void onDisable() {
        if (refreshTask != null) refreshTask.cancel();
        if (maintenanceTask != null) maintenanceTask.cancel();
        if (runs != null) runs.shutdown();
        if (expansion != null) expansion.unregister();
        if (database != null) database.close();
    }

    public void reloadAll() {
        reloadConfig();
        course.load();
        periods.reloadConfig();
        runs.reload();
        leaderboard.refresh();
    }

    // ---------- dostep do modulow ----------

    public Database database() { return database; }
    public PeriodManager periods() { return periods; }
    public Leaderboard leaderboard() { return leaderboard; }
    public Course course() { return course; }
    public RunManager runs() { return runs; }
    public InventoryStore inventories() { return inventories; }

    // ---------- zakladki topki (per gracz) ----------

    public Category selected(UUID id) {
        Category def = Category.parse(getConfig().getString("settings.default-category", "seasonal"));
        if (def == null) def = Category.SEASONAL;
        if (id == null) return def;
        return selected.getOrDefault(id, def);
    }

    public void select(UUID id, Category c) {
        selected.put(id, c);
    }

    public void forgetSelection(UUID id) {
        selected.remove(id);
    }

    // ---------- formatowanie / wiadomosci ----------

    public String timeText(long ms) {
        return TimeUtil.time(ms, getConfig().getString("format.time", "{seconds}s {millis}ms"));
    }

    public String categoryName(Category c) {
        return getConfig().getString("categories." + c.key(), c.key());
    }

    public String resetText(Category c) {
        return TimeUtil.duration(periods.millisUntilReset(c),
                getConfig().getString("format.reset", "{days} dni, {hours} godz., {minutes} min."));
    }

    /** Zwraca wiadomosc z configu (z podstawionymi zmiennymi) lub null gdy pusta. */
    public String message(String key, String... kv) {
        String raw = getConfig().getString("messages." + key);
        if (raw == null) raw = "&cBrak wiadomości w config.yml: messages." + key;
        if (raw.isEmpty()) return null;
        raw = raw.replace("{prefix}", getConfig().getString("messages.prefix", ""));
        for (int i = 0; i + 1 < kv.length; i += 2) raw = raw.replace("{" + kv[i] + "}", kv[i + 1]);
        return raw;
    }

    public void send(CommandSender to, String key, String... kv) {
        String m = message(key, kv);
        if (m != null) to.sendMessage(Text.component(m));
    }

    /** Wykonuje komendy z konsoli (tylko glowny watek). */
    public void runCommands(List<String> commands, String player, int position, String category, long time) {
        for (String c : commands) {
            String cmd = c.replace("{player}", player)
                    .replace("{position}", String.valueOf(position))
                    .replace("{category}", category == null ? "" : category)
                    .replace("{time}", timeText(time));
            if (cmd.startsWith("/")) cmd = cmd.substring(1);
            Bukkit.dispatchCommand(Bukkit.getConsoleSender(), cmd);
        }
    }
}
