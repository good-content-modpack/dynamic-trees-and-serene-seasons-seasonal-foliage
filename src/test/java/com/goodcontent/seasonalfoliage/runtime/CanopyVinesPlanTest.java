package com.goodcontent.seasonalfoliage.runtime;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static com.goodcontent.seasonalfoliage.runtime.VineColumn.Admission.*;
import static org.junit.jupiter.api.Assertions.*;

/** Pure column controls; native block-shape and multi-column application require a fixture. */
class CanopyVinesPlanTest {
    @Test void reachesRealAnchorAfterOpenLevels() {
        var walk = VineColumn.<Integer>walk(depth -> new VineColumn.Step<>(depth == 3 ? END : EDIT, depth));
        assertTrue(walk.complete());
        assertEquals(List.of(0, 1, 2), walk.edits());
    }

    @Test void twentySeventhInheritedSegmentInvalidatesTheWholeColumn() {
        var exact = VineColumn.<Integer>walk(depth -> new VineColumn.Step<>(depth == 26 ? END : EDIT, depth));
        assertTrue(exact.complete());
        assertEquals(26, exact.edits().size());
        var inspected = new AtomicInteger();
        var oversize = VineColumn.<Integer>walk(depth -> {
            inspected.incrementAndGet();
            return new VineColumn.Step<>(EDIT, depth);
        });
        assertFalse(oversize.complete());
        assertTrue(oversize.edits().isEmpty());
        assertEquals(27, inspected.get());
        var unknown = VineColumn.<Integer>walk(depth -> new VineColumn.Step<>(depth == 4 ? UNKNOWN : EDIT, depth));
        assertFalse(unknown.complete());
        assertTrue(unknown.edits().isEmpty());
    }
}
