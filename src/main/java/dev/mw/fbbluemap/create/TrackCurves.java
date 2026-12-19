package dev.mw.fbbluemap.create;

import de.bluecolored.bluemap.core.map.hires.TileModelView;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.world.block.BlockNeighborhood;
import de.bluecolored.bluemap.core.world.LightData;
import de.bluecolored.bluemap.core.world.World;
import de.bluecolored.bluemap.core.world.block.Block;
import dev.mw.fbbluemap.mixin.ExtendedBlockAccessor;
import dev.mw.fbbluemap.FBBlueMap;
import dev.mw.fbbluemap.mesh.Mesh;
import dev.mw.fbbluemap.mesh.MeshEmitter;
import dev.mw.fbbluemap.mesh.ObjModels;
import org.jetbrains.annotations.Nullable;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Draws the curves of Create's train tracks, which Create draws with a block entity renderer and BlueMap
 * doesn't see: piece by piece, a tie and two rail pieces each (and a girder below if the curve has one), from the
 * same models Create uses. The models come from the track's own model folder, so Steam 'n' Rails' tracks get
 * their own ties and rails (and their own gauge).
 */
public final class TrackCurves
{
    private static final String GIRDER = "create:block/metal_girder/";
    private static final AtomicBoolean FAILURE_LOGGED = new AtomicBoolean();

    /** Called after BlueMap drew the track's own model; adds the curves to it (positions relative to the block) */
    public static void render(ResourcePack pack, MeshEmitter emitter, BlockNeighborhood block, TrackState state, TileModelView view)
    {
        try
        {
            String folder = modelFolder(pack, state);
            if (folder == null)
            {
                return;
            }
            Mesh tie = ObjModels.mesh(pack, folder + "/tie");
            Mesh left = ObjModels.mesh(pack, folder + "/segment_left");
            Mesh right = ObjModels.mesh(pack, folder + "/segment_right");
            if (tie == null && left == null && right == null)
            {
                // Not a track with Create's pieces (Steam 'n' Rails' monorail, for one)
                return;
            }
            double gauge = folder.endsWith("_wide") ? TrackCurve.WIDE_GAUGE
                    : folder.endsWith("_narrow") ? TrackCurve.NARROW_GAUGE : TrackCurve.STANDARD_GAUGE;

            int start = view.getStart();
            World world = ((ExtendedBlockAccessor) block).fbbluemap$blockAccess() instanceof Block access ? access.getWorld() : null;
            LightData light = new LightData(0, 0);
            for (TrackCurve curve : state.curves())
            {
                Mesh girderTop = null, girderMiddle = null, girderBottom = null;
                if (curve.hasGirder())
                {
                    girderTop = ObjModels.mesh(pack, GIRDER + "segment_top");
                    girderMiddle = ObjModels.mesh(pack, GIRDER + "segment_middle");
                    girderBottom = ObjModels.mesh(pack, GIRDER + "segment_bottom");
                }
                for (TrackCurve.Piece piece : curve.pieces(gauge))
                {
                    int x = block.getX() + (int) Math.floor(piece.lightOffset()[0]);
                    int y = block.getY() + (int) Math.floor(piece.lightOffset()[1]);
                    int z = block.getZ() + (int) Math.floor(piece.lightOffset()[2]);
                    if (world != null)
                    {
                        world.getChunkAtBlock(x, z).getLightData(x, y, z, light);
                    }
                    else
                    {
                        light.set(block.getLightData().getSkyLight(), block.getLightData().getBlockLight());
                    }
                    int sun = light.getSkyLight(), blockLight = light.getBlockLight();

                    if (tie != null)
                    {
                        emitter.emit(view, tie, piece.tie(), sun, blockLight);
                    }
                    if (left != null)
                    {
                        emitter.emit(view, left, piece.leftRail(), sun, blockLight);
                    }
                    if (right != null)
                    {
                        emitter.emit(view, right, piece.rightRail(), sun, blockLight);
                    }
                    if (curve.hasGirder())
                    {
                        for (int side = 0; side < 2; side++)
                        {
                            emit(emitter, view, girderMiddle, piece.girderBeams()[side], sun, blockLight);
                            emit(emitter, view, girderTop, piece.girderCaps()[side], sun, blockLight);
                            emit(emitter, view, girderBottom, piece.girderCaps()[2 + side], sun, blockLight);
                        }
                    }
                }
            }
            view.initialize(start);
        }
        catch (RuntimeException e)
        {
            if (!FAILURE_LOGGED.getAndSet(true))
            {
                FBBlueMap.LOGGER.warn("Couldn't draw the track curves at {} {} {} (logged once)", block.getX(), block.getY(), block.getZ(), e);
            }
        }
    }

    private static void emit(MeshEmitter emitter, TileModelView view, @Nullable Mesh mesh, @Nullable double[] transform, int sun, int blockLight)
    {
        if (mesh != null && transform != null)
        {
            emitter.emit(view, mesh, transform, sun, blockLight);
        }
    }

    /** "create:block/track/x_ortho" -> "create:block/track", "railways:block/track/oak/x_ortho" -> "railways:block/track/oak" */
    @Nullable
    public static String modelFolder(ResourcePack pack, TrackState state)
    {
        var resource = pack.getBlockState(state);
        if (resource == null)
        {
            return null;
        }
        String[] model = new String[1];
        resource.forEach(state, 0, 0, 0, variant ->
        {
            if (model[0] == null)
            {
                model[0] = variant.getModel().getFormatted();
            }
        });
        if (model[0] == null || model[0].lastIndexOf('/') < 0)
        {
            return null;
        }
        return model[0].substring(0, model[0].lastIndexOf('/'));
    }

    private TrackCurves() { }
}
