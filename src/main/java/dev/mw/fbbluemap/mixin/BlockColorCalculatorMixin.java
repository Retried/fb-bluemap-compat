package dev.mw.fbbluemap.mixin;

import de.bluecolored.bluemap.core.world.BlockState;
import dev.mw.fbbluemap.bluemap.CamoBlockState;
import dev.mw.fbbluemap.bluemap.TintContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** BlueMap looks up a block's tint by its id: a framed block is tinted like the camo it wears */
@Mixin(targets = "de.bluecolored.bluemap.core.resources.BlockColorCalculatorFactory$BlockColorCalculator", remap = false)
public abstract class BlockColorCalculatorMixin
{
    @Redirect(
            method = "getBlockColor",
            at = @At(value = "INVOKE", target = "Lde/bluecolored/bluemap/core/world/BlockState;getFormatted()Ljava/lang/String;")
    )
    private String fbbluemap$camoTint(BlockState state)
    {
        if (state instanceof CamoBlockState)
        {
            String camo = TintContext.current();
            if (camo != null)
            {
                return camo;
            }
        }
        return state.getFormatted();
    }
}
