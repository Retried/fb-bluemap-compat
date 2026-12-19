package dev.mw.fbbluemap.create;

import de.bluecolored.bluemap.core.world.BlockState;
import de.bluecolored.shadow.querz.nbt.CompoundTag;
import de.bluecolored.shadow.querz.nbt.ListTag;
import de.bluecolored.shadow.querz.nbt.LongTag;
import de.bluecolored.shadow.querz.nbt.NumberTag;
import de.bluecolored.shadow.querz.nbt.Tag;
import dev.mw.fbbluemap.bluemap.ChunkCamos;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import org.jetbrains.annotations.Nullable;

import java.util.Locale;

/**
 * A Create contraption that stays in place (a windmill or other bearing, a piston, a pulley, a gantry), as Create
 * saves its entity: where it is, how far it's turned, and its blocks.
 * <pre>
 * {id: "create:stationary_contraption", Pos: [x, y, z], Angle: 30.0f, Axis: "Y",
 *  Contraption: {Blocks: {Palette: [{Name, Properties}, ...], BlockList: [{Pos: (BlockPos as long), State: (palette index), Data: {block entity}}, ...]}}}
 * </pre>
 *
 * @param x      where the contraption's anchor block is (its blocks are relative to it)
 * @param angle  how far it's turned, in degrees, about the axis (through the anchor block's middle)
 * @param axis   0, 1 or 2 for x, y, z, or -1 if it doesn't turn
 * @param blocks per {@link #key} of its position relative to the anchor: the block (with its camo, if it has one)
 */
public record Contraption(double x, double y, double z, float angle, int axis, Long2ObjectOpenHashMap<BlockState> blocks)
{
    /** The kinds of contraption drawn: the ones that stay where they are. Trains and minecarts move on. */
    public static boolean isDrawn(String entityId)
    {
        return entityId.equals("create:stationary_contraption") || entityId.equals("create:gantry_contraption");
    }

    public int anchorX()
    {
        return (int) Math.floor(x);
    }

    public int anchorY()
    {
        return (int) Math.floor(y);
    }

    public int anchorZ()
    {
        return (int) Math.floor(z);
    }

    /** Minecraft's BlockPos.asLong */
    public static long key(int x, int y, int z)
    {
        return ((long) x & 0x3FFFFFFL) << 38 | ((long) y & 0xFFFL) | ((long) z & 0x3FFFFFFL) << 12;
    }

    public static int keyX(long key)
    {
        return (int) (key >> 38);
    }

    public static int keyY(long key)
    {
        return (int) (key << 52 >> 52);
    }

    public static int keyZ(long key)
    {
        return (int) (key << 26 >> 38);
    }

    /** @return The contraption, or null if the entity isn't one that's drawn (or has no blocks) */
    @Nullable
    public static Contraption read(CompoundTag entity)
    {
        if (!isDrawn(entity.getString("id")))
        {
            return null;
        }
        ListTag<?> pos = entity.getListTag("Pos");
        CompoundTag contraption = entity.getCompoundTag("Contraption");
        if (pos == null || pos.size() != 3 || contraption == null || !(contraption.get("Blocks") instanceof CompoundTag blocks))
        {
            return null;
        }
        ListTag<?> palette = blocks.getListTag("Palette");
        ListTag<?> blockList = blocks.getListTag("BlockList");
        if (palette == null || blockList == null)
        {
            return null;
        }

        BlockState[] states = new BlockState[palette.size()];
        for (int i = 0; i < states.length; i++)
        {
            states[i] = palette.get(i) instanceof CompoundTag state ? ChunkCamos.readState(state) : null;
        }

        Long2ObjectOpenHashMap<BlockState> result = new Long2ObjectOpenHashMap<>(blockList.size());
        for (Tag<?> tag : blockList)
        {
            if (!(tag instanceof CompoundTag block) || !(block.get("Pos") instanceof LongTag position))
            {
                continue;
            }
            int index = block.getInt("State");
            if (index < 0 || index >= states.length || states[index] == null)
            {
                continue;
            }
            BlockState state = states[index];
            if (block.get("Data") instanceof CompoundTag data)
            {
                // Framed blocks and copycats keep their camo on contraptions too
                BlockState withData = ChunkCamos.withBlockEntity(state, data);
                if (withData != null)
                {
                    state = withData;
                }
            }
            result.put(position.asLong(), state);
        }
        if (result.isEmpty())
        {
            return null;
        }

        int axis = switch (entity.getString("Axis").toLowerCase(Locale.ROOT))
        {
            case "x" -> 0;
            case "y" -> 1;
            case "z" -> 2;
            default -> -1;
        };
        return new Contraption(number(pos, 0), number(pos, 1), number(pos, 2), entity.getFloat("Angle"), axis, result);
    }

    private static double number(ListTag<?> list, int i)
    {
        return list.get(i) instanceof NumberTag<?> number ? number.asDouble() : 0;
    }
}
