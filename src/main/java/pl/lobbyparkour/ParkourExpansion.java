package pl.lobbyparkour;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;

import java.util.Locale;
import java.util.UUID;

/**
 * Placeholdery PlaceholderAPI (identyfikator: parkour). Pelna lista w README.md.
 * [kat] = seasonal | daily | weekly | monthly (bez kategorii = zakladka wybrana przez gracza).
 */
public final class ParkourExpansion extends PlaceholderExpansion {
    private final ParkourPlugin plugin;

    public ParkourExpansion(ParkourPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public @NotNull String getIdentifier() {
        return "parkour";
    }

    @Override
    public @NotNull String getAuthor() {
        return "LobbyParkour";
    }

    @Override
    public @NotNull String getVersion() {
        return plugin.getPluginMeta().getVersion();
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, @NotNull String params) {
        String[] p = params.toLowerCase(Locale.ROOT).split("_");
        UUID id = player == null ? null : player.getUniqueId();
        var cfg = plugin.getConfig();
        Leaderboard lb = plugin.leaderboard();

        switch (p[0]) {
            case "top": {
                // top_<name|time|line>_<pozycja>[_kat]
                if (p.length < 3) return null;
                int pos = parseInt(p[2]);
                if (pos < 1) return null;
                Category c = category(p, 3, id);
                if (c == null) return null;
                RankEntry e = lb.get(c).get(pos);
                switch (p[1]) {
                    case "name":
                        return e == null ? cfg.getString("placeholders.empty-name", "---") : e.name();
                    case "time":
                        return e == null ? cfg.getString("placeholders.empty-time", "---") : plugin.timeText(e.timeMs());
                    case "line":
                        return Text.section(lb.line(c, pos));
                    case "entry":
                        // bez kolorow: "Nick (60s 49ms)" albo "---" (do hologramow MiniMessage)
                        return e == null ? cfg.getString("placeholders.empty-name", "---")
                                : e.name() + " (" + plugin.timeText(e.timeMs()) + ")";
                    default:
                        return null;
                }
            }
            case "position": {
                Category c = category(p, 1, id);
                if (c == null) return null;
                int pos = lb.get(c).positionOf(id);
                return pos > 0 ? String.valueOf(pos) : Text.section(cfg.getString("placeholders.no-position", "&c–"));
            }
            case "besttime": {
                Category c = category(p, 1, id);
                if (c == null) return null;
                RankEntry e = lb.get(c).entryOf(id);
                return e == null ? cfg.getString("placeholders.no-time", "-") : plugin.timeText(e.timeMs());
            }
            case "reset": {
                Category c = category(p, 1, id);
                return c == null ? null : plugin.resetText(c);
            }
            case "category":
                return plugin.categoryName(plugin.selected(id));
            case "tabs": {
                StringBuilder sb = new StringBuilder();
                String sep = cfg.getString("placeholders.tab-separator", " &8| ");
                Category selected = plugin.selected(id);
                Category[] all = Category.values();
                // kolejnosc jak na screenie: sezonowa | dzienna | tygodniowa | miesieczna
                for (int i = 0; i < all.length; i++) {
                    if (i > 0) sb.append(sep);
                    sb.append(tab(all[i], all[i] == selected));
                }
                return Text.section(sb.toString());
            }
            case "tab": {
                if (p.length < 2) return null;
                Category c = Category.parse(p[1]);
                if (c == null) return null;
                return Text.section(tab(c, c == plugin.selected(id)));
            }
            case "running":
                return String.valueOf(id != null && plugin.runs().isRunning(id));
            case "time": {
                Run run = id == null ? null : plugin.runs().get(id);
                return run == null ? cfg.getString("placeholders.no-time", "-") : plugin.timeText(run.elapsedMs());
            }
            case "checkpoint": {
                Run run = id == null ? null : plugin.runs().get(id);
                return run == null ? "0" : String.valueOf(run.reached());
            }
            case "checkpoints":
                return String.valueOf(plugin.course().checkpoints().size());
            default:
                return null;
        }
    }

    private String tab(Category c, boolean selected) {
        String fmt = plugin.getConfig().getString(selected ? "placeholders.tab-selected" : "placeholders.tab-normal",
                selected ? "&a{name}" : "&7{name}");
        return fmt.replace("{name}", plugin.categoryName(c));
    }

    private Category category(String[] p, int index, UUID id) {
        if (p.length > index) return Category.parse(p[index]);
        return plugin.selected(id);
    }

    private static int parseInt(String s) {
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
