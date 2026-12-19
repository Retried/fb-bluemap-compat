package dev.mw.fbbluemap.bluemap;

import de.bluecolored.bluemap.core.mca.MCAChunk;
import de.bluecolored.bluemap.core.mca.MCAWorld;
import de.bluecolored.bluemap.core.world.BlockState;
import de.bluecolored.bluemap.core.world.LightData;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;

/**
 * A chunk as BlueMap loaded it, where the framed blocks are {@link CamoBlockState}s carrying their camo.
 * Everything else is answered by the chunk BlueMap loaded. Only chunks with framed blocks get wrapped.
 */
final class CamoChunk extends MCAChunk
{
    private final MCAChunk chunk;
    private final Int2ObjectOpenHashMap<BlockState> framed;

    CamoChunk(MCAWorld world, MCAChunk chunk, Int2ObjectOpenHashMap<BlockState> framed)
    {
        super(world);
        this.chunk = chunk;
        this.framed = framed;
    }

    /** Position inside the chunk; y covers -2048..2047 */
    static int key(int x, int y, int z)
    {
        return (x & 15) | (z & 15) << 4 | (y + 2048) << 8;
    }

    @Override
    public BlockState getBlockState(int x, int y, int z)
    {
        BlockState state = framed.get(key(x, y, z));
        return state != null ? state : chunk.getBlockState(x, y, z);
    }

    @Override
    public boolean isGenerated()
    {
        return chunk.isGenerated();
    }

    @Override
    public int getDataVersion()
    {
        return chunk.getDataVersion();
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
    public String getBiome(int x, int y, int z)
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
    public int getWorldSurfaceY(int x, int z)
    {
        return chunk.getWorldSurfaceY(x, z);
    }

    @Override
    public int getOceanFloorY(int x, int z)
    {
        return chunk.getOceanFloorY(x, z);
    }

    @Override
    public String toString()
    {
        return "CamoChunk{" + chunk + ", framed=" + framed.size() + "}";
    }
}
