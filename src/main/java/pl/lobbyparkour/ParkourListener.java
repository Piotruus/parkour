package pl.lobbyparkour;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityToggleGlideEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.util.List;
import java.util.UUID;

public final class ParkourListener implements Listener {
    private final ParkourPlugin plugin;

    public ParkourListener(ParkourPlugin plugin) {
        this.plugin = plugin;
    }

    private RunManager runs() {
        return plugin.runs();
    }

    private boolean running(Player p) {
        return runs().isRunning(p.getUniqueId());
    }

    // ---------- ruch: start / checkpointy / meta / upadek ----------

    @EventHandler
    public void onMove(PlayerMoveEvent e) {
        if (!e.hasChangedBlock()) return;
        Player p = e.getPlayer();
        Course course = plugin.course();
        Location to = e.getTo();
        Run run = runs().get(p.getUniqueId());

        if (run == null) {
            Location start = course.start();
            if (start != null && course.inside(to, start)) runs().tryStart(p);
            return;
        }

        if (p.isFlying() || p.isGliding()) {
            runs().cancel(p, "cancelled-fly", true);
            return;
        }
        if (course.isFallen(to)) {
            runs().respawn(p, run);
            return;
        }
        Location end = course.end();
        if (end != null && course.inside(to, end)) {
            runs().tryFinish(p, run);
            return;
        }
        List<Location> cps = course.checkpoints();
        for (int i = 0; i < cps.size(); i++) {
            if (course.inside(to, cps.get(i))) {
                runs().tryCheckpoint(p, run, i);
                return;
            }
        }
    }

    // ---------- itemy parkoura ----------

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        RunManager.ItemKind kind = runs().kindOf(e.getItem());
        if (kind == null) return;
        e.setUseItemInHand(Event.Result.DENY);
        e.setUseInteractedBlock(Event.Result.DENY);
        e.setCancelled(true);
        runs().useItem(e.getPlayer(), kind);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (runs().kindOf(e.getItemInHand()) != null) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        if (running(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent e) {
        if (running(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onClick(InventoryClickEvent e) {
        if (e.getWhoClicked() instanceof Player p && running(p)) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrag(InventoryDragEvent e) {
        if (e.getWhoClicked() instanceof Player p && running(p)) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        if (e.getEntity() instanceof Player p && running(p)) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p && running(p)) e.setCancelled(true);
    }

    // ---------- zabezpieczenia przed oszustwami ----------

    @EventHandler
    public void onToggleFlight(PlayerToggleFlightEvent e) {
        Player p = e.getPlayer();
        if (e.isFlying() && running(p)) {
            e.setCancelled(true);
            runs().cancel(p, "cancelled-fly", true);
        }
    }

    @EventHandler
    public void onGlide(EntityToggleGlideEvent e) {
        if (e.isGliding() && e.getEntity() instanceof Player p && running(p)) e.setCancelled(true);
    }

    @EventHandler
    public void onGameMode(PlayerGameModeChangeEvent e) {
        Player p = e.getPlayer();
        if (!running(p)) return;
        GameMode gm = e.getNewGameMode();
        if (gm == GameMode.CREATIVE || gm == GameMode.SPECTATOR) {
            runs().cancel(p, "cancelled-gamemode", false);
        }
    }

    @EventHandler
    public void onTeleport(PlayerTeleportEvent e) {
        Player p = e.getPlayer();
        if (!running(p) || runs().isInternalTeleport(p.getUniqueId())) return;
        runs().cancel(p, "cancelled-teleport", false);
    }

    // ---------- wejscie / wyjscie / smierc ----------

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        UUID id = p.getUniqueId();
        String name = p.getName();
        // odzyskanie ekwipunku po crashu serwera w trakcie biegu
        if (!running(p) && plugin.inventories().has(id)) plugin.inventories().restore(p);
        plugin.database().execute(() -> plugin.database().updateNameIfPresent(id, name));
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        runs().cancel(p, null, false);
        plugin.forgetSelection(p.getUniqueId());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        Player p = e.getEntity();
        if (!running(p)) return;
        e.getDrops().clear();
        e.setKeepInventory(false);
        runs().discard(p);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline() && !running(p) && plugin.inventories().has(p.getUniqueId())) {
                plugin.inventories().restore(p);
            }
        }, 1L);
    }
}
