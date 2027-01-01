package com.goodcontent.seasonalfoliage.scheduler;

import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
import static com.goodcontent.seasonalfoliage.scheduler.MissedGrowth.*;

class MissedGrowthTest {
    private static Window window(long tick) { return new Window(tick, (int)(tick + 100000), 1200000, 3, 2, .5); }
    private static int count(Window next) { return opportunities(window(0), next, 123, 32, .34, 8); }
    @Test void rejectsDiscontinuityOrUnknownGrowthHistory() {
        assertEquals(0, count(window(1)));
        assertEquals(0, count(window(24002)));
        assertEquals(0, count(new Window(12001, 112000, 1200000, 3, 2, .5)));
        assertEquals(0, count(new Window(12001, 112001, 1200000, 4, 2, .5)));
        assertEquals(0, count(new Window(12001, 112001, 1200000, 3, 1, .5)));
        assertEquals(0, count(new Window(12001, 112001, 1200000, 3, 2, 1)));
        assertEquals(0, opportunities(window(0), window(24001), 123, 32, .34, 1.1));
    }
    @Test void firstServerTickCanResumeButCannotMintAnIntervalWithPausedSeason() {
        var before = window(200);
        var startup = new Window(201, 100200, 1200000, 3, 2, .5);
        assertTrue(before.canResume(startup));
        assertFalse(before.compatible(startup));
        assertEquals(0, opportunities(before, startup, 481, 8, .34, 8));
        assertFalse(before.canResume(new Window(202, 100200, 1200000, 3, 2, .5)));
        assertFalse(before.canResume(new Window(201, 100200, 1200000, 4, 2, .5)));
        assertFalse(before.canResume(new Window(201, 100199, 1200000, 3, 2, .5)));
    }
    @Test void sameIntervalSameDrawsAndBoundedWork() {
        assertTrue(count(window(24001)) > 0);
        assertEquals(count(window(24001)), count(window(24001)));
        assertEquals(1, opportunities(window(0), window(24001), 123, 1, .34, 8));
        assertEquals(0, opportunities(window(0), window(24001), 123, 0, .34, 8));
    }
    @Test void selectionAndFoldingMatchNativeMeanAndVariance() {
        int samples = 50000;
        double sum = 0, squares = 0;
        for (int i = 0; i < samples; i++) {
            int n = opportunities(window(0), window(12001), i, 32, .34, 8);
            sum += n; squares += n * n;
        }
        double expected = 12000 * 3.0 / 8192;
        assertEquals(expected, sum / samples, .04);
        assertEquals(expected * (1 - 1.0 / 8192), squares / samples - Math.pow(sum / samples, 2), .1);
    }
}
