package pl.lobbyparkour;

import java.text.Normalizer;
import java.util.Locale;

public enum Category {
    SEASONAL("seasonal", "season", "sezonowa", "sezon", "sezonowy"),
    DAILY("daily", "day", "dzienna", "dziennie", "dzien", "dzienny"),
    WEEKLY("weekly", "week", "tygodniowa", "tydzien", "tygodniowy"),
    MONTHLY("monthly", "month", "miesieczna", "miesiac", "miesieczny");

    private final String key;
    private final String[] aliases;

    Category(String key, String... aliases) {
        this.key = key;
        this.aliases = aliases;
    }

    public String key() {
        return key;
    }

    public static Category parse(String input) {
        if (input == null) return null;
        String s = Normalizer.normalize(input.toLowerCase(Locale.ROOT), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", "");
        for (Category c : values()) {
            if (c.key.equals(s)) return c;
            for (String alias : c.aliases) {
                if (alias.equals(s)) return c;
            }
        }
        return null;
    }
}
