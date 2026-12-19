package dev.mw.fbbluemap.mixin;

import de.bluecolored.bluemap.core.world.block.BlockAccess;
import de.bluecolored.bluemap.core.world.block.ExtendedBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** The block a BlueMap renderer is drawing, to get at its world (for light further away than its neighbours) */
@Mixin(value = ExtendedBlock.class, remap = false)
public interface ExtendedBlockAccessor
{
    @Accessor("blockAccess")
    BlockAccess fbbluemap$blockAccess();
}
