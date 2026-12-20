package dev.mw.fbbluemap.bluemap;

import de.bluecolored.bluemap.core.world.BlockEntity;
import de.bluecolored.bluemap.core.world.BlockState;
import de.bluecolored.bluemap.core.world.LightData;
import de.bluecolored.bluemap.core.world.biome.Biome;
import de.bluecolored.bluemap.core.world.mca.chunk.MCAChunk;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;

/**
 * A chunk as BlueMap loaded it, where the framed blocks are {@link CamoBlockState}s carrying their camo.
 * Everything else is answered by the chunk BlueMap loaded. Only chunks with framed blocks get wrapped.
 */
final class CamoChunk extends MCAChunk
{
    private final MCAChunk chunk;
    private final Int2ObjectOpenHashMap<BlockState> framed;

    CamoChunk(MCAChunk chunk, Int2ObjectOpenHashMap<BlockState> framed)
    {
        super(chunk.getWorld(), new MCAChunk.Data());
        this.chunk = chunk;
        this.framed = framed;
    }

    /** Position inside the chunk; y covers -2048..2047 */
    static int key(int x, int y, int z)
    {
        return (x & 15) | (z & 15) << 4 | (y + 2048) << 8;
    }

    /** Every block read from its block entity, by its {@link #key} */
    void forEachRead(java.util.function.BiConsumer<Integer, BlockState> consumer)
    {
        framed.int2ObjectEntrySet().forEach(entry -> consumer.accept(entry.getIntKey(), entry.getValue()));
    }

    /** The chunk BlueMap loaded */
    MCAChunk chunk()
    {
        return chunk;
    }

    @Override
    public BlockState getBlockState(int x, int y, int z)
    {
        BlockState state = framed.get(key(x, y, z));
        return state != null ? state : chunk.getBlockState(x, y, z);
    }

    @Override
    public int getDataVersion()
    {
        return chunk.getDataVersion();
    }

    @Override
    public boolean isGenerated()
    {
        return chunk.isGenerated();
    }

    @Override
    public boolean hasLightData()
    {
        return chunk.hasLightData();
    }

    @Override
    public long getInhabitedTime()
    {
        return chunk.getInhabitedTime();
    }

    @Override
    public LightData getLightData(int x, int y, int z, LightData target)
    {
        return chunk.getLightData(x, y, z, target);
    }

    @Override
    public Biome getBiome(int x, int y, int z)
    {
        return chunk.getBiome(x, y, z);
    }

    @Override
    public int getMaxY(int x, int z)
    {
        return chunk.getMaxY(x, z);
    }

    @Override
    public int getMinY(int x, int z)
    {
        return chunk.getMinY(x, z);
    }

    @Override
    public boolean hasWorldSurfaceHeights()
    {
        return chunk.hasWorldSurfaceHeights();
    }

    @Override
    public int getWorldSurfaceY(int x, int z)
    {
        return chunk.getWorldSurfaceY(x, z);
    }

    @Override
    public boolean hasOceanFloorHeights()
    {
        return chunk.hasOceanFloorHeights();
    }

    @Override
    public int getOceanFloorY(int x, int z)
    {
        return chunk.getOceanFloorY(x, z);
    }

    @Override
    @Nullable
    public BlockEntity getBlockEntity(int x, int y, int z)
    {
        return chunk.getBlockEntity(x, y, z);
    }

    @Override
    public void iterateBlockEntities(Consumer<BlockEntity> consumer)
    {
        chunk.iterateBlockEntities(consumer);
    }

    @Override
    public String toString()
    {
        return "CamoChunk{" + chunk + ", framed=" + framed.size() + "}";
    }
}
