package dev.mw.fbbluemap.mixin;

import de.bluecolored.bluemap.core.map.TextureGallery;
import de.bluecolored.bluemap.core.map.hires.RenderSettings;
import de.bluecolored.bluemap.core.map.hires.TileModelView;
import de.bluecolored.bluemap.core.map.hires.block.ResourceModelRenderer;
import de.bluecolored.bluemap.core.map.hires.block.color.BlockColorCalculator;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.blockstate.Variant;
import de.bluecolored.bluemap.core.util.math.Color;
import de.bluecolored.bluemap.core.world.BlockState;
import de.bluecolored.bluemap.core.world.block.BlockAccess;
import de.bluecolored.bluemap.core.world.block.BlockNeighborhood;
import dev.mw.fbbluemap.bluemap.TintContext;
import dev.mw.fbbluemap.mesh.MeshEmitter;
import dev.mw.fbbluemap.mesh.ObjBlocks;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Where BlueMap draws one model of a block: an OBJ model is drawn from its OBJ (BlueMap would draw nothing);
 * while BlueMap draws one of this mod's models, its tint (grass, foliage, water...) comes from the camo.
 */
@Mixin(value = ResourceModelRenderer.class, remap = false)
public abstract class ResourceModelRendererMixin
{
    @Unique
    private ResourcePack fbbluemap$pack;

    @Unique
    private RenderSettings fbbluemap$settings;

    /** BlueMap makes a renderer per render thread */
    @Unique
    private MeshEmitter fbbluemap$emitter;

    @Inject(method = "<init>", at = @At("RETURN"))
    private void fbbluemap$init(ResourcePack resourcePack, TextureGallery textureGallery, RenderSettings renderSettings, CallbackInfo ci)
    {
        fbbluemap$pack = resourcePack;
        fbbluemap$settings = renderSettings;
        fbbluemap$emitter = new MeshEmitter(resourcePack, textureGallery, renderSettings);
    }

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void fbbluemap$render(BlockNeighborhood block, Variant variant, TileModelView tileModel, Color color, CallbackInfo ci)
    {
        if (ObjBlocks.render(fbbluemap$pack, fbbluemap$emitter, fbbluemap$settings, block, variant, tileModel, color))
        {
            ci.cancel();
            return;
        }
        TintContext.enter(variant.getModel());
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void fbbluemap$exitCamoTint(BlockNeighborhood block, Variant variant, TileModelView tileModel, Color color, CallbackInfo ci)
    {
        TintContext.exit(variant.getModel());
    }

    /** BlueMap picks the tint by the block's state: a framed block is tinted like the camo it wears */
    @Redirect(
            method = "createElementFace",
            at = @At(
                    value = "INVOKE",
                    target = "Lde/bluecolored/bluemap/core/map/hires/block/color/BlockColorCalculator;getBlockColor(Lde/bluecolored/bluemap/core/world/block/BlockAccess;Lde/bluecolored/bluemap/core/util/math/Color;)Lde/bluecolored/bluemap/core/util/math/Color;"
            )
    )
    private Color fbbluemap$camoTint(BlockColorCalculator calculator, BlockAccess block, Color target)
    {
        BlockState camo = TintContext.current();
        return camo != null ? calculator.getBlockColor(block, camo, target) : calculator.getBlockColor(block, target);
    }
}
