package pl.lobbyparkour;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * SQLite. Wszystkie zapytania wykonuja sie na JEDNYM watku (executor),
 * dzieki czemu nigdy nie blokujemy glownego watku serwera.
 * Metody SQL ponizej wolno wywolywac tylko z watku bazy (przez execute/async/call).
 */
public final class Database {
    @FunctionalInterface
    public interface SqlTask {
        void run() throws Exception;
    }

    private final Logger logger;
    private final ExecutorService executor;
    private Connection connection;

    public Database(Logger logger) {
        this.logger = logger;
        this.executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "LobbyParkour-DB");
            t.setDaemon(true);
            return t;
        });
    }

    public void open(File file) throws Exception {
        call(() -> {
            try {
                Class.forName("org.sqlite.JDBC");
            } catch (ClassNotFoundException ignored) {
            }
            connection = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
            try (Statement st = connection.createStatement()) {
                st.execute("PRAGMA journal_mode=WAL");
                st.execute("CREATE TABLE IF NOT EXISTS runs ("
                        + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                        + "uuid TEXT NOT NULL,"
                        + "time_ms INTEGER NOT NULL,"
                        + "finished_at INTEGER NOT NULL)");
                st.execute("CREATE INDEX IF NOT EXISTS idx_runs_uuid ON runs(uuid, finished_at)");
                st.execute("CREATE INDEX IF NOT EXISTS idx_runs_time ON runs(finished_at, time_ms)");
                st.execute("CREATE TABLE IF NOT EXISTS players (uuid TEXT PRIMARY KEY, name TEXT NOT NULL)");
                st.execute("CREATE TABLE IF NOT EXISTS meta (k TEXT PRIMARY KEY, v TEXT NOT NULL)");
            }
            return null;
        });
    }

    // ---------- wykonywanie na watku bazy ----------

    public <T> T call(Callable<T> task) throws Exception {
        return executor.submit(task).get();
    }

    public void execute(SqlTask task) {
        try {
            executor.execute(() -> {
                try {
                    task.run();
                } catch (Throwable t) {
                    logger.log(Level.SEVERE, "Błąd bazy danych", t);
                }
            });
        } catch (RejectedExecutionException ignored) {
            // plugin sie wylacza
        }
    }

    public <T> CompletableFuture<T> async(Callable<T> task) {
        CompletableFuture<T> future = new CompletableFuture<>();
        try {
            executor.execute(() -> {
                try {
                    future.complete(task.call());
                } catch (Throwable t) {
                    logger.log(Level.SEVERE, "Błąd bazy danych", t);
                    future.completeExceptionally(t);
                }
            });
        } catch (RejectedExecutionException ex) {
            future.completeExceptionally(ex);
        }
        return future;
    }

    public void close() {
        executor.shutdown();
        try {
            executor.awaitTermination(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        try {
            if (connection != null) connection.close();
        } catch (SQLException ignored) {
        }
    }

    // ---------- zapytania (tylko z watku bazy) ----------

    /** Najlepszy wynik KAZDEGO gracza w oknie [from, to), posortowane rosnaco (remis: kto pierwszy). */
    public List<RankEntry> ranking(long from, long to) throws SQLException {
        Map<String, String> names = new HashMap<>();
        try (PreparedStatement ps = connection.prepareStatement("SELECT uuid, name FROM players");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) names.put(rs.getString(1), rs.getString(2));
        }
        LinkedHashMap<String, RankEntry> best = new LinkedHashMap<>();
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT uuid, time_ms FROM runs WHERE finished_at >= ? AND finished_at < ? "
                        + "ORDER BY time_ms ASC, finished_at ASC")) {
            ps.setLong(1, from);
            ps.setLong(2, to);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String u = rs.getString(1);
                    if (best.containsKey(u)) continue;
                    UUID id;
                    try {
                        id = UUID.fromString(u);
                    } catch (IllegalArgumentException ex) {
                        continue;
                    }
                    best.put(u, new RankEntry(id, names.getOrDefault(u, "?"), rs.getLong(2)));
                }
            }
        }
        return new ArrayList<>(best.values());
    }

    public Long bestTime(UUID id, long from) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT MIN(time_ms) FROM runs WHERE uuid = ? AND finished_at >= ?")) {
            ps.setString(1, id.toString());
            ps.setLong(2, from);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    long v = rs.getLong(1);
                    if (!rs.wasNull()) return v;
                }
            }
        }
        return null;
    }

    /** Czy istnieje juz wynik gracza nie gorszy niz podany, mieszczacy sie w oknie. */
    public boolean dominated(UUID id, long timeMs, long from) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT 1 FROM runs WHERE uuid = ? AND finished_at >= ? AND time_ms <= ? LIMIT 1")) {
            ps.setString(1, id.toString());
            ps.setLong(2, from);
            ps.setLong(3, timeMs);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    public void insertRun(UUID id, long timeMs, long at) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO runs (uuid, time_ms, finished_at) VALUES (?, ?, ?)")) {
            ps.setString(1, id.toString());
            ps.setLong(2, timeMs);
            ps.setLong(3, at);
            ps.executeUpdate();
        }
    }

    public void setName(UUID id, String name) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO players (uuid, name) VALUES (?, ?) "
                        + "ON CONFLICT(uuid) DO UPDATE SET name = excluded.name")) {
            ps.setString(1, id.toString());
            ps.setString(2, name);
            ps.executeUpdate();
        }
    }

    public void updateNameIfPresent(UUID id, String name) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("UPDATE players SET name = ? WHERE uuid = ?")) {
            ps.setString(1, name);
            ps.setString(2, id.toString());
            ps.executeUpdate();
        }
    }

    public UUID uuidByName(String name) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "SELECT uuid FROM players WHERE name = ? COLLATE NOCASE LIMIT 1")) {
            ps.setString(1, name);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    try {
                        return UUID.fromString(rs.getString(1));
                    } catch (IllegalArgumentException ignored) {
                    }
                }
            }
        }
        return null;
    }

    public void deleteRuns(UUID id) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("DELETE FROM runs WHERE uuid = ?")) {
            ps.setString(1, id.toString());
            ps.executeUpdate();
        }
    }

    public void deleteBefore(long timestamp) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement("DELETE FROM runs WHERE finished_at < ?")) {
            ps.setLong(1, timestamp);
            ps.executeUpdate();
        }
    }

    public Map<String, String> loadMeta() throws SQLException {
        Map<String, String> map = new HashMap<>();
        try (PreparedStatement ps = connection.prepareStatement("SELECT k, v FROM meta");
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) map.put(rs.getString(1), rs.getString(2));
        }
        return map;
    }

    public void setMeta(String key, String value) throws SQLException {
        try (PreparedStatement ps = connection.prepareStatement(
                "INSERT INTO meta (k, v) VALUES (?, ?) ON CONFLICT(k) DO UPDATE SET v = excluded.v")) {
            ps.setString(1, key);
            ps.setString(2, value);
            ps.executeUpdate();
        }
    }
}
