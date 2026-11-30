package net.vibmc.network.packetevents;

import com.github.retrooper.packetevents.protocol.player.ClientVersion;
import com.github.retrooper.packetevents.protocol.world.chunk.BaseChunk;
import com.github.retrooper.packetevents.protocol.world.chunk.Column;
import com.github.retrooper.packetevents.protocol.world.chunk.NibbleArray3d;
import com.github.retrooper.packetevents.protocol.world.chunk.TileEntity;
import com.github.retrooper.packetevents.protocol.world.chunk.LightData;
import com.github.retrooper.packetevents.protocol.world.chunk.impl.v1_16.Chunk_v1_9;
import com.github.retrooper.packetevents.protocol.world.chunk.impl.v_1_18.Chunk_v1_18;
import com.github.retrooper.packetevents.protocol.nbt.NBTCompound;
import com.github.retrooper.packetevents.protocol.nbt.NBTInt;
import com.github.retrooper.packetevents.protocol.nbt.NBTLongArray;
import com.github.retrooper.packetevents.protocol.nbt.NBTString;
import java.util.BitSet;
import com.github.retrooper.packetevents.protocol.world.chunk.impl.v1_8.Chunk_v1_8;
import com.github.retrooper.packetevents.protocol.world.chunk.palette.PaletteType;
import com.github.retrooper.packetevents.protocol.world.chunk.palette.Palette;
import com.github.retrooper.packetevents.protocol.world.chunk.palette.ListPalette;
import com.github.retrooper.packetevents.protocol.world.chunk.palette.MapPalette;
import com.github.retrooper.packetevents.protocol.world.chunk.palette.DataPalette;
import com.github.retrooper.packetevents.protocol.world.chunk.storage.LegacyFlexibleStorage;
import com.github.retrooper.packetevents.protocol.world.chunk.storage.BitStorage;
import java.util.LinkedHashSet;
import java.util.Set;
import com.github.retrooper.packetevents.protocol.world.states.WrappedBlockState;
import com.github.retrooper.packetevents.protocol.world.biome.Biome;
import com.github.retrooper.packetevents.protocol.world.biome.Biomes;
import com.github.retrooper.packetevents.wrapper.play.server.WrapperPlayServerChunkData;
import net.vibmc.world.Blocks;
import net.vibmc.world.WorldChunk;
import net.vibmc.world.WorldEnvironment;


/** Converts server-owned chunks into a Column matching one connection's PacketEvents wire model. */
public final class PacketEventsChunkAdapter {
    private PacketEventsChunkAdapter() {}

    public static WrapperPlayServerChunkData wrap(WorldChunk source) {
        return wrap(source, ClientVersion.V_1_12_2);
    }

