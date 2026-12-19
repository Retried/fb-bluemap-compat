package dev.mw.fbbluemap.bluemap;

import de.bluecolored.bluemap.core.resources.pack.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.ResourcePackExtension;
import de.bluecolored.bluemap.core.util.Key;
import de.bluecolored.bluemap.core.world.BlockProperties;
import de.bluecolored.bluemap.core.world.BlockState;
import dev.mw.fbbluemap.mesh.FontGlyphs;
import dev.mw.fbbluemap.mesh.ObjModels;
import org.jetbrains.annotations.Nullable;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * What this mod keeps per BlueMap resource pack, as an extension BlueMap creates with every pack (it makes a new
 * one when it reloads, so all of it goes with the old one). It also reads the OBJ models and the font when BlueMap
 * loads the pack, and gives framed blocks the properties of their camo.
 */
public final class PackExtras implements ResourcePackExtension
{
    public static final ResourcePack.Extension<PackExtras> TYPE = new ResourcePack.Extension<>()
    {
        private final Key key = new Key("fbbluemap", "extras");

        @Override
        public Key getKey()
        {
            return key;
        }

        @Override
        public PackExtras create(ResourcePack pack)
        {
            return new PackExtras(pack);
        }
    };

    /** Called once, before BlueMap loads its first resource pack */
    public static void register()
    {
        ResourcePack.Extension.REGISTRY.register(TYPE);
    }

    public static PackExtras of(ResourcePack pack)
    {
        PackExtras extras = pack.getExtension(TYPE);
        if (extras == null)
        {
            throw new IllegalStateException("BlueMap's resource pack was made before " + TYPE.getKey() + " was registered");
        }
        return extras;
    }

    private final ResourcePack pack;
    private final Map<String, Object> camoModels = new ConcurrentHashMap<>();
    private final Map<String, ObjModels.Source> objModels = new ConcurrentHashMap<>();
    private final Map<String, Object> meshes = new ConcurrentHashMap<>();
    private final List<Path> roots = new ArrayList<>();
    @Nullable
    private volatile FontGlyphs font;
    @Nullable
    private volatile FontGlyphs.FontFiles fontFiles;

    private PackExtras(ResourcePack pack)
    {
        this.pack = pack;
    }

    /** The models are loaded, their parents not yet applied (BlueMap forgets them then): read the OBJ models */
    @Override
    public void loadResources(Iterable<Path> roots)
    {
        this.roots.clear();
        roots.forEach(this.roots::add);
        fontFiles = ObjModels.load(pack);
    }

    /** The textures are loaded and baked: add the font's */
    @Override
    public void bake()
    {
        FontGlyphs.FontFiles files = fontFiles;
        fontFiles = null;
        if (files != null)
        {
            ObjModels.loadFont(pack, files);
        }
    }

    @Override
    public void getBlockProperties(BlockState blockState, BlockProperties.Builder propertiesBuilder)
    {
        CamoModels.blockProperties(pack, blockState, propertiesBuilder);
    }

    /** Per {@link CamoBlockState#key()}: its block state resource, or a marker for "draw it as before" */
    public Map<String, Object> camoModels()
    {
        return camoModels;
    }

    /** Per model path: the OBJ model it's drawn with (its own or its parent's), filled when the pack is loaded */
    public Map<String, ObjModels.Source> objModels()
    {
        return objModels;
    }

    /** Per model path: its triangles, with its textures, made when first drawn */
    public Map<String, Object> meshes()
    {
        return meshes;
    }

    /** The folders and files the resource pack was loaded from, in order */
    public List<Path> roots()
    {
        return roots;
    }

    /** Minecraft's default font, read when the pack is loaded; null if it isn't there */
    @Nullable
    public FontGlyphs font()
    {
        return font;
    }

    public void setFont(@Nullable FontGlyphs font)
    {
        this.font = font;
    }
}
