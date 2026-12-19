package dev.mw.fbbluemap.bluemap;

import de.bluecolored.bluemap.core.resources.ResourcePath;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.model.Model;
import de.bluecolored.bluemap.core.util.Key;
import de.bluecolored.bluemap.core.world.BlockState;
import org.jetbrains.annotations.Nullable;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * BlueMap picks a block's tint (grass, foliage, water...) by its block state. While it draws one of this mod's
 * framed block models, this tells it the camo the model wears instead. Per render thread.
 */
public final class TintContext
{
    private static final ThreadLocal<BlockState> CURRENT = new ThreadLocal<>();
    private static final Map<String, BlockState> STATES = new ConcurrentHashMap<>();

    /** BlueMap starts drawing a model: only this mod's tinted models set the thread local */
    public static void enter(ResourcePath<Model> model)
    {
        String tint = CamoModels.tintOf(model);
        if (tint != null && !tint.isEmpty())
        {
            CURRENT.set(STATES.computeIfAbsent(tint, id -> new BlockState(Key.parse(id))));
        }
    }

    public static void exit(ResourcePath<Model> model)
    {
        if (CamoModels.NAMESPACE.equals(model.getNamespace()))
        {
            CURRENT.remove();
        }
    }

    /** @return The state to pick the tint by, or null to use the block's own */
    @Nullable
    public static BlockState current()
    {
        return CURRENT.get();
    }

    private TintContext() { }
}
