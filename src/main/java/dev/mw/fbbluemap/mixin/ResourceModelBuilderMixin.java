package dev.mw.fbbluemap.mixin;

import de.bluecolored.bluemap.core.map.TextureGallery;
import de.bluecolored.bluemap.core.map.hires.BlockModelView;
import de.bluecolored.bluemap.core.map.hires.RenderSettings;
import de.bluecolored.bluemap.core.map.hires.blockmodel.ResourceModelBuilder;
import de.bluecolored.bluemap.core.resources.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.resources.resourcepack.blockstate.Variant;
import de.bluecolored.bluemap.core.util.math.Color;
import de.bluecolored.bluemap.core.world.BlockNeighborhood;
import dev.mw.fbbluemap.bluemap.ResourceModelBuilderAccess;
import dev.mw.fbbluemap.bluemap.TintContext;
import dev.mw.fbbluemap.mesh.MeshEmitter;
import dev.mw.fbbluemap.mesh.ObjBlocks;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Where BlueMap builds one model of a block: an OBJ model is drawn from its OBJ (BlueMap would draw nothing);
 * while BlueMap builds one of this mod's models, its tint comes from the camo (see BlockColorCalculatorMixin)
 */
@Mixin(value = ResourceModelBuilder.class, remap = false)
public abstract class ResourceModelBuilderMixin implements ResourceModelBuilderAccess
{
    @Shadow
    @Final
    private ResourcePack resourcePack;

    @Shadow
    @Final
    private TextureGallery textureGallery;

    @Shadow
    @Final
    private RenderSettings renderSettings;

    /** BlueMap makes a builder per tile it renders, used by one thread */
    @Unique
    private MeshEmitter fbbluemap$emitter;

    @Override
    public MeshEmitter fbbluemap$emitter()
    {
        if (fbbluemap$emitter == null)
        {
            fbbluemap$emitter = new MeshEmitter(resourcePack, textureGallery, renderSettings);
        }
        return fbbluemap$emitter;
    }

    @Inject(method = "build", at = @At("HEAD"), cancellable = true)
    private void fbbluemap$build(BlockNeighborhood<?> block, Variant variant, BlockModelView blockModel, Color color, CallbackInfo ci)
    {
        if (ObjBlocks.render(resourcePack, fbbluemap$emitter(), renderSettings, block, variant, blockModel, color))
        {
            ci.cancel();
            return;
        }
        TintContext.enter(variant.getModel());
    }

    @Inject(method = "build", at = @At("RETURN"))
    private void fbbluemap$exitCamoTint(BlockNeighborhood<?> block, Variant variant, BlockModelView blockModel, Color color, CallbackInfo ci)
    {
        TintContext.exit(variant.getModel());
    }
}
