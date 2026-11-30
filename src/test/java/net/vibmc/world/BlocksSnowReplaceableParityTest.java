package net.vibmc.world;
import com.github.retrooper.packetevents.protocol.world.states.defaulttags.BlockTags;

import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BlocksSnowReplaceableParityTest {

    @Test
    void singleLayerSnowIsReplaceableButNotSolid() {
        WrappedBlockState snow = Blocks.state("snow");
        assertTrue(Blocks.inTag(snow, BlockTags.REPLACEABLE), "single snow layer should be replaceable");
        assertFalse(blocksMovement(snow), "single snow layer should not be solid support");
    }

    @Test
    void snowBlockRemainsSolidAndNonReplaceable() {
        WrappedBlockState snowBlock = Blocks.state("snow_block");
        assertFalse(Blocks.inTag(snowBlock, BlockTags.REPLACEABLE), "snow block should not be replaceable");
        assertTrue(blocksMovement(snowBlock), "snow block should remain solid");
    }

    private static boolean blocksMovement(WrappedBlockState state) {
        return state != null && state.getType() != null && state.getType().isBlocking();
    }

}
