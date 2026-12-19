package dev.mw.fbbluemap.mixin;

import de.bluecolored.bluemap.core.map.hires.BlockModelView;
import de.bluecolored.bluemap.core.map.hires.blockmodel.BlockStateModelFactory;
import de.bluecolored.bluemap.core.map.hires.blockmodel.ResourceModelBuilder;
import de.bluecolored.bluemap.core.resources.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.util.math.Color;
import de.bluecolored.bluemap.core.world.BlockNeighborhood;
import de.bluecolored.bluemap.core.world.BlockState;
import dev.mw.fbbluemap.bluemap.CamoModels;
import dev.mw.fbbluemap.bluemap.ResourceModelBuilderAccess;
import dev.mw.fbbluemap.create.DisplayBoards;
import dev.mw.fbbluemap.create.DisplayState;
import dev.mw.fbbluemap.create.TrackCurves;
import dev.mw.fbbluemap.create.TrackState;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Where BlueMap's hires renderer picks a block's models: framed blocks and copycats get their shape and camo.
 * After a block is drawn, a train track gets its curves, a display board its text.
 */
@Mixin(value = BlockStateModelFactory.class, remap = false)
public abstract class BlockStateModelFactoryMixin
{
    @Shadow
    @Final
    private ResourcePack resourcePack;

    @Shadow
    @Final
    private ResourceModelBuilder resourceModelBuilder;

    @Redirect(
            method = "renderModel",
            at = @At(
                    value = "INVOKE",
                    target = "Lde/bluecolored/bluemap/core/resources/resourcepack/ResourcePack;getBlockState(Lde/bluecolored/bluemap/core/world/BlockState;)Lde/bluecolored/bluemap/core/resources/resourcepack/blockstate/BlockState;"
            )
    )
    private de.bluecolored.bluemap.core.resources.resourcepack.blockstate.BlockState fbbluemap$framedModel(ResourcePack pack, BlockState state)
    {
        return CamoModels.blockState(pack, state);
    }

    @Inject(
            method = "render(Lde/bluecolored/bluemap/core/world/BlockNeighborhood;Lde/bluecolored/bluemap/core/world/BlockState;Lde/bluecolored/bluemap/core/map/hires/BlockModelView;Lde/bluecolored/bluemap/core/util/math/Color;)V",
            at = @At("TAIL")
    )
    private void fbbluemap$extras(BlockNeighborhood<?> block, BlockState state, BlockModelView blockModel, Color blockColor, CallbackInfo ci)
    {
        if (state instanceof TrackState track)
        {
            TrackCurves.render(resourcePack, ((ResourceModelBuilderAccess) resourceModelBuilder).fbbluemap$emitter(), block, track, blockModel);
        }
        else if (state instanceof DisplayState display)
        {
            DisplayBoards.render(resourcePack, ((ResourceModelBuilderAccess) resourceModelBuilder).fbbluemap$emitter(), block, display, blockModel);
        }
    }
}
