package net.vibmc.world.gen.vanilla.structure;

import com.github.retrooper.packetevents.protocol.world.BlockFace;

/** Shared quarter-turn maths for jigsaw pieces and rotation processors. */
public final class StructureRotation {
    private StructureRotation() {}

    public static int normalize(int rotation) {
        return Math.floorMod(rotation, 360);
    }

    public static int[] rotateXZ(int x, int z, int sizeX, int sizeZ, int rotation) {
        switch (normalize(rotation)) {
            case 90: return new int[]{z, sizeX - 1 - x};
            case 180: return new int[]{sizeX - 1 - x, sizeZ - 1 - z};
            case 270: return new int[]{sizeZ - 1 - z, x};
            default: return new int[]{x, z};
        }
    }

    public static BlockFace rotateFacing(BlockFace face, int rotation) {
        if (face == null || face == BlockFace.UP || face == BlockFace.DOWN) return face;
        switch (normalize(rotation)) {
            case 90: return turnRight(face);
            case 180: return turnRight(turnRight(face));
            case 270: return turnLeft(face);
            default: return face;
        }
    }

    private static BlockFace turnRight(BlockFace face) {
        switch (face) {
            case NORTH: return BlockFace.EAST;
            case EAST: return BlockFace.SOUTH;
            case SOUTH: return BlockFace.WEST;
            case WEST: return BlockFace.NORTH;
            default: return face;
        }
    }

    private static BlockFace turnLeft(BlockFace face) {
        switch (face) {
            case NORTH: return BlockFace.WEST;
            case WEST: return BlockFace.SOUTH;
            case SOUTH: return BlockFace.EAST;
            case EAST: return BlockFace.NORTH;
            default: return face;
        }
    }
}
