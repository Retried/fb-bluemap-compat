package dev.mw.fbbluemap.mixin;

import de.bluecolored.bluemap.core.map.TextureGallery;
import de.bluecolored.bluemap.core.map.hires.RenderSettings;
import de.bluecolored.bluemap.core.map.hires.TileModelView;
import de.bluecolored.bluemap.core.map.hires.block.BlockStateModelRenderer;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.util.math.Color;
import de.bluecolored.bluemap.core.world.BlockState;
import de.bluecolored.bluemap.core.world.block.BlockNeighborhood;
import dev.mw.fbbluemap.bluemap.CamoModels;
import dev.mw.fbbluemap.create.DisplayBoards;
import dev.mw.fbbluemap.create.DisplayState;
import dev.mw.fbbluemap.create.TrackCurves;
import dev.mw.fbbluemap.create.TrackState;
import dev.mw.fbbluemap.mesh.MeshEmitter;
import dev.mw.fbbluemap.snow.SnowCoveredState;
import de.bluecolored.bluemap.core.util.Key;
import java.util.Map;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Where BlueMap's hires renderer picks a block's models: framed blocks and copycats get their shape and camo.
 * After a block is drawn, a train track gets its curves, a display board its text.
 */
@Mixin(value = BlockStateModelRenderer.class, remap = false)
public abstract class BlockStateModelRendererMixin
{
    @Shadow
    @Final
    private ResourcePack resourcePack;

    /** BlueMap makes a renderer per render thread */
    @Unique
    private MeshEmitter fbbluemap$emitter;

    /** The color of a block under Snow! Real Magic's snow, while it is drawn */
    @Unique
    private final Color fbbluemap$coveredColor = new Color();

    /** The 2 pixels of snow on a slab under snow */
    @Unique
    private static final BlockState FBBLUEMAP$SNOW_LAYER = new BlockState(Key.minecraft("snow"), Map.of("layers", "1"));

    @Shadow
    public abstract void render(BlockNeighborhood block, BlockState blockState, TileModelView tileModel, Color blockColor);

    @Inject(method = "<init>", at = @At("RETURN"))
    private void fbbluemap$init(ResourcePack resourcePack, TextureGallery textureGallery, RenderSettings renderSettings, CallbackInfo ci)
    {
        fbbluemap$emitter = new MeshEmitter(resourcePack, textureGallery, renderSettings);
    }

    @Redirect(
            method = "renderModel",
            at = @At(
                    value = "INVOKE",
                    target = "Lde/bluecolored/bluemap/core/resources/pack/resourcepack/ResourcePack;getBlockState(Lde/bluecolored/bluemap/core/world/BlockState;)Lde/bluecolored/bluemap/core/resources/pack/resourcepack/blockstate/BlockState;"
            )
    )
    private de.bluecolored.bluemap.core.resources.pack.resourcepack.blockstate.BlockState fbbluemap$framedModel(ResourcePack pack, BlockState state)
    {
        return CamoModels.blockState(pack, state);
    }

    @Inject(
            method = "render(Lde/bluecolored/bluemap/core/world/block/BlockNeighborhood;Lde/bluecolored/bluemap/core/world/BlockState;Lde/bluecolored/bluemap/core/map/hires/TileModelView;Lde/bluecolored/bluemap/core/util/math/Color;)V",
            at = @At("TAIL")
    )
    private void fbbluemap$extras(BlockNeighborhood block, BlockState state, TileModelView tileModel, Color blockColor, CallbackInfo ci)
    {
        if (state instanceof TrackState track)
        {
            TrackCurves.render(resourcePack, fbbluemap$emitter, block, track, tileModel);
        }
        else if (state instanceof DisplayState display)
        {
            DisplayBoards.render(resourcePack, fbbluemap$emitter, block, display, tileModel);
        }
        else if (state instanceof SnowCoveredState snow)
        {
            // Snow! Real Magic's model is only the snow: the block under it is drawn too
            int start = tileModel.getStart();
            // the snow lies on the covered block's faces (stairs, walls): lift it a bit so the two don't flicker
            tileModel.translate(0, 0.01f, 0);
            Color covered = fbbluemap$coveredColor;
            render(block, snow.covered(), tileModel.initialize(), covered);
            if (snow.isSlab())
            {
                TileModelView layer = tileModel.initialize();
                render(block, FBBLUEMAP$SNOW_LAYER, layer, covered);
                layer.translate(0, 0.5f, 0);
            }
            tileModel.initialize(start);
            if (blockColor.a == 0)
            {
                // the snowy slab's own model is empty: the far-away map takes the covered block's color
                blockColor.set(covered);
            }
        }
    }
}
