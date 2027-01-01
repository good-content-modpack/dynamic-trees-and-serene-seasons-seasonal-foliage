package com.goodcontent.seasonalfoliage.scheduler;

import java.util.SplittableRandom;

/** A tick samples speed positions with replacement per section. RootyBlock then
 * admits one selection in folding. Species.grow applies the folded rate itself. */
public final class MissedGrowth {
    private MissedGrowth() {}
    public static final int MAX_WORK = 32;
    public static final long MAX_GAP = 24000;

    public record Window(long tick, int season, int period, int speed, int folding, double multiplier) {
        /** At dedicated-server startup the game tick can advance once before
         * Serene Seasons advances. Keep already sampled work, never earn new work. */
        public boolean canResume(Window next) {
            return compatible(next) || (next.tick == tick + 1 && next.season == season && consistent(next));
        }
        public boolean compatible(Window next) {
            return consistent(next) && (season + (next.tick - tick)) % period == next.season;
        }
        private boolean consistent(Window next) {
            return tick >= 0 && next.tick > tick && next.tick - tick <= MAX_GAP + 1 && period > 0
                    && season >= 0 && season < period && period == next.period && speed > 0 && speed == next.speed
                    && folding >= 1 && folding <= 8 && folding == next.folding && multiplier > 0
                    && Double.isFinite(multiplier) && multiplier == next.multiplier;
        }
    }

    public static int opportunities(Window before, Window now, long incarnation, int cap,
                                    double leafOutEnd, double shedStart) {
        if (!before.compatible(now) || now.tick - before.tick <= 1 || cap <= 0) return 0;
        double start = before.season * 12.0 / before.period;
        double end = now.season * 12.0 / now.period;
        if (start < leafOutEnd || end >= shedStart || end < start || now.tick - before.tick >= before.period) return 0;
        long trials = (now.tick - before.tick - 1) * now.speed;
        var random = new SplittableRandom(seed(incarnation, before.tick, now.tick));
        double logMiss = StrictMath.log1p(-1.0 / (4096L * now.folding));
        // Skip geometric runs of misses. Cost depends on the work cap, never elapsed ticks.
        for (int count = 0; count < Math.min(cap, MAX_WORK); count++) {
            long misses = (long) (StrictMath.log1p(-random.nextDouble()) / logMiss);
            if (misses >= trials) return count;
            trials -= misses + 1;
        }
        return Math.min(cap, MAX_WORK);
    }

    public static long seed(long incarnation, long start, long end) {
        return incarnation ^ Long.rotateLeft(start, 21) ^ Long.rotateLeft(end, 43);
    }
}
