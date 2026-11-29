package net.vibmc.network.packetevents;

import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.world.biome.Biomes;
import com.github.retrooper.packetevents.protocol.world.chunk.BaseChunk;
import com.github.retrooper.packetevents.protocol.world.chunk.impl.v_1_18.Chunk_v1_18;
import com.github.retrooper.packetevents.protocol.world.chunk.palette.DataPalette;
import net.vibmc.world.World;
import net.vibmc.world.WorldChunk;
import net.vibmc.world.WorldEnvironment;
import net.vibmc.world.storage.WorldStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Regression coverage for the cached modern biome-quart encoding (#1305). */
class ChunkBiomeQuartCacheTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void modernBiomePaletteUsesColumnQuartBiomesInEverySection() {
        ClientVersion[] versions = {ClientVersion.V_1_18, ClientVersion.V_26_3};
        long[] seeds = {12345L, 987654321L};
        int[] chunks = {-1, 0, 2};
        for (ClientVersion version : versions) {
            for (int seedIndex = 0; seedIndex < seeds.length; seedIndex++) {
                for (int chunkIndex = 0; chunkIndex < chunks.length; chunkIndex++) {
                    String name = "quart-" + version.name() + "-" + seedIndex + "-" + chunkIndex;
                    World world = new World(seeds[seedIndex], name,
                            new WorldStorage(temporaryDirectory.resolve(name).toString()),
                            WorldEnvironment.OVERWORLD);
                    int chunkX = chunks[chunkIndex];
                    int chunkZ = chunks[(chunkIndex + 1) % chunks.length];
                    WorldChunk source = world.getChunk(chunkX, chunkZ);
                    BaseChunk[] sections = PacketEventsChunkAdapter.wrap(source, version)
                            .getColumn().getChunks();
                    for (int section : new int[]{0, 7, 15}) {
                        assertTrue(sections[section] instanceof Chunk_v1_18,
                                "expected a modern section at " + section);
                        DataPalette biomes = ((Chunk_v1_18) sections[section]).getBiomeData();
                        for (int quartZ = 0; quartZ < 4; quartZ++) {
                            for (int quartX = 0; quartX < 4; quartX++) {
                                int expected = PacketEventsChunkAdapter.getBiomeId(
                                        world.biomeAt(chunkX * 16 + quartX * 4 + 2,
                                                chunkZ * 16 + quartZ * 4 + 2), version);
                                for (int quartY = 0; quartY < 4; quartY++) {
                                    assertEquals(expected, biomes.get(quartX, quartY, quartZ),
                                            "wrong biome quart in " + name + " section " + section);
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Test
    void flatWorldBiomeQuartsArePlainsInEverySection() {
        ClientVersion version = ClientVersion.V_1_18;
        String name = "flat-quart";
        World world = new World(12345L, name,
                new WorldStorage(temporaryDirectory.resolve(name).toString()),
                WorldEnvironment.OVERWORLD, true, "flat");
        assertTrue(world.isFlat());
        int plains = PacketEventsChunkAdapter.getBiomeId(Biomes.PLAINS, version);
        BaseChunk[] sections = PacketEventsChunkAdapter.wrap(world.getChunk(0, 0), version)
                .getColumn().getChunks();
        for (int section = 0; section < sections.length; section++) {
            assertTrue(sections[section] instanceof Chunk_v1_18);
            DataPalette biomes = ((Chunk_v1_18) sections[section]).getBiomeData();
            for (int quartY = 0; quartY < 4; quartY++) {
                for (int quartZ = 0; quartZ < 4; quartZ++) {
                    for (int quartX = 0; quartX < 4; quartX++) {
                        assertEquals(plains, biomes.get(quartX, quartY, quartZ),
                                "flat world quart mismatch in section " + section);
                    }
                }
            }
        }
    }
}
