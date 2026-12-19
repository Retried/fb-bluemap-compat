package dev.mw.fbbluemap.mixin;

import de.bluecolored.bluemap.core.mca.MCAChunk;
import de.bluecolored.bluemap.core.mca.MCAWorld;
import de.bluecolored.shadow.querz.nbt.CompoundTag;
import dev.mw.fbbluemap.bluemap.ChunkCamos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Every chunk BlueMap loads: framed blocks get their camo from the chunk's block entities */
@Mixin(value = MCAChunk.class, remap = false)
public abstract class MCAChunkMixin
{
    @Inject(method = "create", at = @At("RETURN"), cancellable = true)
    private static void fbbluemap$readCamos(MCAWorld world, CompoundTag chunkTag, CallbackInfoReturnable<MCAChunk> cir)
    {
        MCAChunk chunk = cir.getReturnValue();
        MCAChunk wrapped = ChunkCamos.wrap(world, chunkTag, chunk);
        if (wrapped != chunk)
        {
            cir.setReturnValue(wrapped);
        }
    }
}
