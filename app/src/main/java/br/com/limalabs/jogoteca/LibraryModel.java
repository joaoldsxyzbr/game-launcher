package br.com.limalabs.jogoteca;

import java.text.Collator;
import java.text.Normalizer;
import java.util.*;

final class LibraryModel {
    enum Filter { ALL, FAVORITES, RECENT }

    static final class Entry {
        private final String id, label;
        private final boolean game;
        Entry(String id, String label, boolean game) {
            this.id = id;
            this.label = label;
            this.game = game;
        }
        String id() { return id; }
        String label() { return label; }
        boolean game() { return game; }
    }

    private final List<Entry> entries;
    private final Set<String> included, hidden, favorites;
    private final Map<String, Long> recent;

    LibraryModel(List<Entry> entries, Set<String> included, Set<String> hidden, Set<String> favorites, Map<String, Long> recent) {
        this.entries = deduplicate(entries);
        this.included = included;
        this.hidden = hidden;
        this.favorites = favorites;
        this.recent = recent;
    }

    static List<Entry> deduplicate(List<Entry> input) {
        Map<String, Entry> byId = new LinkedHashMap<>();
        for (Entry row : input) {
            Entry old = byId.get(row.id());
            if (old == null || (!old.game() && row.game())) byId.put(row.id(), row);
        }
        return new ArrayList<>(byId.values());
    }

    private boolean visible(Entry row) {
        return !hidden.contains(row.id()) && (row.game() || included.contains(row.id()));
    }

    static String normalize(String text) {
        return Normalizer.normalize(text.trim(), Normalizer.Form.NFD)
                .replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
    }

    private static Comparator<Entry> alphabetic() {
        Collator collator = Collator.getInstance(Locale.forLanguageTag("pt-BR"));
        return (a, b) -> {
            int value = collator.compare(a.label(), b.label());
            return value != 0 ? value : a.id().compareTo(b.id());
        };
    }

    List<Entry> list(Filter filter, String search) {
        ArrayList<Entry> rows = new ArrayList<>();
        String query = normalize(search);
        for (Entry row : entries) {
            if (!visible(row) || !normalize(row.label()).contains(query)) continue;
            if (filter == Filter.FAVORITES && !favorites.contains(row.id())) continue;
            if (filter == Filter.RECENT && !recent.containsKey(row.id())) continue;
            rows.add(row);
        }
        Comparator<Entry> order = alphabetic();
        if (filter == Filter.RECENT) {
            order = Comparator.<Entry>comparingLong(r -> recent.get(r.id())).reversed().thenComparing(order);
        }
        rows.sort(order);
        return rows;
    }

    List<Entry> addable() {
        ArrayList<Entry> candidates = new ArrayList<>();
        for (Entry row : entries) if (!visible(row)) candidates.add(row);
        candidates.sort(alphabetic());
        return candidates;
    }
}
