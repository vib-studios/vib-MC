package net.vibmc.network.packetevents;

import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.protocol.world.states.type.StateType;
import com.github.retrooper.packetevents.protocol.world.states.type.StateTypes;
import java.util.HashMap;
import java.util.Map;
import net.vibmc.world.Blocks;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Regression coverage for the per-wrap block-light emission cache (perf finding #1150). */
class PacketEventsChunkAdapterLightEmissionTest {

    @BeforeAll
    static void bootstrapPacketEvents() {
        PacketEventsRuntime.initialize();
    }

    private static WrappedBlockState state(StateType type) {
        return WrappedBlockState.getDefaultState(PacketEventsStateMappings.STATE_VERSION, type);
    }

    private static WrappedBlockState lit(StateType type) {
        WrappedBlockState result = state(type);
        result.setLit(true);
        return result;
    }

    private static int emission(WrappedBlockState block, Map<Integer, Integer> cache) {
        return PacketEventsChunkAdapter.blockLightEmission(block, cache);
    }

    @Test
    void fixedEmissionStatesMatchExpectedValues() {
        Map<Integer, Integer> cache = new HashMap<>();
        assertEquals(15, emission(state(StateTypes.LAVA), cache));
        assertEquals(15, emission(state(StateTypes.FIRE), cache));
        assertEquals(10, emission(state(StateTypes.SOUL_FIRE), cache));
        assertEquals(15, emission(state(StateTypes.GLOWSTONE), cache));
        assertEquals(15, emission(state(StateTypes.JACK_O_LANTERN), cache));
        assertEquals(15, emission(state(StateTypes.SEA_LANTERN), cache));
        assertEquals(15, emission(state(StateTypes.LANTERN), cache));
        assertEquals(10, emission(state(StateTypes.SOUL_LANTERN), cache));
        assertEquals(15, emission(state(StateTypes.BEACON), cache));
        assertEquals(15, emission(state(StateTypes.END_PORTAL), cache));
        assertEquals(14, emission(state(StateTypes.TORCH), cache));
        assertEquals(14, emission(state(StateTypes.WALL_TORCH), cache));
        assertEquals(10, emission(state(StateTypes.SOUL_TORCH), cache));
        assertEquals(10, emission(state(StateTypes.SOUL_WALL_TORCH), cache));
        assertEquals(11, emission(state(StateTypes.NETHER_PORTAL), cache));
        assertEquals(3, emission(state(StateTypes.MAGMA_BLOCK), cache));
        assertEquals(0, emission(Blocks.state("stone"), cache));
        assertEquals(0, emission(Blocks.state("air"), cache));
    }

    @Test
    void litStatesAndCandlesMatchExpectedValues() {
        Map<Integer, Integer> cache = new HashMap<>();
        assertEquals(13, emission(lit(StateTypes.FURNACE), cache));
        assertEquals(0, emission(state(StateTypes.FURNACE), cache));
        assertEquals(13, emission(lit(StateTypes.SMOKER), cache));
        assertEquals(13, emission(lit(StateTypes.BLAST_FURNACE), cache));
        WrappedBlockState campfire = state(StateTypes.CAMPFIRE);
        campfire.setLit(true);
        assertEquals(15, emission(campfire, cache));
        WrappedBlockState unlitCampfire = state(StateTypes.CAMPFIRE);
        unlitCampfire.setLit(false);
        assertEquals(0, emission(unlitCampfire, cache));
        WrappedBlockState soulCampfire = state(StateTypes.SOUL_CAMPFIRE);
        soulCampfire.setLit(true);
        assertEquals(10, emission(soulCampfire, cache));
        WrappedBlockState unlitSoulCampfire = state(StateTypes.SOUL_CAMPFIRE);
        unlitSoulCampfire.setLit(false);
        assertEquals(0, emission(unlitSoulCampfire, cache));
        assertEquals(9, emission(lit(StateTypes.REDSTONE_ORE), cache));
        assertEquals(9, emission(lit(StateTypes.DEEPSLATE_REDSTONE_ORE), cache));
        assertEquals(7, emission(lit(StateTypes.REDSTONE_TORCH), cache));
        assertEquals(7, emission(lit(StateTypes.REDSTONE_WALL_TORCH), cache));
        assertEquals(15, emission(lit(StateTypes.REDSTONE_LAMP), cache));

        WrappedBlockState candle = state(StateTypes.CANDLE);
        candle.setLit(true);
        candle.setCandles(3);
        assertEquals(9, emission(candle, cache));
        assertEquals(0, emission(state(StateTypes.CANDLE), cache));
    }

    @Test
    void repeatedStatesUseTheCacheAndKeepTheSameValue() {
        Map<Integer, Integer> cache = new HashMap<>();
        WrappedBlockState stone = Blocks.state("stone");
        assertEquals(0, emission(stone, cache));
        assertTrue(cache.containsKey(stone.getGlobalId()));
        assertEquals(0, emission(state(StateTypes.STONE), cache));
        assertEquals(1, cache.size());

        WrappedBlockState glowstone = state(StateTypes.GLOWSTONE);
        assertEquals(15, emission(glowstone, cache));
        assertEquals(2, cache.size());
        assertEquals(15, emission(glowstone, cache));
        assertEquals(2, cache.size());
    }
}
