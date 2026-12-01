package pl.lobbyparkour;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/** Tor parkoura: start, meta, checkpointy, lobby. Zapis w locations.yml. */
public final class Course {
    private final ParkourPlugin plugin;
    private final File file;
    private Location start, end, lobby;
    private final List<Location> checkpoints = new ArrayList<>();
    private double radius;
    private final Set<Material> liquids = EnumSet.noneOf(Material.class);

    public Course(ParkourPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "locations.yml");
    }

    public void load() {
        start = end = lobby = null;
        checkpoints.clear();
        radius = plugin.getConfig().getDouble("detection.radius", 0.0);
        liquids.clear();
        for (String s : plugin.getConfig().getStringList("respawn.liquids")) {
            Material m = Material.matchMaterial(s);
            if (m != null) liquids.add(m);
        }
        if (!file.exists()) return;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(file);
        start = read(y, "start");
        end = read(y, "end");
        lobby = read(y, "lobby");
        List<?> list = y.getList("checkpoints");
        if (list != null) {
            for (Object o : list) {
                if (o instanceof Location l && l.getWorld() != null) checkpoints.add(l);
            }
        }
    }

    private Location read(YamlConfiguration y, String path) {
        try {
            Location l = y.getLocation(path);
            return l != null && l.getWorld() != null ? l : null;
        } catch (Exception e) {
            return null;
        }
    }

    public void save() {
        YamlConfiguration y = new YamlConfiguration();
        y.set("start", start);
        y.set("end", end);
        y.set("lobby", lobby);
        y.set("checkpoints", new ArrayList<>(checkpoints));
        try {
            y.save(file);
        } catch (IOException e) {
            plugin.getLogger().severe("Nie udało się zapisać locations.yml: " + e.getMessage());
        }
    }

    /** Wyrownuje lokalizacje do srodka bloku (zachowuje yaw/pitch). */
    public static Location snap(Location l) {
        return new Location(l.getWorld(), l.getBlockX() + 0.5, l.getBlockY(), l.getBlockZ() + 0.5, l.getYaw(), l.getPitch());
    }

    public Location start() { return start; }
    public Location end() { return end; }
    public Location lobby() { return lobby; }
    public List<Location> checkpoints() { return Collections.unmodifiableList(checkpoints); }

    public void setStart(Location l) { start = l; }
    public void setEnd(Location l) { end = l; }
    public void setLobby(Location l) { lobby = l; }
    public void addCheckpoint(Location l) { checkpoints.add(l); }
    public boolean removeCheckpoint(int number) {
        if (number < 1 || number > checkpoints.size()) return false;
        checkpoints.remove(number - 1);
        return true;
    }
    public void clearCheckpoints() { checkpoints.clear(); }

    public boolean isReady() {
        return start != null && end != null;
    }

    /** Czy pozycja gracza "wchodzi" w dany punkt trasy. */
    public boolean inside(Location pos, Location target) {
        if (pos.getWorld() == null || target.getWorld() == null || !pos.getWorld().equals(target.getWorld())) {
            return false;
        }
        if (radius <= 0) {
            return pos.getBlockX() == target.getBlockX()
                    && pos.getBlockY() == target.getBlockY()
                    && pos.getBlockZ() == target.getBlockZ();
        }
        double dx = pos.getX() - (target.getBlockX() + 0.5);
        double dz = pos.getZ() - (target.getBlockZ() + 0.5);
        double dy = pos.getY() - target.getBlockY();
        return dx * dx + dz * dz <= radius * radius && dy >= -0.5 && dy <= 1.5;
    }

    public double minY() {
        if (plugin.getConfig().isSet("respawn.min-y")) {
            return plugin.getConfig().getDouble("respawn.min-y");
        }
        double min = Double.MAX_VALUE;
        if (start != null) min = Math.min(min, start.getY());
        if (end != null) min = Math.min(min, end.getY());
        for (Location l : checkpoints) min = Math.min(min, l.getY());
        if (min == Double.MAX_VALUE) return Double.NEGATIVE_INFINITY;
        return min - plugin.getConfig().getDouble("respawn.fall-depth", 10);
    }

    /** Czy gracz spadl (za nisko albo w plynie z listy). */
    public boolean isFallen(Location pos) {
        if (pos.getY() < minY()) return true;
        return !liquids.isEmpty() && liquids.contains(pos.getBlock().getType());
    }
}
