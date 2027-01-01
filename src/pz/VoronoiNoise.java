package pz;

import java.util.Random;
import zombie.iso.worldgen.zombie.ClosestSelection;
import zombie.iso.worldgen.zombie.ClosestSelectionType;
import zombie.iso.worldgen.zombie.HashUtil;

public final class VoronoiNoise {
    public static boolean supports(ClosestSelection mode, int points, double x, double y) {
        return points > 0 && Double.isFinite(x) && Double.isFinite(y)
                && (mode == ClosestSelectionType.FIRST || mode == ClosestSelectionType.SECOND
                    || mode == ClosestSelectionType.SECOND_MINUS_FIRST);
    }

    public static double sample(ClosestSelection mode, int points, double x, double y, long seed, Random rng) {
        int cellX = (int) Math.floor(x);
        int cellY = (int) Math.floor(y);
        double first = Double.POSITIVE_INFINITY;
        double second = Double.POSITIVE_INFINITY;
        for (int i = -1; i <= 1; i++) {
            int sx = cellX + i;
            for (int j = -1; j <= 1; j++) {
                int sy = cellY + j;
                rng.setSeed(HashUtil.hash2D(seed, sx, sy));
                for (int p = 0; p < points; p++) {
                    // Keep the original rounding of each absolute coordinate before subtraction.
                    double dx = x - (rng.nextDouble() + sx);
                    double dy = y - (rng.nextDouble() + sy);
                    double distance = dx * dx + dy * dy;
                    if (distance < first) {
                        second = first;
                        first = distance;
                    } else if (distance < second) {
                        // A tie with first counts as the second point, not a distinct distance.
                        second = distance;
                    }
                }
            }
        }
        if (mode == ClosestSelectionType.FIRST) return first;
        if (mode == ClosestSelectionType.SECOND) return second;
        return second - first;
    }
}
