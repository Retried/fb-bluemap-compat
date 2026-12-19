package dev.mw.fbbluemap.mixin;

import de.bluecolored.bluemap.core.resources.pack.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.world.BlockProperties;
import de.bluecolored.bluemap.core.world.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** The properties of a block state without BlueMap's cache (for a framed block's camo, while that cache loads) */
@Mixin(value = ResourcePack.class, remap = false)
public interface ResourcePackAccessor
{
    @Invoker("loadBlockProperties")
    BlockProperties fbbluemap$loadBlockProperties(BlockState state);
}
