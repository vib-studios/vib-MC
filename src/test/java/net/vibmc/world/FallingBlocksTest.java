package net.vibmc.world;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The explicit FallingBlock family registry must not be replaced by broad tags. */
class FallingBlocksTest {
    @Test
    void vanillaFallingFamiliesAreRecognised() {
        for (String name : new String[]{
                "sand", "red_sand", "suspicious_sand", "suspicious_gravel", "gravel",
                "anvil", "chipped_anvil", "damaged_anvil", "dragon_egg", "scaffolding",
                "pointed_dripstone", "white_concrete_powder", "cyan_concrete_powder",
                "black_concrete_powder"}) {
            assertTrue(FallingBlocks.isFalling(Blocks.state(name)), name + " must fall");
        }
    }

    @Test
    void solidTagsAloneDoNotMakeBlocksFall() {
        for (String name : new String[]{"stone", "oak_leaves", "dirt", "water", "tnt", "poppy"}) {
            assertFalse(FallingBlocks.isFalling(Blocks.state(name)), name + " must not fall");
        }
    }

    @Test
    void concretePowderHardensToItsConcreteCounterpart() {
        assertTrue(Blocks.same(FallingBlocks.hardened(Blocks.state("red_concrete_powder")),
                Blocks.state("red_concrete")));
    }
}