    public static WrapperPlayServerChunkData wrap(WorldChunk source, ClientVersion version) {
        boolean modern18 = version.isNewerThanOrEquals(ClientVersion.V_1_18);
        boolean legacy18 = version.isOlderThanOrEquals(ClientVersion.V_1_8);
        boolean legacyPalette = !legacy18 && version.isOlderThan(ClientVersion.V_1_16);
        boolean separateLight = version.isNewerThanOrEquals(ClientVersion.V_1_14);
        int minY = source.world().getMinY();
        int maxY = source.world().getMaxY();
        int sectionCount = (maxY - minY) / 16;
        BaseChunk[] sections = modern18 ? new Chunk_v1_18[sectionCount]
                : legacy18 ? new Chunk_v1_8[sectionCount] : new BaseChunk[sectionCount];
        boolean skylight = source.world().environment() == WorldEnvironment.OVERWORLD;
        int baseX = source.chunkX() * 16;
        int baseZ = source.chunkZ() * 16;
        int[] highest = new int[256];
        Biome[] columnBiomes = new Biome[256];
        boolean needHighest = skylight || modern18;
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int idx = z * 16 + x;
                int worldX = baseX + x;
                int worldZ = baseZ + z;
                if (needHighest) highest[idx] = source.world().getHighestBlockY(worldX, worldZ);
                columnBiomes[idx] = source.world().biomeAt(worldX, worldZ);
            }
        }
        // Modern sections all sample the same 4x4 column quart cells; resolve their
        // protocol IDs once instead of repeating the lookup for every Y quart/section.
        int[] quartBiomeIds = null;
        if (modern18) {
            quartBiomeIds = new int[16];
            for (int quartZ = 0; quartZ < 4; quartZ++) {
                for (int quartX = 0; quartX < 4; quartX++) {
                    int idx = (quartZ * 4 + 2) * 16 + quartX * 4 + 2;
                    quartBiomeIds[quartZ * 4 + quartX] = getBiomeId(columnBiomes[idx], version);
                }
            }
        }
        byte[][] skyLightLayers = new byte[sectionCount + 2][];
        byte[][] blockLightLayers = new byte[sectionCount + 2][];
        // One cache per wrap: block-light emission depends only on the state's global id.
        java.util.Map<Integer, Integer> emissionCache = new java.util.HashMap<>();

        for (int section = 0; section < sectionCount; section++) {
            NibbleArray3d blockLight = new NibbleArray3d(4096);
            NibbleArray3d skyLight = skylight ? new NibbleArray3d(4096) : null;
            BaseChunk target;
            if (modern18) {
                target = createModernPaletteSection(source, section, minY, version, quartBiomeIds);
            } else if (legacy18) {
                target = new Chunk_v1_8(new com.github.retrooper.packetevents.protocol.world.chunk.ShortArray3d(4096), blockLight, skyLight);
            } else if (legacyPalette) {
                target = createLegacyPaletteSection(source, section, minY, version);
            } else {
                Chunk_v1_9 paletteSection = new Chunk_v1_9(0, PaletteType.CHUNK.create());
                paletteSection.set(0, 0, 0, PacketEventsStateMappings.id(Blocks.state("air"), version));
                target = paletteSection;
            }
            boolean containsBlocks = false;
            boolean hasSkyLight = false;
            boolean hasBlockLight = false;
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                int worldY = minY + section * 16 + y;
                WrappedBlockState block = source.getBlock(x, worldY, z);
                if (!legacyPalette && !modern18) {
                    target.set(x, y, z, PacketEventsStateMappings.id(block, version));
                }
                if (!Blocks.same(block, Blocks.state("air"))) containsBlocks = true;
                int emission = blockLightEmission(block, emissionCache);
                if (emission > 0) {
                    blockLight.set(x, y, z, emission);
                    hasBlockLight = true;
                }
                if (skyLight != null && worldY >= highest[z*16+x]) {
                    skyLight.set(x, y, z, 15);
                    hasSkyLight = true;
                }
            }
            if (separateLight) {
                int layer = section + 1;
                if (hasBlockLight) blockLightLayers[layer] = blockLight.getData();
                if (skylight && hasSkyLight) skyLightLayers[layer] = skyLight.getData();
            }
            if (!modern18 && !containsBlocks) continue;
            if (target instanceof Chunk_v1_9) {
                Chunk_v1_9 paletteSection = (Chunk_v1_9) target;
                boolean inlineLight = !separateLight;
                paletteSection.setBlockLight(inlineLight ? blockLight : null);
                paletteSection.setSkyLight(inlineLight ? skyLight : null);
            }
            sections[section] = target;
        }

        TileEntity[] tileEntities = tileEntities(source, version);
        Column column;
        if (modern18) {
            NBTCompound heightmaps=new NBTCompound();
            long[] heights=heightmap(highest, minY);
            heightmaps.setTag("MOTION_BLOCKING",new NBTLongArray(heights));
            heightmaps.setTag("WORLD_SURFACE",new NBTLongArray(heights.clone()));
            column=new Column(source.chunkX(),source.chunkZ(),true,sections,tileEntities,heightmaps);
            return new WrapperPlayServerChunkData(column,lightData(skylight, skyLightLayers, blockLightLayers));
        } else if (version.isOlderThan(ClientVersion.V_1_13)) {
            byte[] biomes = new byte[256];
            for (int i = 0; i < 256; i++) {
                biomes[i] = (byte) getBiomeId(columnBiomes[i], version);
            }
            column = new Column(source.chunkX(), source.chunkZ(), true, sections, tileEntities, biomes);
        } else {
            int biomeCount = version.isNewerThanOrEquals(ClientVersion.V_1_15) ? 1024 : 256;
            int[] biomes = new int[biomeCount];
            for (int index = 0; index < biomeCount; index++) {
                int x, z;
                if (biomeCount == 1024) {
                    x = (index & 3) * 4 + 2;
                    z = ((index >> 2) & 3) * 4 + 2;
                } else {
                    x = index & 15;
                    z = (index >> 4) & 15;
                }
                biomes[index] = getBiomeId(columnBiomes[z * 16 + x], version);
            }
            column = new Column(source.chunkX(), source.chunkZ(), true, sections, tileEntities, biomes);
        }
        if (separateLight) {
            return new WrapperPlayServerChunkData(column, lightData(skylight, skyLightLayers, blockLightLayers));
        }
        return new WrapperPlayServerChunkData(column);
    }

    /** Builds modern palettes at final size so 17-state sections never pass through PE resize logic. */
    private static Chunk_v1_18 createModernPaletteSection(WorldChunk source, int section, int minY,
                                                           ClientVersion version, int[] quartBiomeIds){
        int[] blocks=new int[4096];Set<Integer> blockStates=new LinkedHashSet<>();
        blockStates.add(PacketEventsStateMappings.id(Blocks.state("air"),version));int blockCount=0;int fluidCount=0;
        for(int y=0;y<16;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++){
            int worldY = minY + section * 16 + y;
            WrappedBlockState sourceState=source.getBlock(x, worldY, z);
            int state=PacketEventsStateMappings.id(sourceState,version),index=(y*16+z)*16+x;
            blocks[index]=state;blockStates.add(state);
            if(!Blocks.same(sourceState,Blocks.state("air")))blockCount++;
            try {
                if (sourceState.isFluid()) fluidCount++;
            } catch (Throwable ignored) {
            }
        }
        DataPalette blockPalette=createModernPalette(blocks,blockStates,4);

        int[] biomeValues=new int[64];Set<Integer> biomeStates=new LinkedHashSet<>();int i=0;
        for(int y=0;y<4;y++)for(int z=0;z<4;z++)for(int x=0;x<4;x++){
            int id=quartBiomeIds[z * 4 + x];
            biomeValues[i++]=id;biomeStates.add(id);
        }
        DataPalette biomePalette=createModernPalette(biomeValues,biomeStates,1);
        if (version.isNewerThanOrEquals(ClientVersion.V_26_1)) {
            return new Chunk_v1_18(version, blockCount, fluidCount, blockPalette, biomePalette);
        } else {
            return new Chunk_v1_18(version, blockCount, blockPalette, biomePalette);
        }
    }

    private static DataPalette createModernPalette(int[] values,Set<Integer> unique,int minimumBits){
        int bits=minimumBits;while((1<<bits)<unique.size())bits++;
        if(bits>8)throw new IllegalArgumentException("Modern indirect palette exceeds 256 states: "+unique.size());
        Palette palette;
        if (unique.size() == 1 && minimumBits == 1) {
            bits = 0;
        }
        if (bits == 0) {
            int single = unique.iterator().next();
            Palette singleton = new com.github.retrooper.packetevents.protocol.world.chunk.palette.SingletonPalette(single);
            return new DataPalette(singleton, null, values.length==64?PaletteType.BIOME:PaletteType.CHUNK);
        }
        palette=bits<=4?new ListPalette(bits):new MapPalette(bits);
        for(int state:unique)palette.stateToId(state);
        BitStorage storage=new BitStorage(bits,values.length);
        for(int index=0;index<values.length;index++)storage.set(index,palette.stateToId(values[index]));
        return new DataPalette(palette,storage,values.length==64?PaletteType.BIOME:PaletteType.CHUNK);
    }

    /** Builds pre-1.16 palettes at their final size so PE never replaces legacy packing with BitStorage. */
    private static Chunk_v1_9 createLegacyPaletteSection(WorldChunk source,int section,int minY,
                                                          ClientVersion version){
        int[] states=new int[4096];
        Set<Integer> unique=new LinkedHashSet<>();
        unique.add(PacketEventsStateMappings.id(Blocks.state("air"),version));
        for(int y=0;y<16;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++){
            int index=(y*16+z)*16+x;
            int worldY = minY + section * 16 + y;
            int state=PacketEventsStateMappings.id(source.getBlock(x, worldY, z),version);
            states[index]=state;unique.add(state);
        }
        if(unique.size()>256)throw new IllegalArgumentException(
                "Pre-1.16 section palette exceeds 256 unique states: "+unique.size());
        int bits=4;while((1<<bits)<unique.size())bits++;
        Palette palette=bits<=4?new ListPalette(4):new MapPalette(bits);
        for(int state:unique)palette.stateToId(state);
        LegacyFlexibleStorage storage=new LegacyFlexibleStorage(bits,4096);
        for(int index=0;index<states.length;index++)storage.set(index,palette.stateToId(states[index]));
        return new Chunk_v1_9(Integer.MAX_VALUE,new DataPalette(palette,storage,PaletteType.CHUNK));
    }

    private static long[] heightmap(int[] highest, int minY){
        int bits=9,valuesPerLong=64/bits;
        long[] data=new long[(256+valuesPerLong-1)/valuesPerLong];
        for(int index=0;index<256;index++){
            long value=(long)(highest[index] - minY + 1);
            if (value < 0) value = 0;
            int longIndex=index/valuesPerLong,offset=(index%valuesPerLong)*bits;
            data[longIndex]|=value<<offset;
        }
        return data;
    }

    private static LightData lightData(boolean skylight, byte[][] skyLightLayers, byte[][] blockLightLayers) {
        final int layers = blockLightLayers.length;
        BitSet skyMask = new BitSet(layers), blockMask = new BitSet(layers);
        BitSet emptySky = new BitSet(layers), emptyBlock = new BitSet(layers);
        java.util.List<byte[]> skyArrays = new java.util.ArrayList<>();
        java.util.List<byte[]> blockArrays = new java.util.ArrayList<>();
        for (int i = 0; i < layers; i++) {
            byte[] block = blockLightLayers[i];
            if (block == null) emptyBlock.set(i);
            else {
                blockMask.set(i);
                blockArrays.add(block);
            }
            if (!skylight) {
                emptySky.set(i);
                continue;
            }
            byte[] sky = skyLightLayers[i];
            if (sky == null) emptySky.set(i);
            else {
                skyMask.set(i);
                skyArrays.add(sky);
            }
        }
        return new LightData(true, blockMask, skyMask, emptyBlock, emptySky,
                skyArrays.size(), blockArrays.size(),
                skyArrays.toArray(new byte[0][]), blockArrays.toArray(new byte[0][]));
    }

    private static TileEntity[] tileEntities(WorldChunk source, ClientVersion version) {
        net.vibmc.world.BlockEntities entities = source.world().blockEntities();
        if (entities == null) return new TileEntity[0];
        java.util.List<TileEntity> list = new java.util.ArrayList<>();
        for (java.util.Map.Entry<Long, net.vibmc.world.Furnace> entry : entities.allFurnaces().entrySet()) {
            long pos = entry.getKey();
            int x = net.vibmc.world.BlockEntities.unpackX(pos);
            int y = net.vibmc.world.BlockEntities.unpackY(pos);
            int z = net.vibmc.world.BlockEntities.unpackZ(pos);
            if ((x >> 4) != source.chunkX() || (z >> 4) != source.chunkZ()) continue;
            WrappedBlockState block = source.getBlock(x & 15, y, z & 15);
            if (!Blocks.isNamed(block, "furnace")) continue;
            list.add(tileEntity(x, y, z, furnaceNbt(x, y, z, entry.getValue()), "minecraft:furnace", version));
        }
        for (java.util.Map.Entry<Long, net.vibmc.inventory.Inventory> entry : entities.all().entrySet()) {
            long pos = entry.getKey();
            int x = net.vibmc.world.BlockEntities.unpackX(pos);
            int y = net.vibmc.world.BlockEntities.unpackY(pos);
            int z = net.vibmc.world.BlockEntities.unpackZ(pos);
            if ((x >> 4) != source.chunkX() || (z >> 4) != source.chunkZ()) continue;
            WrappedBlockState block = source.getBlock(x & 15, y, z & 15);
            if (Blocks.isNamed(block, "chest")) {
                list.add(tileEntity(x, y, z, chestNbt(x, y, z), "minecraft:chest", version));
            }
        }
        return list.toArray(new TileEntity[0]);
    }

    private static NBTCompound chestNbt(int x, int y, int z) {
        NBTCompound nbt = new NBTCompound();
        nbt.setTag("id", new NBTString("minecraft:chest"));
        nbt.setTag("x", new NBTInt(x));
        nbt.setTag("y", new NBTInt(y));
        nbt.setTag("z", new NBTInt(z));
        return nbt;
    }

    private static TileEntity tileEntity(int x, int y, int z, NBTCompound nbt, String id, ClientVersion version) {
        if (version.isNewerThanOrEquals(ClientVersion.V_1_18)) {
            byte packed = (byte) (((x & 15) << 4) | (z & 15));
            int typeId = com.github.retrooper.packetevents.protocol.world.blockentity.BlockEntityTypes.getByName(id).getId(version);
            return new TileEntity(packed, (short) y, typeId, nbt);
        }
        return new TileEntity(nbt);
    }

    private static NBTCompound furnaceNbt(int x, int y, int z, net.vibmc.world.Furnace furnace) {
        NBTCompound nbt = new NBTCompound();
        nbt.setTag("id", new NBTString("minecraft:furnace"));
        nbt.setTag("x", new NBTInt(x));
        nbt.setTag("y", new NBTInt(y));
        nbt.setTag("z", new NBTInt(z));
        nbt.setTag("BurnTime", new com.github.retrooper.packetevents.protocol.nbt.NBTShort((short) Math.max(0, furnace.burnTime())));
        nbt.setTag("CookTime", new com.github.retrooper.packetevents.protocol.nbt.NBTShort((short) Math.max(0, furnace.cookTime())));
        nbt.setTag("CookTimeTotal", new com.github.retrooper.packetevents.protocol.nbt.NBTShort((short) 200));
        return nbt;
    }

    /** Cached per wrap so repeated states never re-run the type/property comparison chain. */
    static int blockLightEmission(WrappedBlockState state, java.util.Map<Integer, Integer> cache) {
        if (state == null) return 0;
        int globalId = state.getGlobalId();
        Integer cached = cache.get(globalId);
        if (cached != null) return cached;
        int emission = computeBlockLightEmission(state);
        cache.put(globalId, emission);
        return emission;
    }

    private static int computeBlockLightEmission(WrappedBlockState state) {
        com.github.retrooper.packetevents.protocol.world.states.type.StateType type = state.getType();
        boolean lit = hasLit(state) && state.isLit();
        if (Blocks.isNamed(state, "lava")
                || Blocks.isNamed(state, "fire")
                || Blocks.isNamed(state, "glowstone")
                || Blocks.isNamed(state, "jack_o_lantern")
                || Blocks.isNamed(state, "sea_lantern")
                || Blocks.isNamed(state, "lantern")
                || Blocks.isNamed(state, "beacon")
                || Blocks.isNamed(state, "end_portal")) return 15;
        if (Blocks.isNamed(state, "soul_fire")
                || Blocks.isNamed(state, "soul_lantern")) return 10;
        if (Blocks.isNamed(state, "campfire")) return lit ? 15 : 0;
        if (Blocks.isNamed(state, "soul_campfire")) return lit ? 10 : 0;
        if (Blocks.isNamed(state, "torch")
                || Blocks.isNamed(state, "wall_torch")) return 14;
        if (Blocks.isNamed(state, "soul_torch")
                || Blocks.isNamed(state, "soul_wall_torch")) return 10;
        if (Blocks.isNamed(state, "furnace")
                || Blocks.isNamed(state, "smoker")
                || Blocks.isNamed(state, "blast_furnace")) return lit ? 13 : 0;
        if (Blocks.isNamed(state, "nether_portal")) return 11;
        if (Blocks.isNamed(state, "redstone_ore")
                || Blocks.isNamed(state, "deepslate_redstone_ore")) return lit ? 9 : 0;
        if (Blocks.isNamed(state, "redstone_torch")
                || Blocks.isNamed(state, "redstone_wall_torch")) return lit ? 7 : 0;
        if (Blocks.isNamed(state, "redstone_lamp")) return lit ? 15 : 0;
        if (isCandle(type)) return lit ? candleLight(state) : 0;
        if (Blocks.isNamed(state, "magma_block")) return 3;
        return 0;
    }

    private static boolean hasLit(WrappedBlockState state) {
        try {
            return state.hasProperty(com.github.retrooper.packetevents.protocol.world.states.type.StateValue.LIT);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean isCandle(com.github.retrooper.packetevents.protocol.world.states.type.StateType type) {
        if (type == null) return false;
        String name = type.getName().toString();
        return name.contains("candle");
    }

    private static int candleLight(WrappedBlockState state) {
        try {
            if (state.hasProperty(com.github.retrooper.packetevents.protocol.world.states.type.StateValue.CANDLES)) {
                int candles = Math.max(1, Math.min(4, state.getCandles()));
                return 3 * candles;
            }
        } catch (Throwable ignored) {}
        return 3;
    }

    public static int getBiomeId(Biome biome, ClientVersion version) {
        if (biome == null) {
            return Biomes.PLAINS.getId(version);
        }
        int id = biome.getId(version);
        // Fallback for nether_wastes on pre-1.16 where it was called "nether"
        if (id < 0 && Biomes.NETHER_WASTES.equals(biome) && version.isOlderThan(ClientVersion.V_1_16)) {
            id = Biomes.NETHER.getId(version);
        }
        if (id < 0) {
            int fallback = Biomes.PLAINS.getId(version);
            if (fallback >= 0) return fallback;
            throw new IllegalArgumentException(
                    "Biome " + biome.getName() + " has no ID in " + version.getReleaseName());
        }
        return id;
    }

    /** Legacy string-based lookup – kept for tests, delegates to PE registry */
    public static int biomeId(String biomeName, ClientVersion version) {
        Biome target = Biomes.getRegistry().getByName(version, biomeName);
        if (target == null && "minecraft:nether_wastes".equals(biomeName)
                && version.isOlderThan(ClientVersion.V_1_16)) {
            target = Biomes.NETHER;
        }
        if (target == null) throw new IllegalArgumentException(
                "Biome "+biomeName+" does not exist in "+version.getReleaseName());
        return getBiomeId(target, version);
    }

}
