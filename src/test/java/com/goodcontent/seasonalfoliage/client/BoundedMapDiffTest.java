package com.goodcontent.seasonalfoliage.client;

import java.util.ArrayList;
import java.util.Map;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BoundedMapDiffTest {
    @Test void boundedStepsEmitAddedRemovedAndChangedKeysExactlyOnce() {
        var diff = new BoundedMapDiff<>(Map.of(1,"old", 2,"same", 3,"gone"), Map.of(1,"new", 2,"same", 4,"added"));
        var all = new ArrayList<Integer>();
        int ticks = 0;
        boolean done;
        do {
            int before = all.size();
            done = diff.step(1, all::add);
            assertTrue(all.size() - before <= 1);
            assertTrue(++ticks <= 6);
        } while (!done);
        assertEquals(6, ticks);
        assertEquals(java.util.List.of(1,3,4), all.stream().sorted().toList());
    }
}
