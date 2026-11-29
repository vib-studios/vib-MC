package net.vibmc.world.noise;

/**
 * Preparatory documentation anchor for 26.3 worldgen parity migration.
 *
 * <p>Current live behavior (legacy):
 * <ul>
 *   <li>Terrain: 2D fbm heightmap in {@code TerrainGenerator#getHeight}.</li>
 *   <li>Caves: single 3D threshold noise in {@code WorldChunk#isCave}.</li>
 *   <li>Fluids: fixed sea-level fill and simple lava/water carve replacement.</li>
 *   <li>No density-function/noise-router pipeline, no aquifer sampler, no carver stages.</li>
 * </ul>
 *
 * <p>Target 26.3 direction (huge, staged): density functions + noise router + aquifers +
 * multi-stage carvers + biome/surface rule integration. This package provides scaffolding
 * types only; no live generation wiring yet.</p>
 */
public final class WorldgenContracts {
    private WorldgenContracts() {}
}
