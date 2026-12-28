package com.goodcontent.seasonalfoliage.client;

import java.util.Iterator;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/** Cursor over two detached snapshots. The callback and entry inspections both obey the budget. */
final class BoundedMapDiff<K, V> {
    private final Map<K, V> previous, current;
    private final Iterator<Map.Entry<K, V>> oldEntries, newEntries;

    BoundedMapDiff(Map<K, V> previous, Map<K, V> current) {
        this.previous = previous;
        this.current = current;
        oldEntries = previous.entrySet().iterator();
        newEntries = current.entrySet().iterator();
    }

    boolean step(int limit, Consumer<K> changed) {
        for (int inspected = 0; inspected < limit; inspected++) {
            if (oldEntries.hasNext()) {
                var entry = oldEntries.next();
                if (!Objects.equals(entry.getValue(), current.get(entry.getKey()))) changed.accept(entry.getKey());
            } else if (newEntries.hasNext()) {
                var entry = newEntries.next();
                if (!previous.containsKey(entry.getKey())) changed.accept(entry.getKey());
            } else return true;
        }
        return !oldEntries.hasNext() && !newEntries.hasNext();
    }
}
