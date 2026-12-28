package com.goodcontent.seasonalfoliage.runtime;

import java.util.Map;

/** Shared bounded-work rules; no chunk lookup or world ownership. */
final class CanopyWork {
    static final int MINIMUM_MUTATIONS = 4;

    private CanopyWork() {}

    static int mutationReserve(boolean snow, boolean web) { return 1 + (snow ? 2 : 0) + (web ? 1 : 0); }

    static <K, V> Map.Entry<K, V> takeFirst(Map<K, V> ordered) {
        var iterator = ordered.entrySet().iterator();
        var next = iterator.next();
        var detached = Map.entry(next.getKey(), next.getValue());
        iterator.remove();
        return detached;
    }

    static int snowDestinationY(int highestOccupied) { return highestOccupied + 1; }
}
