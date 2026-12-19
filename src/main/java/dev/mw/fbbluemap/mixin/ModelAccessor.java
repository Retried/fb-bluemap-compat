package dev.mw.fbbluemap.mixin;

import de.bluecolored.bluemap.core.resources.pack.resourcepack.model.Model;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** BlueMap only counts a model as culling and occluding if it has one full cube element */
@Mixin(value = Model.class, remap = false)
public interface ModelAccessor
{
    @Accessor("culling")
    void fbbluemap$setCulling(boolean culling);

    @Accessor("occluding")
    void fbbluemap$setOccluding(boolean occluding);
}
