package dev.mw.fbbluemap.shape;

/**
 * The visible surface of one framed block state, as flat quads on a 1/16 grid, ready to be turned into model
 * elements. Faces between filled cells are left out, so a stair or a slope is only its outer skin.
 * <p>
 * Each quad is {@link #STRIDE} ints in {@link #quads()}: direction ({@link #DOWN} .. {@link #EAST}), part (0 or
 * 1, which camo it wears), then minX, minY, minZ, maxX, maxY, maxZ in pixels (the quad is flat along its
 * direction's axis), and 1 if it lies on the block's boundary (so a full neighbour can hide it), else 0.
 *
 * @param quads     see above
 * @param fullCube  the block fills its whole space, so it can hide its neighbours' faces
 * @param partCount 1, or 2 for a framed double block whose two parts have different shapes
 */
public record FramedGeometry(int[] quads, boolean fullCube, int partCount)
{
    public static final int STRIDE = 9;

    public static final int DOWN = 0, UP = 1, NORTH = 2, SOUTH = 3, WEST = 4, EAST = 5;
    public static final String[] DIRECTION_NAMES = { "down", "up", "north", "south", "west", "east" };

    public int quadCount()
    {
        return quads.length / STRIDE;
    }
}
