package dev.mw.fbbluemap.bluemap;

import de.bluecolored.bluemap.core.resources.ResourcePath;
import de.bluecolored.bluemap.core.resources.resourcepack.blockmodel.BlockModel;
import org.jetbrains.annotations.Nullable;

/**
 * BlueMap picks a block's tint (grass, foliage, water...) by its block id. While it builds one of this mod's
 * framed block models, this tells it the id of the camo the model wears instead. Per render thread.
 */
public final class TintContext
{
    private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();

    /** BlueMap starts building a model: only this mod's models touch the thread local */
    public static void enter(ResourcePath<BlockModel> model)
    {
        String tint = CamoModels.tintOf(model);
        if (tint != null)
        {
            CURRENT.set(tint);
        }
    }

    public static void exit(ResourcePath<BlockModel> model)
    {
        if (CamoModels.NAMESPACE.equals(model.getNamespace()))
        {
            CURRENT.remove();
        }
    }

    /** @return The id to pick the tint by, or null to use the block's own id */
    @Nullable
    public static String current()
    {
        String tint = CURRENT.get();
        return tint == null || tint.isEmpty() ? null : tint;
    }

    private TintContext() { }
}
