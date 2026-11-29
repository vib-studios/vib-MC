package net.vibmc.network.packetevents;

import com.github.retrooper.packetevents.protocol.nbt.NBTCompound;
import com.github.retrooper.packetevents.protocol.nbt.NBTInt;
import com.github.retrooper.packetevents.protocol.nbt.NBTString;
import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.world.chunk.TileEntity;
import net.vibmc.world.Blocks;
import net.vibmc.world.World;
import net.vibmc.world.WorldChunk;
import net.vibmc.world.WorldEnvironment;
import net.vibmc.world.storage.WorldStorage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

/** Regression coverage for block-entity data emitted in chunk packets (#418 narrow chest slice). */
class PacketEventsChunkAdapterBlockEntityTest {
    @TempDir
    Path temporaryDirectory;

    @BeforeAll
    static void bootstrapPacketEvents() {
        PacketEventsRuntime.initialize();
    }

    @Test
    void chestTileEntityIsEmittedForModernAndLegacyChunkFormats() {
        for (ClientVersion version : new ClientVersion[]{ClientVersion.V_1_12_2, ClientVersion.V_1_18, ClientVersion.V_1_21_5}) {
            String name = "chest-te-" + version.name();
            World world = new World(12345L, name,
                    new WorldStorage(temporaryDirectory.resolve(name).toString()),
                    WorldEnvironment.OVERWORLD);
            WorldChunk source = world.getChunk(0, 0);
            source.setBlock(2, 64, 3, Blocks.state("chest"));
            world.blockEntities().container(2, 64, 3, "Chest", net.vibmc.world.BlockEntities.CHEST_SIZE);

            TileEntity[] tileEntities = PacketEventsChunkAdapter.wrap(source, version)
                    .getColumn().getTileEntities();
            TileEntity chest = findTileEntity(tileEntities, 2, 64, 3);
            assertNotNull(chest, "missing chest tile entity for " + version);
            NBTCompound nbt = chest.getNBT();
            assertNotNull(nbt, "missing chest NBT for " + version);
            assertEquals("minecraft:chest", stringTag(nbt, "id"), "wrong chest id for " + version);
            assertEquals(2, intTag(nbt, "x"), "wrong chest x for " + version);
            assertEquals(64, intTag(nbt, "y"), "wrong chest y for " + version);
            assertEquals(3, intTag(nbt, "z"), "wrong chest z for " + version);
        }
    }

    private static TileEntity findTileEntity(TileEntity[] tileEntities, int x, int y, int z) {
        for (TileEntity tileEntity : tileEntities) {
            NBTCompound nbt = tileEntity.getNBT();
            if (nbt == null) continue;
            if (intTag(nbt, "x") == x && intTag(nbt, "y") == y && intTag(nbt, "z") == z) {
                return tileEntity;
            }
        }
        return null;
    }

    private static String stringTag(NBTCompound nbt, String key) {
        return nbt.getTagOrNull(key) instanceof NBTString
                ? ((NBTString) nbt.getTagOrNull(key)).getValue() : null;
    }

    private static int intTag(NBTCompound nbt, String key) {
        return nbt.getTagOrNull(key) instanceof NBTInt
                ? ((NBTInt) nbt.getTagOrNull(key)).getAsInt() : Integer.MIN_VALUE;
    }
}
