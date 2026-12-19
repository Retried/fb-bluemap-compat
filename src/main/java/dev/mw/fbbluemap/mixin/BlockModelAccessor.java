package dev.mw.fbbluemap.mixin;

import de.bluecolored.bluemap.core.resources.resourcepack.blockmodel.BlockModel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** BlueMap only counts a model as culling and occluding if it has one full cube element */
@Mixin(value = BlockModel.class, remap = false)
public interface BlockModelAccessor
{
    @Accessor("culling")
    void fbbluemapSetCulling(boolean culling);

    @Accessor("occluding")
    void fbbluemapSetOccluding(boolean occluding);
}
