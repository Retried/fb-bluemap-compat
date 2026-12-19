package dev.mw.fbbluemap.bluemap;

import de.bluecolored.bluemap.core.mca.MCAChunk;
import de.bluecolored.bluemap.core.mca.MCAWorld;
import de.bluecolored.bluemap.core.world.BlockState;
import de.bluecolored.shadow.querz.nbt.CompoundTag;
import de.bluecolored.shadow.querz.nbt.ListTag;
import de.bluecolored.shadow.querz.nbt.StringTag;
import de.bluecolored.shadow.querz.nbt.Tag;
import dev.mw.fbbluemap.FBBlueMap;
import dev.mw.fbbluemap.create.DisplayState;
import dev.mw.fbbluemap.create.TrackCurve;
import dev.mw.fbbluemap.create.TrackState;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Reads from the chunk data BlueMap loads what BlueMap itself skips, the block entities, where these blocks keep
 * what they look like:
 * <pre>
 * FramedBlocks:  {id: "framedblocks:...", x, y, z,
 *                 camo:     {type: "framedblocks:block", state: {Name: "minecraft:stone", Properties: {...}}},
 *                 camo_two: {...}}   (double blocks only; a fluid camo is {type: "framedblocks:fluid", fluid: {Name: ...}})
 * Create copycats: {id: "create:copycat" (Create Connected's: "create_connected:copycat"), x, y, z,
 *                 Material: {Name: "minecraft:stone", Properties: {...}}}
 * Create tracks: {id: "create:track", x, y, z, Connections: [...]}  (see TrackState)
 * Create display boards: {id: "create:flap_display", x, y, z, Controller: 1b, Display0: {...}, ...}  (see DisplayState)
 * </pre>
 */
public final class ChunkCamos
{
    private static final String FRAMED_NAMESPACE = "framedblocks:";
    private static final AtomicBoolean FAILURE_LOGGED = new AtomicBoolean();

    /** @return The chunk with its framed blocks, copycats and tracks read, or the chunk itself if it has none */
    public static MCAChunk wrap(MCAWorld world, CompoundTag chunkTag, MCAChunk chunk)
    {
        try
        {
            Int2ObjectOpenHashMap<BlockState> states = read(chunkTag, chunk);
            return states == null ? chunk : new CamoChunk(world, chunk, states);
        }
        catch (RuntimeException e)
        {
            if (!FAILURE_LOGGED.getAndSet(true))
            {
                FBBlueMap.LOGGER.warn("Couldn't read the block entities of a chunk, it's drawn without camos (logged once)", e);
            }
            return chunk;
        }
    }

    @Nullable
    private static Int2ObjectOpenHashMap<BlockState> read(CompoundTag chunkTag, MCAChunk chunk)
    {
        // "block_entities" since 1.18 (the chunk format of 1.19.2)
        ListTag<?> blockEntities = chunkTag.getListTag("block_entities");
        if (blockEntities == null || blockEntities.size() == 0)
        {
            return null;
        }

        Int2ObjectOpenHashMap<BlockState> states = null;
        for (Tag<?> tag : blockEntities)
        {
            if (!(tag instanceof CompoundTag be))
            {
                continue;
            }
            int x = be.getInt("x"), y = be.getInt("y"), z = be.getInt("z");
            BlockState state = withBlockEntity(chunk.getBlockState(x, y, z), be);
            if (state == null)
            {
                continue;
            }
            if (states == null)
            {
                states = new Int2ObjectOpenHashMap<>();
            }
            states.put(CamoChunk.key(x, y, z), state);
        }
        return states;
    }

    /**
     * @param state       the block as it is in the world
     * @param blockEntity its block entity
     * @return The block with what its block entity says about its looks, or null if that's nothing this mod
     * draws (or the block entity is stale: it belongs to another block)
     */
    @Nullable
    public static BlockState withBlockEntity(BlockState state, CompoundTag blockEntity)
    {
        String id = blockEntity.getString("id");
        if (id.startsWith(FRAMED_NAMESPACE))
        {
            if (!blockEntity.containsKey("camo") || !state.getFormatted().startsWith(FRAMED_NAMESPACE))
            {
                return null;
            }
            BlockState camoOne = readCamo(blockEntity.getCompoundTag("camo"));
            BlockState camoTwo = blockEntity.containsKey("camo_two") ? readCamo(blockEntity.getCompoundTag("camo_two")) : null;
            return new CamoBlockState(state, camoOne, camoTwo);
        }
        if (id.endsWith(":copycat") && blockEntity.containsKey("Material") && isCopycat(state))
        {
            // An empty copycat wears create:copycat_base, which has the copycat look
            return new CamoBlockState(state, readState(blockEntity.getCompoundTag("Material")), null, true);
        }
        if (id.equals("create:track"))
        {
            List<TrackCurve> curves = TrackState.readCurves(blockEntity);
            return curves == null ? null : new TrackState(state, curves);
        }
        if (id.equals("create:flap_display"))
        {
            return DisplayState.read(state, blockEntity);
        }
        return null;
    }

    /** Create's copycats and Create Connected's are all named "copycat_..." */
    private static boolean isCopycat(BlockState state)
    {
        return state.getValue().startsWith("copycat_") || state.getValue().contains("_copycat");
    }

    /** @return The camo as a block state, or null if there's none (or it's of an unknown kind) */
    @Nullable
    private static BlockState readCamo(@Nullable CompoundTag camo)
    {
        if (camo == null)
        {
            return null;
        }
        String type = camo.getString("type");
        if (type.endsWith(":block"))
        {
            return readState(camo.getCompoundTag("state"));
        }
        if (type.endsWith(":fluid"))
        {
            // Drawn as the fluid's block: minecraft:water, minecraft:lava, or a modded fluid's block of the same name
            BlockState fluid = readState(camo.getCompoundTag("fluid"));
            if (fluid == null)
            {
                return null;
            }
            return new BlockState(fluid.getFormatted().replace(":flowing_", ":"));
        }
        return null;
    }

    /** A block state as Minecraft writes it: {Name: "minecraft:oak_log", Properties: {axis: "y"}} */
    @Nullable
    public static BlockState readState(@Nullable CompoundTag state)
    {
        if (state == null)
        {
            return null;
        }
        String name = state.getString("Name");
        if (name.isEmpty() || name.equals("minecraft:air"))
        {
            return null;
        }
        Map<String, String> properties = new LinkedHashMap<>();
        CompoundTag propertiesTag = state.getCompoundTag("Properties");
        if (propertiesTag != null)
        {
            for (Map.Entry<String, Tag<?>> property : propertiesTag)
            {
                if (property.getValue() instanceof StringTag value)
                {
                    // Same as BlueMap's own palette reader
                    properties.put(property.getKey().toLowerCase(Locale.ROOT), value.getValue().toLowerCase(Locale.ROOT));
                }
            }
        }
        return new BlockState(name, properties);
    }

    private ChunkCamos() { }
}
