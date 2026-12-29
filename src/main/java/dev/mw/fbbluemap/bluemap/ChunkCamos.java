package dev.mw.fbbluemap.bluemap;

import de.bluecolored.bluemap.core.storage.compression.Compression;
import de.bluecolored.bluemap.core.util.Key;
import de.bluecolored.bluemap.core.world.BlockState;
import de.bluecolored.bluemap.core.world.mca.chunk.MCAChunk;
import dev.mw.fbbluemap.nbt.tag.CompoundTag;
import dev.mw.fbbluemap.nbt.tag.ListTag;
import dev.mw.fbbluemap.nbt.tag.StringTag;
import dev.mw.fbbluemap.nbt.tag.Tag;
import dev.mw.fbbluemap.FBBlueMap;
import dev.mw.fbbluemap.create.DisplayState;
import dev.mw.fbbluemap.domum.MaterialBlockState;
import dev.mw.fbbluemap.create.TrackCurve;
import dev.mw.fbbluemap.create.TrackState;
import dev.mw.fbbluemap.snow.SnowCoveredState;
import dev.mw.fbbluemap.nbt.io.NBTDeserializer;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import org.jetbrains.annotations.Nullable;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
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
 * Domum Ornamentum: {id: "domum_ornamentum:materially_retexturable", x, y, z, textureData: {...}}  (see MaterialBlockState)
 * </pre>
 */
public final class ChunkCamos
{
    private static final String FRAMED_NAMESPACE = "framedblocks:";
    private static final AtomicBoolean FAILURE_LOGGED = new AtomicBoolean();

    /**
     * @return The chunk with its framed blocks, copycats and tracks read, or the chunk itself if it has none
     * (BlueMap's chunk tells by the ids of its block entities)
     */
    public static MCAChunk wrap(MCAChunk chunk, byte[] data, int offset, int length, Compression compression)
    {
        if (!hasDrawnBlockEntities(chunk))
        {
            return chunk;
        }
        try
        {
            CompoundTag chunkTag;
            try (InputStream in = compression.decompress(new ByteArrayInputStream(data, offset, length)))
            {
                Tag<?> root = new NBTDeserializer(false).fromStream(in).getTag();
                if (!(root instanceof CompoundTag compound))
                {
                    return chunk;
                }
                chunkTag = compound;
            }
            Int2ObjectOpenHashMap<BlockState> states = read(chunkTag, chunk);
            return states == null ? chunk : new CamoChunk(chunk, states);
        }
        catch (IOException | RuntimeException e)
        {
            if (!FAILURE_LOGGED.getAndSet(true))
            {
                FBBlueMap.LOGGER.warn("Couldn't read the block entities of a chunk, it's drawn without camos (logged once)", e);
            }
            return chunk;
        }
    }

    private static boolean hasDrawnBlockEntities(MCAChunk chunk)
    {
        boolean[] found = {false};
        chunk.iterateBlockEntities(be ->
        {
            if (!found[0] && be.getId() != null && isDrawn(be.getId()))
            {
                found[0] = true;
            }
        });
        return found[0];
    }

    /** Block entity ids this mod reads */
    private static boolean isDrawn(Key id)
    {
        String formatted = id.getFormatted();
        return formatted.startsWith(FRAMED_NAMESPACE)
                || formatted.endsWith(":copycat")
                || formatted.equals("create:track")
                || formatted.equals("create:flap_display")
                || formatted.equals(MaterialBlockState.BLOCK_ENTITY)
                || SnowCoveredState.isSnowBlockEntity(formatted);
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
            if (!blockEntity.containsKey("camo") || !state.getId().getFormatted().startsWith(FRAMED_NAMESPACE))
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
        if (id.equals(MaterialBlockState.BLOCK_ENTITY))
        {
            return MaterialBlockState.read(state, blockEntity);
        }
        if (SnowCoveredState.isSnowBlockEntity(id))
        {
            BlockState covered = blockEntity.containsKey("State") ? readState(blockEntity.getCompoundTag("State"))
                    : blockEntity.containsKey("Block") ? new BlockState(Key.parse(blockEntity.getString("Block"), Key.MINECRAFT_NAMESPACE))
                    : null;
            return SnowCoveredState.of(state, covered);
        }
        return null;
    }

    /** Create's copycats and Create Connected's are all named "copycat_..." */
    private static boolean isCopycat(BlockState state)
    {
        String name = state.getId().getValue();
        return name.startsWith("copycat_") || name.contains("_copycat");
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
            return new BlockState(Key.parse(fluid.getId().getFormatted().replace(":flowing_", ":")));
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
        return new BlockState(Key.parse(name), properties);
    }

    /**
     * Hands every block of the chunk that this mod read from its block entity (framed blocks, copycats, tracks,
     * display boards) to the consumer, with its world position. Nothing for a chunk without them.
     */
    public static void forEachRead(de.bluecolored.bluemap.core.world.Chunk chunk, int chunkX, int chunkZ, ReadBlockConsumer consumer)
    {
        if (chunk instanceof CamoChunk camo)
        {
            camo.forEachRead((key, state) -> consumer.accept(
                    (chunkX << 4) + (key & 15), (key >>> 8) - 2048, (chunkZ << 4) + ((key >>> 4) & 15), state));
        }
    }

    @FunctionalInterface
    public interface ReadBlockConsumer
    {
        void accept(int x, int y, int z, BlockState state);
    }

    private ChunkCamos() { }
}
