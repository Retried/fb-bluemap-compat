package dev.mw.fbbluemap.mixin;

import com.flowpowered.math.vector.Vector3i;
import de.bluecolored.bluemap.core.map.TextureGallery;
import de.bluecolored.bluemap.core.map.TileMetaConsumer;
import de.bluecolored.bluemap.core.map.hires.HiresModelRenderer;
import de.bluecolored.bluemap.core.map.hires.HiresTileModel;
import de.bluecolored.bluemap.core.map.hires.RenderSettings;
import de.bluecolored.bluemap.core.resources.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.world.World;
import dev.mw.fbbluemap.create.Contraptions;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Where BlueMap renders a tile's blocks: Create's contraptions are added after them */
@Mixin(value = HiresModelRenderer.class, remap = false)
public abstract class HiresModelRendererMixin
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

    @Inject(
            method = "render(Lde/bluecolored/bluemap/core/world/World;Lcom/flowpowered/math/vector/Vector3i;Lcom/flowpowered/math/vector/Vector3i;Lde/bluecolored/bluemap/core/map/hires/HiresTileModel;Lde/bluecolored/bluemap/core/map/TileMetaConsumer;)V",
            at = @At("TAIL")
    )
    private void fbbluemap$contraptions(World world, Vector3i modelMin, Vector3i modelMax, HiresTileModel model, TileMetaConsumer tileMetaConsumer, CallbackInfo ci)
    {
        Contraptions.render(world, modelMin, modelMax, model, resourcePack, textureGallery, renderSettings);
    }
}
