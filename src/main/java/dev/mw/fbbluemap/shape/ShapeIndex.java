package dev.mw.fbbluemap.shape;

import dev.mw.fbbluemap.FBBlueMap;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Tuple;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;
import xfacthd.framedblocks.api.block.IFramedBlock;
import xfacthd.framedblocks.common.block.AbstractFramedDoubleBlock;

import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Turns framed block states (and Create's copycats) into their real shape. FramedBlocks builds its shapes in code
 * (its block models are all plain cubes), Create's copycats too (their block models are empty), so the shape is
 * taken from the block's outline, which exists on the server too: every orientation and variant comes out at its
 * real size and place (slopes as FramedBlocks' stepped outline).
 * <p>
 * Called from BlueMap's render threads. Block shapes are fixed per state, so this only reads game data that
 * never changes after startup.
 */
public final class ShapeIndex
{
    private static final int SIZE = 16;
    private static final Map<String, Optional<FramedGeometry>> CACHE = new ConcurrentHashMap<>();
    private static final AtomicBoolean FAILURE_LOGGED = new AtomicBoolean();

    /**
     * @param blockId    the block's id, like {@code framedblocks:framed_slab}
     * @param properties its state properties, as BlueMap read them from the world (lower case)
     * @param key        a string naming this state, for the cache
     * @return The shape, or null if the block isn't a framed block or has no shape
     */
    @Nullable
    public static FramedGeometry geometry(String blockId, Map<String, String> properties, String key)
    {
        return CACHE.computeIfAbsent(key, k -> Optional.ofNullable(compute(blockId, properties))).orElse(null);
    }

    @Nullable
    private static FramedGeometry compute(String blockId, Map<String, String> properties)
    {
        try
        {
            BlockState state = toState(blockId, properties);
            if (state == null || !(state.getBlock() instanceof IFramedBlock || isCopycat(state.getBlock())))
            {
                return null;
            }
            return voxelize(state);
        }
        catch (RuntimeException e)
        {
            if (!FAILURE_LOGGED.getAndSet(true))
            {
                FBBlueMap.LOGGER.warn("Couldn't work out the shape of {}{} (logged once)", blockId, properties, e);
            }
            return null;
        }
    }

    /** Create's copycats (and Create Connected's, made the same way), without linking to Create */
    private static boolean isCopycat(Block block)
    {
        for (Class<?> type = block.getClass(); type != null && type != Block.class; type = type.getSuperclass())
        {
            if (type.getName().equals("com.simibubi.create.content.decoration.copycat.CopycatBlock"))
            {
                return true;
            }
        }
        return false;
    }

    @Nullable
    private static BlockState toState(String blockId, Map<String, String> properties)
    {
        ResourceLocation id = ResourceLocation.tryParse(blockId);
        if (id == null || !ForgeRegistries.BLOCKS.containsKey(id))
        {
            return null;
        }
        Block block = ForgeRegistries.BLOCKS.getValue(id);
        if (block == null)
        {
            return null;
        }
        BlockState state = block.defaultBlockState();
        for (Map.Entry<String, String> entry : properties.entrySet())
        {
            Property<?> property = block.getStateDefinition().getProperty(entry.getKey());
            if (property != null)
            {
                state = withValue(state, property, entry.getValue());
            }
        }
        return state;
    }

    private static <T extends Comparable<T>> BlockState withValue(BlockState state, Property<T> property, String value)
    {
        return property.getValue(value).map(v -> state.setValue(property, v)).orElse(state);
    }

    /** @return The quads of the block's outline, with each part of a double block on its own, or null if empty */
    @Nullable
    private static FramedGeometry voxelize(BlockState state)
    {
        VoxelShape outline = state.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        if (outline.isEmpty())
        {
            return null;
        }

        // Per cell: 0 empty, else 1 + the part (camo) it belongs to
        byte[] cells = new byte[SIZE * SIZE * SIZE];
        int partCount = 1;
        VoxelShape[] parts = doubleBlockParts(state, outline);
        if (parts != null)
        {
            // Where the parts overlap, the first one wins
            fill(cells, parts[0], (byte) 1);
            fill(cells, parts[1], (byte) 2);
            partCount = 2;
        }
        else
        {
            fill(cells, outline, (byte) 1);
        }

        boolean full = true;
        boolean onePart = true;
        for (byte cell : cells)
        {
            if (cell == 0)
            {
                full = false;
            }
            else if (cell != cells[0])
            {
                onePart = false;
            }
        }
        if (full && onePart)
        {
            // A plain cube: one quad per side, each covering the whole side
            int part = cells[0] - 1;
            int[] quads = new int[6 * FramedGeometry.STRIDE];
            for (int dir = 0; dir < 6; dir++)
            {
                int plane = isPositive(dir) ? SIZE : 0;
                int axis = axisOf(dir);
                int[] min = { 0, 0, 0 };
                int[] max = { SIZE, SIZE, SIZE };
                min[axis] = plane;
                max[axis] = plane;
                putQuad(quads, dir, dir, part, min, max, true);
            }
            return new FramedGeometry(quads, true, 1);
        }

        int[] quads = mesh(cells);
        return quads.length == 0 ? null : new FramedGeometry(quads, full, partCount);
    }

    /**
     * For a framed double block (two camos): the shapes of its two parts, each cut to the block's own outline.
     * Null for other blocks, and for double blocks whose parts can't be told apart (both cover everything).
     * FramedBlocks 6 (1.19.2) keeps the two part states of every double block state in one table.
     */
    @Nullable
    private static VoxelShape[] doubleBlockParts(BlockState state, VoxelShape outline)
    {
        if (!(state.getBlock() instanceof AbstractFramedDoubleBlock))
        {
            return null;
        }
        try
        {
            Tuple<BlockState, BlockState> pair = AbstractFramedDoubleBlock.getStatePair(state);
            VoxelShape one = Shapes.join(outline, pair.getA().getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO), BooleanOp.AND);
            VoxelShape two = Shapes.join(outline, pair.getB().getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO), BooleanOp.AND);
            boolean oneIsAll = !Shapes.joinIsNotEmpty(outline, one, BooleanOp.ONLY_FIRST);
            boolean twoIsAll = !Shapes.joinIsNotEmpty(outline, two, BooleanOp.ONLY_FIRST);
            if (one.isEmpty() || two.isEmpty() || (oneIsAll && twoIsAll))
            {
                return null;
            }
            return new VoxelShape[] { one, two };
        }
        catch (RuntimeException e)
        {
            return null;
        }
    }

    private static void fill(byte[] cells, VoxelShape shape, byte value)
    {
        for (AABB box : shape.toAabbs())
        {
            int x0 = px(box.minX), y0 = px(box.minY), z0 = px(box.minZ);
            int x1 = px(box.maxX), y1 = px(box.maxY), z1 = px(box.maxZ);
            // Keep boxes thinner than half a pixel (boards, plates) at one pixel instead of losing them
            if (x1 == x0 && box.maxX > box.minX) { if (x1 < SIZE) x1++; else x0--; }
            if (y1 == y0 && box.maxY > box.minY) { if (y1 < SIZE) y1++; else y0--; }
            if (z1 == z0 && box.maxZ > box.minZ) { if (z1 < SIZE) z1++; else z0--; }
            for (int x = x0; x < x1; x++)
            {
                for (int y = y0; y < y1; y++)
                {
                    for (int z = z0; z < z1; z++)
                    {
                        int i = index(x, y, z);
                        if (cells[i] == 0)
                        {
                            cells[i] = value;
                        }
                    }
                }
            }
        }
    }

    /**
     * Greedy meshing: per side direction and per slice, the cells whose side is visible (the next cell that
     * way is empty, or outside the block) are merged into as few rectangles as possible, per part.
     */
    private static int[] mesh(byte[] cells)
    {
        IntList out = new IntList();
        byte[] mask = new byte[SIZE * SIZE];
        int[] pos = new int[3];
        int[] min = new int[3];
        int[] max = new int[3];

        for (int dir = 0; dir < 6; dir++)
        {
            int axis = axisOf(dir);
            int u = (axis + 1) % 3;
            int v = (axis + 2) % 3;
            int step = isPositive(dir) ? 1 : -1;

            for (int slice = 0; slice < SIZE; slice++)
            {
                int neighbour = slice + step;
                boolean boundary = neighbour < 0 || neighbour >= SIZE;

                for (int b = 0; b < SIZE; b++)
                {
                    for (int a = 0; a < SIZE; a++)
                    {
                        pos[axis] = slice;
                        pos[u] = a;
                        pos[v] = b;
                        byte cell = cells[index(pos[0], pos[1], pos[2])];
                        byte visible = 0;
                        if (cell != 0)
                        {
                            if (boundary)
                            {
                                visible = cell;
                            }
                            else
                            {
                                pos[axis] = neighbour;
                                if (cells[index(pos[0], pos[1], pos[2])] == 0)
                                {
                                    visible = cell;
                                }
                            }
                        }
                        mask[a + b * SIZE] = visible;
                    }
                }

                int plane = isPositive(dir) ? slice + 1 : slice;
                for (int b = 0; b < SIZE; b++)
                {
                    for (int a = 0; a < SIZE; )
                    {
                        byte value = mask[a + b * SIZE];
                        if (value == 0)
                        {
                            a++;
                            continue;
                        }
                        int width = 1;
                        while (a + width < SIZE && mask[a + width + b * SIZE] == value)
                        {
                            width++;
                        }
                        int height = 1;
                        grow:
                        while (b + height < SIZE)
                        {
                            for (int k = 0; k < width; k++)
                            {
                                if (mask[a + k + (b + height) * SIZE] != value)
                                {
                                    break grow;
                                }
                            }
                            height++;
                        }
                        for (int h = 0; h < height; h++)
                        {
                            for (int k = 0; k < width; k++)
                            {
                                mask[a + k + (b + h) * SIZE] = 0;
                            }
                        }

                        min[axis] = plane;
                        max[axis] = plane;
                        min[u] = a;
                        max[u] = a + width;
                        min[v] = b;
                        max[v] = b + height;
                        out.addQuad(dir, value - 1, min, max, boundary);
                        a += width;
                    }
                }
            }
        }
        return out.toArray();
    }

    private static void putQuad(int[] quads, int slot, int dir, int part, int[] min, int[] max, boolean boundary)
    {
        int o = slot * FramedGeometry.STRIDE;
        quads[o] = dir;
        quads[o + 1] = part;
        quads[o + 2] = min[0];
        quads[o + 3] = min[1];
        quads[o + 4] = min[2];
        quads[o + 5] = max[0];
        quads[o + 6] = max[1];
        quads[o + 7] = max[2];
        quads[o + 8] = boundary ? 1 : 0;
    }

    /** 0 = x (west/east), 1 = y (down/up), 2 = z (north/south) */
    private static int axisOf(int dir)
    {
        return switch (dir)
        {
            case FramedGeometry.DOWN, FramedGeometry.UP -> 1;
            case FramedGeometry.NORTH, FramedGeometry.SOUTH -> 2;
            default -> 0;
        };
    }

    private static boolean isPositive(int dir)
    {
        return dir == FramedGeometry.UP || dir == FramedGeometry.SOUTH || dir == FramedGeometry.EAST;
    }

    private static int index(int x, int y, int z)
    {
        return x + (z << 4) + (y << 8);
    }

    private static int px(double coordinate)
    {
        return Math.max(0, Math.min(SIZE, (int) Math.round(coordinate * SIZE)));
    }

    /** A growable int array for the quads */
    private static final class IntList
    {
        private int[] data = new int[16 * FramedGeometry.STRIDE];
        private int size;

        void addQuad(int dir, int part, int[] min, int[] max, boolean boundary)
        {
            if (size + FramedGeometry.STRIDE > data.length)
            {
                data = java.util.Arrays.copyOf(data, data.length * 2);
            }
            putQuad(data, size / FramedGeometry.STRIDE, dir, part, min, max, boundary);
            size += FramedGeometry.STRIDE;
        }

        int[] toArray()
        {
            return java.util.Arrays.copyOf(data, size);
        }
    }

    private ShapeIndex() { }
}
