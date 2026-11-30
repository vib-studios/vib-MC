package net.vibmc.world;

import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.protocol.world.states.enums.Half;
import com.github.retrooper.packetevents.protocol.world.states.enums.Hinge;
import com.github.retrooper.packetevents.protocol.world.states.type.StateTypes;
import net.vibmc.network.packetevents.PacketEventsChunkAdapter;
import net.vibmc.network.packetevents.PacketEventsStateMappings;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PacketEventsStateIdTest {
    @Test
    void legacyStateIdsAreSelected() {
        com.github.retrooper.packetevents.protocol.player.ClientVersion legacy=
                com.github.retrooper.packetevents.protocol.player.ClientVersion.V_1_12_2;
        assertEquals(0, PacketEventsStateMappings.id(Blocks.state("air"), legacy));
        assertEquals(16, PacketEventsStateMappings.id(Blocks.state("stone"), legacy));
        assertEquals(121 << 4, PacketEventsStateMappings.id(Blocks.state("end_stone"), legacy));
        assertEquals(2 << 4, PacketEventsStateMappings.id(Blocks.state("grass_block"), legacy));
        assertEquals(58 << 4, PacketEventsStateMappings.id(Blocks.state("crafting_table"), legacy));
        assertEquals(61 << 4, PacketEventsStateMappings.id(Blocks.state("furnace"), legacy));
    }

    @Test
    void flattenedBlockStateIdsMatchTheTargetRegistry() {
        assertEquals(3051, com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState
                .getDefaultState(ClientVersion.V_1_13,
                        com.github.retrooper.packetevents.protocol.world.states.type.StateTypes.CRAFTING_TABLE).getGlobalId());
        assertEquals(9, com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState
                .getDefaultState(ClientVersion.V_1_13,
                        com.github.retrooper.packetevents.protocol.world.states.type.StateTypes.GRASS_BLOCK).getGlobalId());
        assertEquals(9, com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState
                .getDefaultState(ClientVersion.V_1_14_4,
                        com.github.retrooper.packetevents.protocol.world.states.type.StateTypes.GRASS_BLOCK).getGlobalId());
        assertEquals(3354, com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState
                .getDefaultState(ClientVersion.V_1_14_4,
                        com.github.retrooper.packetevents.protocol.world.states.type.StateTypes.CRAFTING_TABLE).getGlobalId());
        assertEquals(3372, com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState
                .getDefaultState(ClientVersion.V_1_14_4,
                        com.github.retrooper.packetevents.protocol.world.states.type.StateTypes.FURNACE).getGlobalId());
        assertEquals(9,PacketEventsStateMappings.id(Blocks.state("grass_block"),ClientVersion.V_1_13));
        assertEquals(3050,PacketEventsStateMappings.id(Blocks.state("crafting_table"),ClientVersion.V_1_13));
        assertEquals(58 << 4,
                PacketEventsStateMappings.id(Blocks.state("crafting_table"),ClientVersion.V_1_12_2));
    }

    @Test
    void upperDoorHalvesSurviveLegacyAndModernMapping() {
        WrappedBlockState upper = Blocks.state("oak_door").clone();
        upper.setHalf(Half.UPPER);
        upper.setHinge(Hinge.RIGHT);

        WrappedBlockState legacy = PacketEventsStateMappings.state(upper, ClientVersion.V_1_12_2);
        assertEquals(StateTypes.OAK_DOOR, legacy.getType());
        assertEquals(Half.UPPER, legacy.getHalf());
        assertEquals(Hinge.RIGHT, legacy.getHinge());
        assertEquals((64 << 4) | 9, legacy.getGlobalId());
        assertEquals(legacy.getGlobalId(), PacketEventsStateMappings.id(upper, ClientVersion.V_1_12_2));

        WrappedBlockState flattened = PacketEventsStateMappings.state(upper, ClientVersion.V_1_13);
        assertEquals(Half.UPPER, flattened.getHalf());
        assertEquals(Hinge.RIGHT, flattened.getHinge());
        assertEquals(upper.getGlobalId(),
                PacketEventsStateMappings.state(upper, ClientVersion.getLatest()).getGlobalId());
    }

    @Test
    void modernWallConnectionsAreDroppedWithoutLosingTheBlockType() {
        WrappedBlockState wall = Blocks.state("cobblestone_wall").clone();
        wall.setWest(com.github.retrooper.packetevents.protocol.world.states.enums.West.LOW);

        WrappedBlockState legacy = PacketEventsStateMappings.state(wall, ClientVersion.V_1_12_2);
        assertEquals(StateTypes.COBBLESTONE_WALL, legacy.getType());
        assertFalse(legacy.hasProperty(com.github.retrooper.packetevents.protocol.world.states.type.StateValue.WEST));
        assertTrue(PacketEventsStateMappings.id(wall, ClientVersion.V_1_12_2) > 0);
    }

    @Test
    void placedItemTypesPreserveLegacyVariants() {
        com.github.retrooper.packetevents.protocol.world.states.type.StateType carpet=
                com.github.retrooper.packetevents.protocol.item.type.ItemTypes.LIGHT_BLUE_CARPET.getPlacedType();
        assertEquals("light_blue_carpet",carpet.getName());
        com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState lightBlue=
                carpet.createBlockState(ClientVersion.V_1_12_2);
        assertEquals((171<<4)|3,lightBlue.getGlobalId());
        assertEquals((171<<4)|3,PacketEventsStateMappings.id(lightBlue,ClientVersion.V_1_9_3));
        assertEquals((171<<4)|3,PacketEventsStateMappings.id(lightBlue,ClientVersion.V_1_12_1));
        assertEquals(6826,PacketEventsStateMappings.id(lightBlue,ClientVersion.V_1_13));
        assertEquals(7333,PacketEventsStateMappings.id(lightBlue,ClientVersion.V_1_14_4));
        assertEquals(34,PacketEventsStateMappings.id(Blocks.state("water"),ClientVersion.V_1_13));
        assertEquals(34,PacketEventsStateMappings.id(Blocks.state("water"),ClientVersion.V_1_16_2));
        com.github.retrooper.packetevents.protocol.world.states.type.StateType planks=
                com.github.retrooper.packetevents.protocol.item.type.ItemTypes.DARK_OAK_PLANKS.getPlacedType();
        assertEquals((5<<4)|5,planks.createBlockState(ClientVersion.V_1_12_2).getGlobalId());
    }

    @Test
    void packetEventsProvidesVersionedBiomeIds() {
        assertEquals(0, PacketEventsChunkAdapter.biomeId("minecraft:ocean", ClientVersion.V_1_12_2));
        assertEquals(1, PacketEventsChunkAdapter.biomeId("minecraft:plains", ClientVersion.V_1_12_2));
        assertEquals(2, PacketEventsChunkAdapter.biomeId("minecraft:desert", ClientVersion.V_1_12_2));
        assertEquals(4, PacketEventsChunkAdapter.biomeId("minecraft:forest", ClientVersion.V_1_12_2));
        assertEquals(5, PacketEventsChunkAdapter.biomeId("minecraft:taiga", ClientVersion.V_1_12_2));
        assertEquals(8, PacketEventsChunkAdapter.biomeId("minecraft:nether_wastes", ClientVersion.V_1_12_2));
        assertEquals(9, PacketEventsChunkAdapter.biomeId("minecraft:the_end", ClientVersion.V_1_12_2));
        assertEquals(1,PacketEventsChunkAdapter.biomeId("minecraft:plains", ClientVersion.V_1_13));
        assertEquals(38,PacketEventsChunkAdapter.biomeId("minecraft:plains", ClientVersion.V_1_19_4));
    }
}
