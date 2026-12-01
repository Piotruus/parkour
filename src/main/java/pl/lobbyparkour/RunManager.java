package pl.lobbyparkour;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Vector;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class RunManager {
    public enum ItemKind {
        CHECKPOINT("last-checkpoint", Material.MUSIC_DISC_13, 2),
        RESTART("restart", Material.ARROW, 4),
        FINISH("finish", Material.OAK_DOOR, 6);

        final String key;
        final Material defaultMaterial;
        final int defaultSlot;

        ItemKind(String key, Material defaultMaterial, int defaultSlot) {
            this.key = key;
            this.defaultMaterial = defaultMaterial;
            this.defaultSlot = defaultSlot;
        }

        static ItemKind fromKey(String key) {
            for (ItemKind k : values()) if (k.key.equals(key)) return k;
            return null;
        }
    }

    private final ParkourPlugin plugin;
    private final Map<UUID, Run> runs = new HashMap<>();
    private final Set<UUID> internalTeleports = new HashSet<>();
    private final NamespacedKey itemKey;
    private BukkitTask ticker;
    private String actionBarFormat;
    private String timeFormat;

    public RunManager(ParkourPlugin plugin) {
        this.plugin = plugin;
        this.itemKey = new NamespacedKey(plugin, "parkour_item");
        reload();
        this.ticker = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    public void reload() {
        actionBarFormat = plugin.getConfig().getString("format.action-bar",
                "&fCzas: &e{time} &f⌛ Punkt: &e{checkpoints}/{total}");
        timeFormat = plugin.getConfig().getString("format.time", "{seconds}s {millis}ms");
    }

    // ---------- dostep ----------

    public Run get(UUID id) {
        return runs.get(id);
    }

    public boolean isRunning(UUID id) {
        return runs.containsKey(id);
    }

    public Collection<Run> all() {
        return runs.values();
    }

    public boolean isInternalTeleport(UUID id) {
        return internalTeleports.contains(id);
    }

    // ---------- start ----------

    public void tryStart(Player p) {
        Course course = plugin.course();
        if (runs.containsKey(p.getUniqueId())) return;
        if (!course.isReady()) {
            plugin.send(p, "course-not-ready");
            return;
        }
        GameMode gm = p.getGameMode();
        if (gm == GameMode.CREATIVE || gm == GameMode.SPECTATOR) {
            plugin.send(p, "cannot-start-gamemode");
            return;
        }
        boolean disableFlight = plugin.getConfig().getBoolean("settings.disable-flight", true);
        if (!disableFlight && (p.isFlying() || p.isGliding())) return;

        try {
            plugin.inventories().save(p);
        } catch (IOException ex) {
            plugin.getLogger().severe("Nie można zapisać ekwipunku gracza " + p.getName() + ": " + ex.getMessage());
            plugin.send(p, "error");
            return;
        }

        Run run = new Run(p.getUniqueId(), course.start().clone());
        run.previousAllowFlight = p.getAllowFlight();
        runs.put(p.getUniqueId(), run);

        if (disableFlight) {
            p.setFlying(false);
            p.setAllowFlight(false);
        }
        p.getInventory().clear();
        giveItems(p);
        p.setFallDistance(0f);

        plugin.send(p, "run-started");
        play(p, "start");
    }

    // ---------- itemy ----------

    public ItemStack createItem(ItemKind kind) {
        ConfigurationSection s = plugin.getConfig().getConfigurationSection("items." + kind.key);
        Material material = kind.defaultMaterial;
        String name = "&a" + kind.key;
        List<String> lore = List.of();
        if (s != null) {
            Material m = Material.matchMaterial(s.getString("material", kind.defaultMaterial.name()));
            if (m != null && m.isItem()) material = m;
            name = s.getString("name", name);
            lore = s.getStringList("lore");
        }
        ItemStack item = new ItemStack(material);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Text.item(name));
        if (!lore.isEmpty()) {
            List<net.kyori.adventure.text.Component> lines = new ArrayList<>();
            for (String l : lore) lines.add(Text.item(l));
            meta.lore(lines);
        }
        meta.getPersistentDataContainer().set(itemKey, PersistentDataType.STRING, kind.key);
        item.setItemMeta(meta);
        return item;
    }

    private void giveItems(Player p) {
        for (ItemKind kind : ItemKind.values()) {
            int slot = plugin.getConfig().getInt("items." + kind.key + ".slot", kind.defaultSlot);
            if (slot < 0 || slot > 8) slot = kind.defaultSlot;
            p.getInventory().setItem(slot, createItem(kind));
        }
    }

    public ItemKind kindOf(ItemStack item) {
        if (item == null || !item.hasItemMeta()) return null;
        String v = item.getItemMeta().getPersistentDataContainer().get(itemKey, PersistentDataType.STRING);
        return v == null ? null : ItemKind.fromKey(v);
    }

    public void useItem(Player p, ItemKind kind) {
        Run run = runs.get(p.getUniqueId());
        if (run == null) return;
        long now = System.currentTimeMillis();
        if (now - run.lastItemUse < 400) return;
        run.lastItemUse = now;
        switch (kind) {
            case CHECKPOINT -> {
                teleportInternal(p, run.checkpointLocation);
                play(p, "fall");
            }
            case RESTART -> restart(p, run);
            case FINISH -> cancel(p, "run-cancelled", true);
        }
    }

    private void restart(Player p, Run run) {
        Location start = plugin.course().start();
        if (start == null) {
            cancel(p, "course-not-ready", false);
            return;
        }
        run.startNanos = System.nanoTime();
        run.reached = 0;
        run.checkpointLocation = start.clone();
        teleportInternal(p, run.checkpointLocation);
        plugin.send(p, "run-restarted");
        play(p, "start");
    }

    // ---------- checkpointy / meta / upadek ----------

    public void tryCheckpoint(Player p, Run run, int index) {
        List<Location> cps = plugin.course().checkpoints();
        if (index < run.reached) return;
        if (index == run.reached) {
            run.reached++;
            run.checkpointLocation = cps.get(index).clone();
            plugin.send(p, "checkpoint-reached", "current", String.valueOf(run.reached), "total", String.valueOf(cps.size()));
            play(p, "checkpoint");
            return;
        }
        if (warnReady(run)) plugin.send(p, "checkpoint-skipped");
    }

    public void tryFinish(Player p, Run run) {
        int total = plugin.course().checkpoints().size();
        if (run.reached < total) {
            if (warnReady(run)) {
                plugin.send(p, "finish-missing", "current", String.valueOf(run.reached), "total", String.valueOf(total));
            }
            return;
        }
        long time = run.elapsedMs();
        runs.remove(p.getUniqueId());
        restore(p, run);

        Location lobby = plugin.course().lobby();
        if (lobby != null && plugin.getConfig().getBoolean("settings.teleport-to-lobby-after-finish", true)) {
            teleportInternal(p, lobby);
        }
        play(p, "finish");

        long min = plugin.getConfig().getLong("settings.min-time-ms", 3000);
        if (time < min) {
            plugin.send(p, "finish-too-fast");
            return;
        }
        plugin.send(p, "finished", "time", plugin.timeText(time));
        plugin.runCommands(plugin.getConfig().getStringList("rewards.finish"), p.getName(), 0, "", time);

        plugin.leaderboard().submit(p.getUniqueId(), p.getName(), time, result -> {
            if (!p.isOnline()) return;
            if (result.record()) {
                plugin.send(p, "new-record", "previous",
                        result.previousBest() == null ? plugin.getConfig().getString("placeholders.no-time", "-")
                                : plugin.timeText(result.previousBest()),
                        "time", plugin.timeText(time));
                play(p, "record");
            } else {
                plugin.send(p, "not-record", "best", plugin.timeText(result.best()));
            }
            if (result.position() > 0) {
                plugin.send(p, "finished-position", "position", String.valueOf(result.position()));
            }
        });
    }

    public void respawn(Player p, Run run) {
        teleportInternal(p, run.checkpointLocation);
        plugin.send(p, "run-fell");
        play(p, "fall");
    }

    private boolean warnReady(Run run) {
        long now = System.currentTimeMillis();
        if (now - run.lastWarn < 2000) return false;
        run.lastWarn = now;
        return true;
    }

    // ---------- konczenie biegu ----------

    /** Przerywa bieg bez zapisu wyniku. messageKey moze byc null (cicho). */
    public void cancel(Player p, String messageKey, boolean teleportAway) {
        Run run = runs.remove(p.getUniqueId());
        if (run == null) return;
        restore(p, run);
        if (teleportAway) {
            Location dest = plugin.course().lobby() != null ? plugin.course().lobby() : plugin.course().start();
            if (dest != null) teleportInternal(p, dest);
        }
        if (messageKey != null) plugin.send(p, messageKey);
        if (messageKey != null) play(p, "cancel");
    }

    /** Smierc gracza: usuwamy bieg, ekwipunek wroci po respawnie (jest na dysku). */
    public void discard(Player p) {
        Run run = runs.remove(p.getUniqueId());
        if (run != null && plugin.getConfig().getBoolean("settings.disable-flight", true)) {
            p.setAllowFlight(run.previousAllowFlight);
        }
    }

    private void restore(Player p, Run run) {
        if (!p.isOnline()) return;
        plugin.inventories().restore(p);
        if (plugin.getConfig().getBoolean("settings.disable-flight", true)) {
            p.setAllowFlight(run.previousAllowFlight);
        }
    }

    public void shutdown() {
        if (ticker != null) ticker.cancel();
        for (UUID id : new ArrayList<>(runs.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) cancel(p, null, false);
        }
        runs.clear();
    }

    // ---------- pomocnicze ----------

    private void teleportInternal(Player p, Location loc) {
        internalTeleports.add(p.getUniqueId());
        try {
            p.teleport(loc);
        } finally {
            internalTeleports.remove(p.getUniqueId());
        }
        p.setFallDistance(0f);
        p.setVelocity(new Vector(0, 0, 0));
        p.setFireTicks(0);
    }

    private void play(Player p, String key) {
        String sound = plugin.getConfig().getString("sounds." + key, "");
        if (sound == null || sound.isBlank()) return;
        p.playSound(p.getLocation(), sound, 1.0f, 1.0f);
    }

    private void tick() {
        if (runs.isEmpty()) return;
        int total = plugin.course().checkpoints().size();
        boolean disableFlight = plugin.getConfig().getBoolean("settings.disable-flight", true);
        for (Run run : new ArrayList<>(runs.values())) {
            Player p = Bukkit.getPlayer(run.uuid);
            if (p == null) continue;
            // inne pluginy (np. double jump z DeluxeHub) moga wlaczac latanie - wymuszamy brak
            if (disableFlight && p.getAllowFlight()) {
                p.setFlying(false);
                p.setAllowFlight(false);
            }
            String text = actionBarFormat
                    .replace("{time}", TimeUtil.time(run.elapsedMs(), timeFormat))
                    .replace("{checkpoints}", String.valueOf(run.reached))
                    .replace("{total}", String.valueOf(total));
            p.sendActionBar(Text.component(text));
        }
    }
}
