package pz;

import java.net.URL;
import java.net.URLClassLoader;
import java.util.Random;
import zombie.iso.worldgen.zombie.ClosestSelectionType;
import zombie.iso.worldgen.zombie.ZombieVoronoi;

public final class VoronoiCheck {
    private static int compared;

    private static void compare(double[] expected, double[] actual) {
        assert expected.length == actual.length;
        for (int i = 0; i < expected.length; i++) {
            if (Double.doubleToRawLongBits(expected[i]) != Double.doubleToRawLongBits(actual[i])) {
                throw new AssertionError("index " + i + ": " + expected[i] + " != " + actual[i]);
            }
        }
        compared += actual.length;
    }

    public static void main(String[] args) throws Exception {
        // The transformer only targets the system loader. Load the signed original independently.
        URL jar = ZombieVoronoi.class.getProtectionDomain().getCodeSource().getLocation();
        try (var vanilla = new URLClassLoader(new URL[]{jar}, ClassLoader.getPlatformClassLoader())) {
            Class<?> original = vanilla.loadClass(ZombieVoronoi.class.getName());
            Class<?> modes = vanilla.loadClass(ClosestSelectionType.class.getName());
            var ctor = original.getConstructor(long.class, int.class,
                    vanilla.loadClass("zombie.iso.worldgen.zombie.ClosestSelection"), double.class, double.class);
            var noise = original.getMethod("evaluateCellNoise", int.class, int.class);
            var mask = original.getMethod("evaluateCellCutoff", int.class, int.class, double.class);
            for (var mode : ClosestSelectionType.values()) {
                Object selection = modes.getField(mode.name()).get(null);
                for (long seed : new long[]{0, -1, 123456789012345L, Long.MIN_VALUE}) {
                    for (double scale : new double[]{12, 55, 0.75}) {
                        int points = scale < 1 ? 3 : 1;
                        double cutoff = scale == 55 ? 0.08 : 0.15;
                        Object reference = ctor.newInstance(seed, points, selection, scale, cutoff);
                        var patched = new ZombieVoronoi(seed, points, mode, scale, cutoff);
                        for (int wx : new int[]{0, 41, -13, Integer.MAX_VALUE}) {
                            int wy = 2 - wx;
                            double[] expected = (double[]) noise.invoke(reference, wx, wy);
                            compare(expected, patched.evaluateCellNoise(wx, wy));
                            compare((double[]) mask.invoke(reference, wx, wy, cutoff), patched.evaluateCellCutoff(wx, wy, cutoff));
                            patched.releaseCell(wx, wy);
                            compare(expected, patched.evaluateCellNoise(wx, wy));
                        }
                    }
                }
            }
        }
        Random centers = new Random(0) {
            @Override public double nextDouble() { return 0.5; }
        };
        assert VoronoiNoise.sample(ClosestSelectionType.SECOND, 1, 0, 0, 0, centers) == 0.5;
        assert VoronoiNoise.sample(ClosestSelectionType.SECOND_MINUS_FIRST, 1, 0, 0, 0, centers) == 0.0;
        var custom = new ZombieVoronoi(7, 2, (x, y, points) -> points.size() + x, 8, 0);
        assert custom.evaluateCellNoise(1, 0)[0] == 22.0;
        System.out.println("Voronoi: " + compared + " bit-identical doubles; ties and custom selector passed");
    }
}
