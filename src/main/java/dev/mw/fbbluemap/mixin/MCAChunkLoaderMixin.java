package dev.mw.fbbluemap.mixin;

import de.bluecolored.bluemap.core.storage.compression.Compression;
import de.bluecolored.bluemap.core.world.mca.chunk.MCAChunk;
import de.bluecolored.bluemap.core.world.mca.chunk.MCAChunkLoader;
import dev.mw.fbbluemap.bluemap.ChunkCamos;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Every chunk BlueMap loads: framed blocks, copycats, tracks and display boards get what their block entity says.
 * BlueMap 5 keeps only the id and position of a block entity it doesn't know, so the chunk's NBT is read again,
 * only for chunks that have one of these.
 */
@Mixin(value = MCAChunkLoader.class, remap = false)
public abstract class MCAChunkLoaderMixin
{
    @Inject(method = "load([BIILde/bluecolored/bluemap/core/storage/compression/Compression;)Lde/bluecolored/bluemap/core/world/mca/chunk/MCAChunk;", at = @At("RETURN"), cancellable = true)
    private void fbbluemap$readCamos(byte[] data, int offset, int length, Compression compression, CallbackInfoReturnable<MCAChunk> cir)
    {
        MCAChunk chunk = cir.getReturnValue();
        MCAChunk wrapped = ChunkCamos.wrap(chunk, data, offset, length, compression);
        if (wrapped != chunk)
        {
            cir.setReturnValue(wrapped);
        }
    }
}
