package net.vibmc.world;
import com.github.retrooper.packetevents.protocol.world.states.defaulttags.BlockTags;

import net.vibmc.world.storage.WorldStorage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import static org.junit.jupiter.api.Assertions.*;

class NetherVanilla260301ParityTest {
    @TempDir Path temporaryDirectory;
    @Test void chunk00MatchesVanillaDensityShape() {
        World world = new World(260301L, "nether260301",
                new WorldStorage(temporaryDirectory.resolve("nether260301").toString()), WorldEnvironment.NETHER);
        WorldChunk chunk = world.getChunk(0, 0);
        // spot checks from vanilla 26.3
        assertTrue(Blocks.same(chunk.getBlock(0,0,0), Blocks.state("bedrock")));
        assertTrue(Blocks.same(chunk.getBlock(0,1,0), Blocks.state("bedrock")));
        assertTrue(Blocks.same(chunk.getBlock(0,127,0), Blocks.state("bedrock")));
        // lava count should be small, not sea
        int lava=0, air=0, neth=0, bedrock=0;
        for(int y=0;y<128;y++) for(int z=0;z<16;z++) for(int x=0;x<16;x++){
            com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState b=chunk.getBlock(x,y,z);
            if(Blocks.isNamed(b, "lava")) lava++; else if(Blocks.inTag(b, BlockTags.AIR)) air++; else if(Blocks.same(b,Blocks.state("netherrack"))) neth++; else if(Blocks.same(b,Blocks.state("bedrock"))) bedrock++;
        }
        System.out.println("lava="+lava+" air="+air+" neth="+neth+" bedrock="+bedrock);
        // vanilla: lava 16, air 1052, neth 28918, bedrock 1549
        assertTrue(lava < 500, "lava too high: "+lava);
        assertTrue(air > 500, "air too low: "+air);
    }
}
