package dev.mw.fbbluemap.mixin;

import de.bluecolored.bluemap.core.resources.BlockPropertiesConfig;
import de.bluecolored.bluemap.core.resources.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.world.BlockProperties;
import de.bluecolored.bluemap.core.world.BlockState;
import dev.mw.fbbluemap.bluemap.CamoModels;
import dev.mw.fbbluemap.bluemap.PackExtras;
import dev.mw.fbbluemap.mesh.FontGlyphs;
import dev.mw.fbbluemap.mesh.ObjModels;
import org.jetbrains.annotations.Nullable;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * BlueMap works out per block state whether it hides its neighbours' faces (culling) and darkens their corners
 * (occluding): for a framed block or copycat, from its shape and camo instead of its own model. Also keeps what
 * this mod makes for the resource pack (see {@link PackExtras}), and reads its OBJ models when it's baked.
 */
@Mixin(value = ResourcePack.class, remap = false)
public abstract class ResourcePackMixin implements PackExtras
{
    @Unique
    private final Map<String, Object> fbbluemap$camoModels = new ConcurrentHashMap<>();

    @Unique
    private final Map<String, ObjModels.Source> fbbluemap$objModels = new ConcurrentHashMap<>();

    @Unique
    private final Map<String, Object> fbbluemap$meshes = new ConcurrentHashMap<>();

    @Unique
    private final List<Path> fbbluemap$roots = new ArrayList<>();

    @Unique
    @Nullable
    private volatile FontGlyphs fbbluemap$font;

    @Override
    public Map<String, Object> fbbluemap$camoModels()
    {
        return fbbluemap$camoModels;
    }

    @Override
    public Map<String, ObjModels.Source> fbbluemap$objModels()
    {
        return fbbluemap$objModels;
    }

    @Override
    public Map<String, Object> fbbluemap$meshes()
    {
        return fbbluemap$meshes;
    }

    @Override
    public List<Path> fbbluemap$roots()
    {
        return fbbluemap$roots;
    }

    @Override
    @Nullable
    public FontGlyphs fbbluemap$font()
    {
        return fbbluemap$font;
    }

    @Override
    public void fbbluemap$setFont(@Nullable FontGlyphs font)
    {
        fbbluemap$font = font;
    }

    @Inject(method = "loadResources(Ljava/lang/Iterable;)V", at = @At("HEAD"))
    private void fbbluemap$keepRoots(Iterable<Path> roots, CallbackInfo ci)
    {
        fbbluemap$roots.clear();
        roots.forEach(fbbluemap$roots::add);
    }

    /** Before BlueMap resolves the models' parents (and forgets them) */
    @Inject(method = "bake", at = @At("HEAD"))
    private void fbbluemap$readObjModels(CallbackInfo ci)
    {
        ObjModels.load((ResourcePack) (Object) this);
    }

    @Redirect(
            method = "loadBlockProperties",
            at = @At(
                    value = "INVOKE",
                    target = "Lde/bluecolored/bluemap/core/resources/resourcepack/ResourcePack;getBlockState(Lde/bluecolored/bluemap/core/world/BlockState;)Lde/bluecolored/bluemap/core/resources/resourcepack/blockstate/BlockState;"
            )
    )
    private de.bluecolored.bluemap.core.resources.resourcepack.blockstate.BlockState fbbluemap$framedModel(ResourcePack pack, BlockState state)
    {
        return CamoModels.blockState(pack, state);
    }

    @Redirect(
            method = "loadBlockProperties",
            at = @At(
                    value = "INVOKE",
                    target = "Lde/bluecolored/bluemap/core/resources/BlockPropertiesConfig;getBlockProperties(Lde/bluecolored/bluemap/core/world/BlockState;)Lde/bluecolored/bluemap/core/world/BlockProperties;"
            )
    )
    private BlockProperties fbbluemap$framedProperties(BlockPropertiesConfig config, BlockState state)
    {
        return CamoModels.blockProperties((ResourcePack) (Object) this, config, state);
    }
}
