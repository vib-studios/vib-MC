package net.vibmc.world;
import net.vibmc.world.storage.WorldStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.*;
public class NetherDumpTest {
    @TempDir Path temporaryDirectory;
    @Test void dump() throws Exception {
        World world = new World(260301L, "dump",
                new WorldStorage(temporaryDirectory.resolve("dump").toString()), WorldEnvironment.NETHER);
        WorldChunk chunk = world.getChunk(0, 0);
        StringBuilder sb = new StringBuilder();
        for (int y = 0; y < 256; y++)
            for (int z = 0; z < 16; z++)
                for (int x = 0; x < 16; x++)
                    sb.append(x).append(',').append(y).append(',').append(z).append('=')
                      .append(chunk.getBlock(x, y, z).getType().getName().toString()).append('\n');
        Files.createDirectories(Paths.get("/tmp/opencode/vg-260301"));
        Files.write(Paths.get("/tmp/opencode/vg-260301/vib_nether_fix.txt"), sb.toString().getBytes());
    }
}
