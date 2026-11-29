package net.vibmc.world.gen.vanilla;

/** Minimal shared random interface for worldgen random streams. */
public interface RandomSource {
    int nextInt();
    int nextInt(int bound);
    long nextLong();
    double nextDouble();
    float nextFloat();
}
