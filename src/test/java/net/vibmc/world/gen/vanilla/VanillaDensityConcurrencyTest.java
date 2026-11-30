package net.vibmc.world.gen.vanilla;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Chunk generation shares one density graph, so concurrent sampling must stay deterministic. */
class VanillaDensityConcurrencyTest {
    private static final long SEED = 260301L;
    private static final String[] FUNCTIONS = {
            "minecraft:overworld/final_density",
            "minecraft:overworld/temperature",
            "minecraft:overworld/continents",
            "minecraft:overworld/erosion"
    };
    private static final int[][] COORDINATES = {
            {0, 64, 0}, {16, 68, 0}, {80, 70, 80}, {-16, 66, 0},
            {800, 64, 0}, {-16, 64, -16}, {0, 32, 0}, {0, 100, 0},
            {256, 64, 256}, {-256, 64, 256}, {0, 64, -800}, {1234, 70, -5678}
    };

    @Test
    void concurrentSamplingMatchesSequentialResults() throws Exception {
        VanillaDensity sequential = new VanillaDensity(SEED);
        double[] expected = new double[COORDINATES.length * FUNCTIONS.length];
        for (int i = 0; i < COORDINATES.length; i++) {
            for (int f = 0; f < FUNCTIONS.length; f++) {
                expected[i * FUNCTIONS.length + f] = value(sequential, i, f);
            }
        }

        final VanillaDensity shared = new VanillaDensity(SEED);
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            List<Future<?>> futures = new ArrayList<Future<?>>();
            for (int worker = 0; worker < 4; worker++) {
                final int rotation = worker;
                futures.add(pool.submit(new Runnable() {
                    @Override
                    public void run() {
                        for (int repeat = 0; repeat < 4; repeat++) {
                            for (int i = 0; i < COORDINATES.length; i++) {
                                int index = (i + rotation) % COORDINATES.length;
                                for (int f = 0; f < FUNCTIONS.length; f++) {
                                    assertEquals(expected[index * FUNCTIONS.length + f],
                                            value(shared, index, f), 0.0,
                                            FUNCTIONS[f] + " at " + index);
                                }
                            }
                        }
                    }
                }));
            }
            for (Future<?> future : futures) future.get();
        } finally {
            pool.shutdownNow();
        }
    }

    private static double value(VanillaDensity density, int index, int function) {
        int[] coordinates = COORDINATES[index];
        return density.compute(FUNCTIONS[function], coordinates[0], coordinates[1], coordinates[2]);
    }
}
