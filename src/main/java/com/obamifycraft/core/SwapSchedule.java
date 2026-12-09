package com.obamifycraft.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Direct Java port of our deterministic fixed-seed multi-scale disjoint pair schedule
 * (schedule.ts), interleaving structured cardinal/diagonal dyadic sweeps with jittered
 * random vectors inside lossless max_dist for fast O(log N) transport and 100% bijectivity.
 */
public final class SwapSchedule {
    public record Pass(int dx, int dy, int majorAxis, int majorStride, int phaseShift) {}

    private SwapSchedule() {}

    private static final class Mulberry32 {
        private int state;

        Mulberry32(int seed) {
            this.state = seed;
        }

        double nextDouble() {
            state += 0x6D2B79F5;
            int t = state;
            t = (t ^ (t >>> 15)) * (1 | t);
            t = (t + ((t ^ (t >>> 7)) * (61 | t))) ^ t;
            long unsigned = Integer.toUnsignedLong(t ^ (t >>> 14));
            return unsigned / 4294967296.0;
        }
    }

    public static Pass buildPass(int rawDx, int rawDy, double rngVal) {
        int dx = rawDx;
        int dy = rawDy;
        if (dx == 0 && dy == 0) dx = 1;

        int majorAxis;
        int majorStride;
        if (Math.abs(dx) >= Math.abs(dy)) {
            if (dx < 0) {
                dx = -dx;
                dy = -dy;
            }
            majorAxis = 0;
            majorStride = dx;
        } else {
            if (dy < 0) {
                dx = -dx;
                dy = -dy;
            }
            majorAxis = 1;
            majorStride = dy;
        }

        int period = 2 * majorStride;
        int phaseShift = ((int) Math.floor(rngVal * period)) % period;
        if (phaseShift < 0) phaseShift += period;
        return new Pass(dx, dy, majorAxis, majorStride, phaseShift);
    }

    public static int computeLosslessMaxDist(int width, int height, float proxImportance) {
        int maxDim = Math.max(width, height);
        if (proxImportance <= 0.05f) {
            return maxDim;
        }
        double coordScale = 128.0 / Math.min(width, height);
        double dMax128 = 100.0 / Math.sqrt(proxImportance);
        int pairSpanPx = (int) Math.ceil((2.0 * dMax128) / coordScale);
        return Math.max(2, Math.min(maxDim, pairSpanPx));
    }

    public static List<Pass> generate(
            int width,
            int height,
            int totalPasses,
            float proxImportance,
            boolean useLosslessPruning,
            int seed
    ) {
        List<Pass> passes = new ArrayList<>(Math.max(0, totalPasses));
        if (totalPasses <= 0) return passes;

        int maxDim = Math.max(width, height);
        int startMaxDist = useLosslessPruning
                ? computeLosslessMaxDist(width, height, proxImportance)
                : maxDim;

        Mulberry32 rng = new Mulberry32(seed);
        int cycles = totalPasses >= 80 ? 2 : 1;
        int polishPasses = Math.max(4, (int) Math.floor(totalPasses * 0.16));
        int sweepBudget = Math.max(1, totalPasses - polishPasses);

        for (int p = 0; p < sweepBudget; p++) {
            double cycleLen = (double) sweepBudget / cycles;
            int cycleIdx = Math.min(cycles - 1, (int) Math.floor(p / cycleLen));
            double localT = (p - cycleIdx * cycleLen) / Math.max(1.0, cycleLen - 1.0);

            int cycleStart = cycleIdx == 0
                    ? startMaxDist
                    : Math.max(4, (int) Math.round(startMaxDist * 0.7));
            double logStart = Math.log(Math.max(2, cycleStart)) / Math.log(2.0);
            int radius = Math.max(1, (int) Math.round(Math.pow(2.0, (1.0 - localT) * logStart)));

            int dx;
            int dy;
            int slot = p % 6;
            if (slot == 0) {
                dx = radius;
                dy = 0;
            } else if (slot == 1) {
                dx = 0;
                dy = radius;
            } else if (slot == 2) {
                dx = radius;
                dy = radius;
            } else if (slot == 3) {
                dx = radius;
                dy = -radius;
            } else {
                int span = 2 * radius + 1;
                dx = (int) Math.floor(rng.nextDouble() * span) - radius;
                dy = (int) Math.floor(rng.nextDouble() * span) - radius;
                if (dx == 0 && dy == 0) dx = Math.max(1, radius);
            }

            if (Math.abs(dx) >= width) dx = Integer.signum(dx) * Math.max(1, width - 1);
            if (Math.abs(dy) >= height) dy = Integer.signum(dy) * Math.max(1, height - 1);
            passes.add(buildPass(dx, dy, rng.nextDouble()));
        }

        for (int p = 0; p < polishPasses; p++) {
            int r = (p % 5 == 4) ? 2 : 1;
            int dir = p & 3;
            int dx = (dir == 0 || dir == 2 || dir == 3) ? r : 0;
            int dy = (dir == 1 || dir == 2) ? r : (dir == 3 ? -r : 0);

            if (Math.abs(dx) >= width) dx = Integer.signum(dx) * Math.max(1, width - 1);
            if (Math.abs(dy) >= height) dy = Integer.signum(dy) * Math.max(1, height - 1);
            passes.add(buildPass(dx, dy, rng.nextDouble()));
        }

        return passes;
    }
}
