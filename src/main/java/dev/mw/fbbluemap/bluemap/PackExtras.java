package dev.mw.fbbluemap.bluemap;

import dev.mw.fbbluemap.mesh.FontGlyphs;
import dev.mw.fbbluemap.mesh.ObjModels;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Added to BlueMap's ResourcePack (by mixin.ResourcePackMixin): what this mod keeps per resource pack. BlueMap
 * makes a new resource pack when it reloads, so all of it goes with the old one.
 */
public interface PackExtras
{
    /** Per {@link CamoBlockState#key()}: its block state resource, or a marker for "draw it as before" */
    Map<String, Object> fbbluemap$camoModels();

    /** Per model path: the OBJ model it's drawn with (its own or its parent's), filled when the pack is baked */
    Map<String, ObjModels.Source> fbbluemap$objModels();

    /** Per model path: its triangles, with its textures, made when first drawn */
    Map<String, Object> fbbluemap$meshes();

    /** The folders and files the resource pack was loaded from, in order */
    List<Path> fbbluemap$roots();

    /** Minecraft's default font, read when the pack is baked; null if it isn't there */
    @Nullable
    FontGlyphs fbbluemap$font();

    void fbbluemap$setFont(@Nullable FontGlyphs font);
}
