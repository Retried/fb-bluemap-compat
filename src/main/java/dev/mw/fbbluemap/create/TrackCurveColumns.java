package dev.mw.fbbluemap.create;

import com.flowpowered.math.vector.Vector3i;
import de.bluecolored.bluemap.core.map.TextureGallery;
import de.bluecolored.bluemap.core.map.TileMetaConsumer;
import de.bluecolored.bluemap.core.map.hires.RenderPass;
import de.bluecolored.bluemap.core.map.hires.RenderPassType;
import de.bluecolored.bluemap.core.map.hires.RenderSettings;
import de.bluecolored.bluemap.core.map.hires.TileModelView;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.util.Key;
import de.bluecolored.bluemap.core.util.math.Color;
import de.bluecolored.bluemap.core.world.Chunk;
import de.bluecolored.bluemap.core.world.LightData;
import de.bluecolored.bluemap.core.world.World;
import dev.mw.fbbluemap.FBBlueMap;
import dev.mw.fbbluemap.bluemap.ChunkCamos;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Puts the curves of Create's tracks on BlueMap's flat, far-away map (lowres). BlueMap colors each column of it
 * with the blocks it renders there, and a curve is no block of the columns it crosses: without this, a curved
 * track is drawn in 3D up close but missing from afar, while the straight tracks show.
 * <p>
 * A render pass of BlueMap's hires renderer, after its blocks: it overwrites the columns a curve crosses (where
 * nothing is above the curve) with a track color, at the curve's height.
 */
public final class TrackCurveColumns implements RenderPass
{
    public static final RenderPassType TYPE = new RenderPassType.Impl(new Key("fbbluemap", "track_curves"), TrackCurveColumns::new);

    /** Called once, before BlueMap starts rendering */
    public static void register()
    {
        RenderPassType.REGISTRY.register(TYPE);
    }

    /** How far a curve can reach from the track that keeps it (Create's longest curve is 32 blocks) */
    private static final int REACH = 48;
    /** Ties and rails of a track seen from above */
    private static final int TRACK_COLOR = 0xff6e6559;
    private static final AtomicBoolean FAILURE_LOGGED = new AtomicBoolean();

    private final RenderSettings settings;
    private final Color color = new Color();
    private final LightData light = new LightData(0, 0);

    private TrackCurveColumns(ResourcePack pack, TextureGallery textures, RenderSettings settings)
    {
        this.settings = settings;
    }

    /** Called when BlueMap renders a tile (min and max are its block columns, inclusive) */
    @Override
    public void render(World world, Vector3i modelMin, Vector3i modelMax, Vector3i modelAnchor, TileModelView tileModel, TileMetaConsumer tileMetaConsumer)
    {
        try
        {
            int minChunkX = (modelMin.getX() - REACH) >> 4, maxChunkX = (modelMax.getX() + REACH) >> 4;
            int minChunkZ = (modelMin.getZ() - REACH) >> 4, maxChunkZ = (modelMax.getZ() + REACH) >> 4;
            for (int chunkX = minChunkX; chunkX <= maxChunkX; chunkX++)
            {
                for (int chunkZ = minChunkZ; chunkZ <= maxChunkZ; chunkZ++)
                {
                    Chunk chunk = world.getChunk(chunkX, chunkZ);
                    ChunkCamos.forEachRead(chunk, chunkX, chunkZ, (x, y, z, state) ->
                    {
                        if (state instanceof TrackState track)
                        {
                            draw(world, track, x, y, z, modelMin, modelMax, tileMetaConsumer);
                        }
                    });
                }
            }
        }
        catch (RuntimeException e)
        {
            if (!FAILURE_LOGGED.getAndSet(true))
            {
                FBBlueMap.LOGGER.warn("Couldn't put Create's track curves on BlueMap's far-away map (logged once)", e);
            }
        }
    }

    private void draw(World world, TrackState track, int trackX, int trackY, int trackZ, Vector3i min, Vector3i max, TileMetaConsumer tileMetaConsumer)
    {
        for (TrackCurve curve : track.curves())
        {
            for (TrackCurve.Piece piece : curve.pieces(TrackCurve.STANDARD_GAUGE))
            {
                int x = trackX + (int) Math.floor(piece.lightOffset()[0]);
                int y = trackY + (int) Math.floor(piece.lightOffset()[1]);
                int z = trackZ + (int) Math.floor(piece.lightOffset()[2]);
                if (x < min.getX() || x > max.getX() || z < min.getZ() || z > max.getZ()
                        || !settings.isInsideRenderBoundaries(x, z))
                {
                    continue;
                }
                Chunk chunk = world.getChunkAtBlock(x, z);
                if (isCovered(chunk, x, y, z))
                {
                    continue;
                }
                chunk.getLightData(x, y, z, light);
                color.set(TRACK_COLOR, true);
                tileMetaConsumer.set(x, z, color, y, light.getBlockLight());
            }
        }
    }

    /** @return Whether a block above the curve hides it from above (a tunnel, a bridge, a roof) */
    private static boolean isCovered(Chunk chunk, int x, int y, int z)
    {
        if (chunk.hasWorldSurfaceHeights() && chunk.getWorldSurfaceY(x, z) <= y + 1)
        {
            return false;
        }
        int top = chunk.getMaxY(x, z);
        for (int above = y + 1; above <= top; above++)
        {
            if (!chunk.getBlockState(x, above, z).isAir())
            {
                return true;
            }
        }
        return false;
    }
}
