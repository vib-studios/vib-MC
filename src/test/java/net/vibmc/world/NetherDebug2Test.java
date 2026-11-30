package net.vibmc.world;
import net.vibmc.world.gen.vanilla.VanillaNetherTerrain;
import org.junit.jupiter.api.Test;
class NetherDebug2Test {
    @Test void dbg() {
        VanillaNetherTerrain t = new VanillaNetherTerrain(260301L);
        int[][] pts = {{0,41,0},{0,42,0},{0,43,0},{1,43,0},{8,64,8}};
        for (int[] p: pts) System.out.println(p[0]+","+p[1]+","+p[2]+" solid="+t.isSolid(p[0],p[1],p[2])+" d="+t.finalDensity(p[0],p[1],p[2]));
    }
}
