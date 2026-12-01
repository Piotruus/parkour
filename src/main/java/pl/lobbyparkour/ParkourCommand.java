package pl.lobbyparkour;

import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabExecutor;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public final class ParkourCommand implements TabExecutor {
    private static final List<String> PLAYER_SUBS = List.of("top", "category", "best", "leave");
    private static final List<String> ADMIN_SUBS = List.of("setstart", "setend", "setlobby", "addcheckpoint",
            "removecheckpoint", "listcheckpoints", "clearcheckpoints", "reset", "delete", "season", "info", "reload");
    private static final List<String> CATEGORIES = List.of("seasonal", "daily", "weekly", "monthly");

    private final ParkourPlugin plugin;

    public ParkourCommand(ParkourPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, @NotNull String[] args) {
        if (args.length == 0 || args[0].equalsIgnoreCase("help")) {
            help(sender);
            return true;
        }
        String sub = args[0].toLowerCase(Locale.ROOT);
        switch (sub) {
            case "top" -> top(sender, args);
            case "category", "kategoria" -> category(sender, args);
            case "best" -> best(sender);
            case "leave" -> leave(sender);
            default -> {
                if (!ADMIN_SUBS.contains(sub)) {
                    help(sender);
                    return true;
                }
                if (!sender.hasPermission("parkour.admin")) {
                    plugin.send(sender, "no-permission");
                    return true;
                }
                admin(sender, sub, args);
            }
        }
        return true;
    }

    // ---------- komendy graczy ----------

    private void help(CommandSender s) {
        for (String line : plugin.getConfig().getStringList("messages.help-player")) s.sendMessage(Text.component(line));
        if (s.hasPermission("parkour.admin")) {
            for (String line : plugin.getConfig().getStringList("messages.help-admin")) s.sendMessage(Text.component(line));
        }
    }

    private void top(CommandSender s, String[] args) {
        UUID id = s instanceof Player p ? p.getUniqueId() : null;
        Category c = args.length > 1 ? Category.parse(args[1]) : plugin.selected(id);
        if (c == null) {
            plugin.send(s, "unknown-category");
            return;
        }
        plugin.send(s, "top-header", "category", plugin.categoryName(c));
        int size = Math.max(1, plugin.getConfig().getInt("top.chat-size", 10));
        for (int i = 1; i <= size; i++) s.sendMessage(Text.component(plugin.leaderboard().line(c, i)));
        if (id != null) {
            int pos = plugin.leaderboard().get(c).positionOf(id);
            plugin.send(s, "top-position", "position", pos > 0 ? String.valueOf(pos) : "-");
        }
        plugin.send(s, "top-reset", "time", plugin.resetText(c));
    }

    private void category(CommandSender s, String[] args) {
        if (!(s instanceof Player p)) {
            plugin.send(s, "only-player");
            return;
        }
        if (args.length < 2) {
            plugin.send(s, "usage", "usage", "/parkour category <seasonal|daily|weekly|monthly>");
            return;
        }
        Category c = Category.parse(args[1]);
        if (c == null) {
            plugin.send(s, "unknown-category");
            return;
        }
        plugin.select(p.getUniqueId(), c);
        plugin.send(s, "category-changed", "category", plugin.categoryName(c));
    }

    private void best(CommandSender s) {
        if (!(s instanceof Player p)) {
            plugin.send(s, "only-player");
            return;
        }
        plugin.send(s, "best-header");
        for (Category c : Category.values()) {
            Ranking r = plugin.leaderboard().get(c);
            RankEntry e = r.entryOf(p.getUniqueId());
            plugin.send(s, "best-line",
                    "category", plugin.categoryName(c),
                    "time", e == null ? plugin.getConfig().getString("placeholders.no-time", "-") : plugin.timeText(e.timeMs()),
                    "position", e == null ? "-" : String.valueOf(r.positionOf(p.getUniqueId())));
        }
    }

    private void leave(CommandSender s) {
        if (!(s instanceof Player p)) {
            plugin.send(s, "only-player");
            return;
        }
        if (!plugin.runs().isRunning(p.getUniqueId())) {
            plugin.send(s, "not-running");
            return;
        }
        plugin.runs().cancel(p, "run-cancelled", true);
    }

    // ---------- komendy admina ----------

    private void admin(CommandSender s, String sub, String[] args) {
        Course course = plugin.course();
        switch (sub) {
            case "setstart", "setend", "setlobby", "addcheckpoint" -> {
                if (!(s instanceof Player p)) {
                    plugin.send(s, "only-player");
                    return;
                }
                Location l = Course.snap(p.getLocation());
                switch (sub) {
                    case "setstart" -> {
                        course.setStart(l);
                        plugin.send(s, "set-start");
                    }
                    case "setend" -> {
                        course.setEnd(l);
                        plugin.send(s, "set-end");
                    }
                    case "setlobby" -> {
                        course.setLobby(l);
                        plugin.send(s, "set-lobby");
                    }
                    default -> {
                        course.addCheckpoint(l);
                        plugin.send(s, "checkpoint-added", "number", String.valueOf(course.checkpoints().size()));
                    }
                }
                course.save();
            }
            case "removecheckpoint" -> {
                if (args.length < 2) {
                    plugin.send(s, "usage", "usage", "/parkour removecheckpoint <nr>");
                    return;
                }
                int n;
                try {
                    n = Integer.parseInt(args[1]);
                } catch (NumberFormatException e) {
                    plugin.send(s, "checkpoint-invalid");
                    return;
                }
                if (course.removeCheckpoint(n)) {
                    course.save();
                    plugin.send(s, "checkpoint-removed", "number", String.valueOf(n));
                } else {
                    plugin.send(s, "checkpoint-invalid");
                }
            }
            case "clearcheckpoints" -> {
                course.clearCheckpoints();
                course.save();
                plugin.send(s, "checkpoints-cleared");
            }
            case "listcheckpoints" -> {
                List<Location> cps = course.checkpoints();
                for (int i = 0; i < cps.size(); i++) {
                    Location l = cps.get(i);
                    plugin.send(s, "checkpoint-list", "number", String.valueOf(i + 1),
                            "world", l.getWorld().getName(),
                            "x", String.valueOf(l.getBlockX()), "y", String.valueOf(l.getBlockY()), "z", String.valueOf(l.getBlockZ()));
                }
            }
            case "reset" -> {
                if (args.length < 2) {
                    plugin.send(s, "usage", "usage", "/parkour reset <seasonal|daily|weekly|monthly|all>");
                    return;
                }
                if (args[1].equalsIgnoreCase("all")) {
                    plugin.periods().resetAll();
                    plugin.leaderboard().refresh();
                    plugin.send(s, "reset-all-done");
                    return;
                }
                Category c = Category.parse(args[1]);
                if (c == null) {
                    plugin.send(s, "unknown-category");
                    return;
                }
                plugin.periods().reset(c);
                plugin.leaderboard().refresh();
                plugin.send(s, "reset-done", "category", plugin.categoryName(c));
            }
            case "delete" -> {
                if (args.length < 2) {
                    plugin.send(s, "usage", "usage", "/parkour delete <gracz>");
                    return;
                }
                String name = args[1];
                plugin.database().async(() -> {
                    UUID id = plugin.database().uuidByName(name);
                    if (id == null) return false;
                    plugin.database().deleteRuns(id);
                    plugin.leaderboard().refreshInternal();
                    return true;
                }).whenComplete((found, ex) -> {
                    try {
                        plugin.getServer().getScheduler().runTask(plugin, () -> {
                            if (ex != null) plugin.send(s, "error");
                            else if (found) plugin.send(s, "player-deleted", "player", name);
                            else plugin.send(s, "player-not-found", "player", name);
                        });
                    } catch (Exception ignored) {
                    }
                });
            }
            case "season" -> {
                int days;
                try {
                    days = Integer.parseInt(args.length > 1 ? args[1] : "");
                } catch (NumberFormatException e) {
                    plugin.send(s, "usage", "usage", "/parkour season <dni>");
                    return;
                }
                if (days < 1) {
                    plugin.send(s, "usage", "usage", "/parkour season <dni>");
                    return;
                }
                plugin.periods().setSeasonDays(days);
                plugin.send(s, "season-set", "days", String.valueOf(days));
            }
            case "info" -> {
                info(s, "Start", course.start() != null ? "ustawiony" : "BRAK");
                info(s, "Meta", course.end() != null ? "ustawiona" : "BRAK");
                info(s, "Lobby", course.lobby() != null ? "ustawione" : "brak (opcjonalne)");
                info(s, "Checkpointy", String.valueOf(course.checkpoints().size()));
                info(s, "Aktywne biegi", String.valueOf(plugin.runs().all().size()));
                info(s, "Reset sezonu za", plugin.resetText(Category.SEASONAL));
            }
            case "reload" -> {
                plugin.reloadAll();
                plugin.send(s, "reloaded");
            }
            default -> help(s);
        }
    }

    private void info(CommandSender s, String key, String value) {
        plugin.send(s, "info-line", "key", key, "value", value);
    }

    // ---------- tab complete ----------

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command, @NotNull String alias, @NotNull String[] args) {
        List<String> out = new ArrayList<>();
        if (args.length == 1) {
            out.addAll(PLAYER_SUBS);
            if (sender.hasPermission("parkour.admin")) out.addAll(ADMIN_SUBS);
        } else if (args.length == 2) {
            String sub = args[0].toLowerCase(Locale.ROOT);
            if (sub.equals("top") || sub.equals("category")) out.addAll(CATEGORIES);
            if (sender.hasPermission("parkour.admin")) {
                if (sub.equals("reset")) {
                    out.addAll(CATEGORIES);
                    out.add("all");
                } else if (sub.equals("removecheckpoint")) {
                    for (int i = 1; i <= plugin.course().checkpoints().size(); i++) out.add(String.valueOf(i));
                }
            }
        }
        String prefix = args[args.length - 1].toLowerCase(Locale.ROOT);
        out.removeIf(s -> !s.startsWith(prefix));
        return out;
    }
}
