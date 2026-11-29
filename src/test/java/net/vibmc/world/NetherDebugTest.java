package net.vibmc.world;
import net.vibmc.world.gen.vanilla.VanillaNetherTerrain;
import net.vibmc.world.storage.WorldStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
class NetherDebugTest {
    @TempDir Path temporaryDirectory;
    @Test void dbg() {
        VanillaNetherTerrain t = new VanillaNetherTerrain(260301L);
        int[][] pts = {{0,31,0},{0,32,0},{5,30,5},{7,25,9},{0,10,0},{8,20,8},{3,70,4}};
        for (int[] p: pts) System.out.println(p[0]+","+p[1]+","+p[2]+" solid="+t.isSolid(p[0],p[1],p[2])+" d="+t.finalDensity(p[0],p[1],p[2]));
        World world = new World(260301L, "dbg", new WorldStorage(temporaryDirectory.resolve("dbg").toString()), WorldEnvironment.NETHER);
        WorldChunk chunk = world.getChunk(0,0);
        System.out.println("block 0,31,0="+chunk.getBlock(0,31,0).getType().getName());
        System.out.println("block 5,30,5="+chunk.getBlock(5,30,5).getType().getName());
    }
}
