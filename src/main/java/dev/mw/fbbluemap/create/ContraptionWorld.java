package dev.mw.fbbluemap.create;

import com.flowpowered.math.vector.Vector2i;
import com.flowpowered.math.vector.Vector3i;
import de.bluecolored.bluemap.core.world.BlockState;
import de.bluecolored.bluemap.core.world.Chunk;
import de.bluecolored.bluemap.core.world.Grid;
import de.bluecolored.bluemap.core.world.LightData;
import de.bluecolored.bluemap.core.world.Region;
import de.bluecolored.bluemap.core.world.World;

import java.nio.file.Path;
import java.util.Collection;
import java.util.List;

/**
 * A contraption's blocks as a world of their own, at the place they were taken from (anchor + relative
 * position), so that BlueMap draws them with its usual block renderer: faces between the contraption's blocks are
 * hidden, its blocks keep their camos. Light and biome come from the real world.
 */
final class ContraptionWorld implements World, Chunk
{
    private final Contraption contraption;
    private final World world;
    private final int anchorX, anchorY, anchorZ;
    private final int minY, maxY;
    private final LightData anchorLight = new LightData(0, 0);

    ContraptionWorld(Contraption contraption, World world)
    {
        this.contraption = contraption;
        this.world = world;
        this.anchorX = contraption.anchorX();
        this.anchorY = contraption.anchorY();
        this.anchorZ = contraption.anchorZ();
        int min = Integer.MAX_VALUE, max = Integer.MIN_VALUE;
        for (long key : contraption.blocks().keySet())
        {
            min = Math.min(min, Contraption.keyY(key));
            max = Math.max(max, Contraption.keyY(key));
        }
        this.minY = anchorY + min;
        this.maxY = anchorY + max;
        world.getChunkAtBlock(anchorX, anchorY, anchorZ).getLightData(anchorX, anchorY, anchorZ, anchorLight);
    }

    // ---- Chunk ----

    @Override
    public BlockState getBlockState(int x, int y, int z)
    {
        BlockState state = contraption.blocks().get(Contraption.key(x - anchorX, y - anchorY, z - anchorZ));
        return state != null ? state : BlockState.AIR;
    }

    /**
     * The light where the block is in the world, at least the light at the anchor: a turned contraption's blocks
     * may be where (before turning) there's solid ground
     */
    @Override
    public LightData getLightData(int x, int y, int z, LightData target)
    {
        world.getChunkAtBlock(x, y, z).getLightData(x, y, z, target);
        return target.set(Math.max(target.getSkyLight(), anchorLight.getSkyLight()), Math.max(target.getBlockLight(), anchorLight.getBlockLight()));
    }

    @Override
    public String getBiome(int x, int y, int z)
    {
        return world.getChunkAtBlock(x, y, z).getBiome(x, y, z);
    }

    @Override
    public boolean isGenerated()
    {
        return true;
    }

    @Override
    public int getDataVersion()
    {
        return world.getChunkAtBlock(anchorX, anchorY, anchorZ).getDataVersion();
    }

    @Override
    public long getInhabitedTime()
    {
        return 0;
    }

    @Override
    public int getMaxY(int x, int z)
    {
        return maxY;
    }

    @Override
    public int getMinY(int x, int z)
    {
        return minY;
    }

    @Override
    public int getWorldSurfaceY(int x, int z)
    {
        return maxY;
    }

    /** Far below: BlueMap's cave removal never takes a contraption's faces */
    @Override
    public int getOceanFloorY(int x, int z)
    {
        return Integer.MIN_VALUE / 2;
    }

    // ---- World ----

    @Override
    public Path getSaveFolder()
    {
        return world.getSaveFolder();
    }

    @Override
    public String getName()
    {
        return world.getName();
    }

    @Override
    public int getSkyLight()
    {
        return world.getSkyLight();
    }

    @Override
    public Vector3i getSpawnPoint()
    {
        return world.getSpawnPoint();
    }

    @Override
    public Grid getChunkGrid()
    {
        return world.getChunkGrid();
    }

    @Override
    public Grid getRegionGrid()
    {
        return world.getRegionGrid();
    }

    @Override
    public Chunk getChunkAtBlock(int x, int y, int z)
    {
        return this;
    }

    @Override
    public Chunk getChunk(int x, int z)
    {
        return this;
    }

    @Override
    public Region getRegion(int x, int z)
    {
        return world.getRegion(x, z);
    }

    @Override
    public Collection<Vector2i> listRegions()
    {
        return List.of();
    }

    @Override
    public void invalidateChunkCache() { }

    @Override
    public void invalidateChunkCache(int x, int z) { }

    @Override
    public void cleanUpChunkCache() { }
}
