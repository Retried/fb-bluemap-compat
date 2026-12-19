package dev.mw.fbbluemap.mesh;

import de.bluecolored.bluemap.core.map.hires.TileModelView;
import de.bluecolored.bluemap.core.map.hires.RenderSettings;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.blockstate.Variant;
import de.bluecolored.bluemap.core.util.math.Color;
import de.bluecolored.bluemap.core.world.block.BlockNeighborhood;
import de.bluecolored.bluemap.core.world.LightData;
import dev.mw.fbbluemap.FBBlueMap;

import java.util.concurrent.atomic.AtomicBoolean;

/** Draws a block whose model is an OBJ model, where BlueMap would draw its (missing) elements */
public final class ObjBlocks
{
    private static final AtomicBoolean FAILURE_LOGGED = new AtomicBoolean();

    /**
     * Stands in for BlueMap's ResourceModelRenderer#render when the variant's model is an OBJ model.
     *
     * @return Whether it was (and the block was drawn here)
     */
    public static boolean render(ResourcePack pack, MeshEmitter emitter, RenderSettings settings,
                                 BlockNeighborhood block, Variant variant, TileModelView view, Color color)
    {
        if (!ObjModels.isObj(pack, variant.getModel().getFormatted()))
        {
            return false;
        }
        try
        {
            Mesh mesh = ObjModels.mesh(pack, variant.getModel().getFormatted());
            if (mesh == null)
            {
                return true;
            }
            LightData own = block.getLightData();
            int sun = own.getSkyLight(), blockLight = own.getBlockLight();
            LightData above = block.getNeighborBlock(0, 1, 0).getLightData();
            sun = Math.max(sun, above.getSkyLight());
            blockLight = Math.max(blockLight, above.getBlockLight());

            // BlueMap's cave removal, as for its own models
            if (block.isRemoveIfCave() && (settings.isCaveDetectionUsesBlockLight() ? Math.max(blockLight, sun) : sun) == 0)
            {
                return true;
            }

            int start = view.getStart();
            emitter.collectTopColor(color);
            emitter.emit(view, mesh, null, sun, blockLight);
            emitter.finishTopColor();
            view.initialize(start);
            if (variant.isTransformed())
            {
                view.transform(variant.getTransformMatrix());
            }
        }
        catch (RuntimeException e)
        {
            if (!FAILURE_LOGGED.getAndSet(true))
            {
                FBBlueMap.LOGGER.warn("Couldn't draw OBJ model {} (logged once)", variant.getModel(), e);
            }
        }
        return true;
    }

    private ObjBlocks() { }
}
