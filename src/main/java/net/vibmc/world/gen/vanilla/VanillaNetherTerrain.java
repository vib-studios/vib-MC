package net.vibmc.world.gen.vanilla;

/**
 * Minimal 26.3 nether terrain density/material for nether_wastes parity.
 * Implements nether noise router final_density and nether material rules needed for default nether.
 */
public final class VanillaNetherTerrain {
    private final BlendedNoise base3dNoise;
    private final PositionalRandomFactory bedrockFloorRandom;
    private final PositionalRandomFactory bedrockRoofRandom;

    public VanillaNetherTerrain(long worldSeed) {
        // nether legacy_random_source=true, BlendedNoise uses LegacyRandomSource(seed+0)
        this.base3dNoise = new BlendedNoise(new LegacyRandomSource(worldSeed), 0.25, 0.375, 80.0, 60.0, 8.0);
        // Match RandomState: random = LegacyRandomSource(seed).forkPositional()
        LegacyRandomSource seedRandom = new LegacyRandomSource(worldSeed);
        PositionalRandomFactory worldFactory = new PositionalRandomFactory(seedRandom.nextLong());
        // getOrCreateRandomFactory(name) -> random.fromHashOf(name).forkPositional()
        this.bedrockFloorRandom = worldFactory.fromHashOf("minecraft:bedrock_floor").forkPositional();
        this.bedrockRoofRandom = worldFactory.fromHashOf("minecraft:bedrock_roof").forkPositional();
    }

    public boolean isSolid(int x, int y, int z) {
        return finalDensity(x, y, z) > 0.0;
    }

    public double finalDensity(int x, int y, int z) {
        // final_density = add(squeeze(interpolated(mul(blend_density(lerp(ygrad-8..24,2.5, lerp(ygrad104..128,1.0,0.9375,base3d))),0.64), cell4,8)), beardifier)
        // beardifier = 0 for natural chunks without structures
        double interpolated = interpolatedNoise(x, y, z);
        return squeeze(interpolated);
    }

    private double interpolatedNoise(int x, int y, int z) {
        int cellX = Mth.floorDiv(x, 4);
        int cellY = Mth.floorDiv(y, 8);
        int cellZ = Mth.floorDiv(z, 4);
        float xAlpha = (float) Math.floorMod(x, 4) / 4.0f;
        float yAlpha = (float) Math.floorMod(y, 8) / 8.0f;
        float zAlpha = (float) Math.floorMod(z, 4) / 4.0f;
        float v000 = (float) cell(cellX, cellY, cellZ);
        float v100 = (float) cell(cellX + 1, cellY, cellZ);
        float v010 = (float) cell(cellX, cellY + 1, cellZ);
        float v110 = (float) cell(cellX + 1, cellY + 1, cellZ);
        float v001 = (float) cell(cellX, cellY, cellZ + 1);
        float v101 = (float) cell(cellX + 1, cellY, cellZ + 1);
        float v011 = (float) cell(cellX, cellY + 1, cellZ + 1);
        float v111 = (float) cell(cellX + 1, cellY + 1, cellZ + 1);
        return Mth.lerp3(xAlpha, yAlpha, zAlpha, v000, v100, v010, v110, v001, v101, v011, v111);
    }

    private double cell(int cellX, int cellY, int cellZ) {
        int x = cellX * 4;
        int y = cellY * 8;
        int z = cellZ * 4;
        // mul(blend_density(lerp(...)), 0.64) ; blend_density identity for no blending
        return lerped(x, y, z) * 0.64;
    }

    private double lerped(int x, int y, int z) {
        double topAlpha = yClampedGradient(y, 104, 128, 1.0, 0.0);
        double top = Mth.lerp(topAlpha, 0.9375, base3dNoise.compute(x, y, z));
        double bottomAlpha = yClampedGradient(y, -8, 24, 0.0, 1.0);
        return Mth.lerp(bottomAlpha, 2.5, top);
    }

    private static double yClampedGradient(int y, int fromY, int toY, double fromValue, double toValue) {
        if (y <= fromY) return fromValue;
        if (y >= toY) return toValue;
        double alpha = (double) (y - fromY) / (double) (toY - fromY);
        return Mth.lerp(alpha, fromValue, toValue);
    }

    private static double squeeze(double v) {
        double c = Mth.clamp(v, -1.0, 1.0);
        return c / 2.0 - (c * c * c) / 24.0;
    }

    public boolean isBedrockFloor(int x, int y, int z) {
        // verticalGradient bedrock_floor bottom=0 aboveBottom(5)=5
        if (y <= 0) return true;
        if (y >= 5) return false;
        double probability = Mth.map(y, 0, 5, 1.0, 0.0);
        return bedrockFloorRandom.at(x, y, z).nextFloat() < probability;
    }

    public boolean isBedrockRoof(int x, int y, int z) {
        // Vanilla: not(verticalGradient("bedrock_roof", belowTop(5), top))
        // Nether noise settings: minY=0, height=128 => belowTop(5)=122, top=127
        if (y >= 127) return true;
        if (y <= 122) return false;
        double probability = Mth.map(y, 122, 127, 1.0, 0.0);
        return !(bedrockRoofRandom.at(x, y, z).nextFloat() < probability);
    }
}
