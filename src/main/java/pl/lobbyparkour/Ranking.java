package pl.lobbyparkour;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class Ranking {
    public static final Ranking EMPTY = new Ranking(List.of());

    private final List<RankEntry> entries;
    private final Map<UUID, Integer> positions = new HashMap<>();
    private final Map<UUID, RankEntry> byId = new HashMap<>();

    public Ranking(List<RankEntry> entries) {
        this.entries = List.copyOf(entries);
        for (int i = 0; i < this.entries.size(); i++) {
            RankEntry e = this.entries.get(i);
            positions.put(e.uuid(), i + 1);
            byId.put(e.uuid(), e);
        }
    }

    /** Pozycja 1-based, null gdy brak. */
    public RankEntry get(int position) {
        if (position < 1 || position > entries.size()) return null;
        return entries.get(position - 1);
    }

    public int positionOf(UUID id) {
        if (id == null) return 0;
        return positions.getOrDefault(id, 0);
    }

    public RankEntry entryOf(UUID id) {
        return id == null ? null : byId.get(id);
    }

    public int size() {
        return entries.size();
    }
}
