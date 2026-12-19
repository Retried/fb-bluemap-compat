package dev.mw.fbbluemap.mesh;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import de.bluecolored.bluemap.core.resources.ResourcePath;
import de.bluecolored.bluemap.core.util.Key;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.model.Model;
import dev.mw.fbbluemap.FBBlueMap;
import dev.mw.fbbluemap.bluemap.PackExtras;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The block models of a resource pack that Forge loads from OBJ files ({@code "loader": "forge:obj"}). BlueMap
 * reads such a model as one without elements and draws nothing, so the OBJ is read here, from the same jars and
 * folders BlueMap loaded the pack from, when BlueMap bakes it. Models inherit their parent's OBJ with their own
 * textures (Steam 'n' Rails' wooden tracks are Create's track models with other textures). The same pass reads
 * Minecraft's font ({@link FontGlyphs}).
 */
public final class ObjModels
{
    /** An OBJ model and how its texture coordinates are meant */
    public record Source(ObjMesh mesh, boolean flipV) { }

    private static final Object NO_MESH = new Object();
    private static final int MAX_CACHED = 4096;
    private static final AtomicBoolean FAILURE_LOGGED = new AtomicBoolean();

    /**
     * Called before BlueMap bakes the pack, while the models still name their parents: finds the models drawn
     * from an OBJ and reads it.
     *
     * @return The font files found on the way, for {@link #loadFont} once BlueMap has its textures
     */
    @Nullable
    public static FontGlyphs.FontFiles load(ResourcePack pack)
    {
        FontGlyphs.FontFiles fontFiles = null;
        Map<String, Source> result = PackExtras.of(pack).objModels();
        result.clear();
        PackExtras.of(pack).meshes().clear();
        try
        {
            Map<String, String> parents = new HashMap<>();
            Set<String> withElements = new HashSet<>();
            for (Map.Entry<Key, Model> entry : pack.getModels().entrySet())
            {
                String path = entry.getKey().getFormatted();
                Model model = entry.getValue();
                if (model.getParent() != null)
                {
                    parents.put(path, model.getParent().getFormatted());
                }
                if (model.getElements() != null)
                {
                    withElements.add(path);
                }
            }

            // Only a model without elements of its own or from a parent can be an OBJ model
            List<Key> candidates = new ArrayList<>();
            for (Key path : pack.getModels().keySet())
            {
                if (!inheritsElements(path.getFormatted(), parents, withElements))
                {
                    candidates.add(path);
                }
            }

            Map<String, Source> own = new HashMap<>();
            fontFiles = new FontGlyphs.FontFiles();
            FontGlyphs.FontFiles files = fontFiles;
            for (Path root : PackExtras.of(pack).roots())
            {
                forEachRoot(root, fsRoot ->
                {
                    readObjModels(fsRoot, candidates, own);
                    files.collect(fsRoot);
                });
            }
            if (own.isEmpty())
            {
                return fontFiles;
            }

            for (Key path : pack.getModels().keySet())
            {
                String current = path.getFormatted();
                for (int depth = 0; current != null && depth < 32; depth++)
                {
                    Source source = own.get(current);
                    if (source != null)
                    {
                        result.put(path.getFormatted(), source);
                        break;
                    }
                    current = parents.get(current);
                }
            }
            FBBlueMap.LOGGER.info("Read {} OBJ model(s) for BlueMap, drawing {} block model(s)", own.size(), result.size());
        }
        catch (RuntimeException e)
        {
            FBBlueMap.LOGGER.warn("Couldn't read the OBJ models of BlueMap's resources, they stay invisible", e);
        }
        return fontFiles;
    }

    /** Minecraft's font, read in the same pass over the resource roots: for the text of Create's display boards */
    public static void loadFont(ResourcePack pack, FontGlyphs.FontFiles files)
    {
        try
        {
            FontGlyphs font = FontGlyphs.build(files, pack);
            PackExtras.of(pack).setFont(font);
            if (font != null)
            {
                FBBlueMap.LOGGER.info("Read Minecraft's font for BlueMap: {} characters", font.size());
            }
        }
        catch (RuntimeException e)
        {
            FBBlueMap.LOGGER.warn("Couldn't read Minecraft's font, display boards are drawn without text", e);
        }
    }

    /** @return Whether this model is drawn from an OBJ */
    public static boolean isObj(ResourcePack pack, String modelPath)
    {
        return PackExtras.of(pack).objModels().containsKey(modelPath);
    }

    /**
     * @return The triangles of a model, with its textures: of its OBJ or, if it has none, of its elements (for
     * parts that Create draws from JSON models); null if it has neither
     */
    @Nullable
    public static Mesh mesh(ResourcePack pack, String modelPath)
    {
        Map<String, Object> cache = PackExtras.of(pack).meshes();
        Object mesh = cache.get(modelPath);
        if (mesh == null)
        {
            mesh = build(pack, modelPath);
            if (cache.size() >= MAX_CACHED)
            {
                cache.clear();
            }
            cache.put(modelPath, mesh);
        }
        return mesh == NO_MESH ? null : (Mesh) mesh;
    }

    private static Object build(ResourcePack pack, String modelPath)
    {
        try
        {
            Model model = pack.getModels().get(new ResourcePath<>(modelPath));
            if (model == null)
            {
                return NO_MESH;
            }
            Source source = PackExtras.of(pack).objModels().get(modelPath);
            Mesh mesh = source != null ? Mesh.of(source.mesh(), source.flipV(), model) : Mesh.ofElements(model);
            return mesh != null && mesh.triangleCount() > 0 ? mesh : NO_MESH;
        }
        catch (RuntimeException e)
        {
            if (!FAILURE_LOGGED.getAndSet(true))
            {
                FBBlueMap.LOGGER.warn("Couldn't make the triangles of model {} (logged once)", modelPath, e);
            }
            return NO_MESH;
        }
    }

    private static boolean inheritsElements(String path, Map<String, String> parents, Set<String> withElements)
    {
        String current = path;
        for (int depth = 0; current != null && depth < 32; depth++)
        {
            if (withElements.contains(current))
            {
                return true;
            }
            current = parents.get(current);
        }
        return false;
    }

    private static void readObjModels(Path root, List<Key> candidates, Map<String, Source> own)
    {
        Path assets = root.resolve("assets");
        if (!Files.isDirectory(assets))
        {
            return;
        }
        for (Key path : candidates)
        {
            Path namespace = assets.resolve(path.getNamespace());
            if (!Files.isDirectory(namespace))
            {
                continue;
            }
            Path json = namespace.resolve("models").resolve(path.getValue() + ".json");
            if (!Files.isRegularFile(json))
            {
                continue;
            }
            try
            {
                Source source = readObjModel(assets, json);
                if (source != null)
                {
                    // Like BlueMap: a later root replaces what an earlier one had
                    own.put(path.getFormatted(), source);
                }
            }
            catch (IOException | RuntimeException e)
            {
                FBBlueMap.LOGGER.debug("Couldn't read OBJ model {} from {}", path, root, e);
            }
        }
    }

    @Nullable
    private static Source readObjModel(Path assets, Path json) throws IOException
    {
        JsonObject model;
        try (Reader reader = Files.newBufferedReader(json, StandardCharsets.UTF_8))
        {
            JsonElement element = JsonParser.parseReader(reader);
            if (!element.isJsonObject())
            {
                return null;
            }
            model = element.getAsJsonObject();
        }
        if (!model.has("loader") || !model.get("loader").getAsString().endsWith(":obj") || !model.has("model"))
        {
            return null;
        }
        Path obj = resource(assets, model.get("model").getAsString());
        if (obj == null || !Files.isRegularFile(obj))
        {
            return null;
        }

        Map<String, String> materials = new HashMap<>();
        for (String line : Files.readAllLines(obj, StandardCharsets.UTF_8))
        {
            line = line.trim();
            if (!line.startsWith("mtllib "))
            {
                continue;
            }
            String library = line.substring("mtllib ".length()).trim();
            Path mtl = library.contains(":") ? resource(assets, library) : obj.resolveSibling(library);
            if (mtl != null && Files.isRegularFile(mtl))
            {
                try (Reader reader = Files.newBufferedReader(mtl, StandardCharsets.UTF_8))
                {
                    materials.putAll(ObjMesh.readMaterials(reader));
                }
            }
        }

        ObjMesh mesh;
        try (Reader reader = Files.newBufferedReader(obj, StandardCharsets.UTF_8))
        {
            mesh = ObjMesh.read(reader, materials);
        }
        if (mesh == null)
        {
            return null;
        }
        boolean flipV = model.has("flip_v") && model.get("flip_v").getAsBoolean();
        return new Source(mesh, flipV);
    }

    /** "create:models/block/track/diag.obj" -> assets/create/models/block/track/diag.obj */
    @Nullable
    private static Path resource(Path assets, String location)
    {
        int colon = location.indexOf(':');
        if (colon < 0)
        {
            return null;
        }
        return assets.resolve(location.substring(0, colon)).resolve(location.substring(colon + 1));
    }

    private interface RootConsumer
    {
        void accept(Path root);
    }

    /** Like BlueMap's ResourcePack#loadResourcePath: a folder as is, a jar or zip opened as a file system */
    private static void forEachRoot(Path root, RootConsumer consumer)
    {
        if (Files.isDirectory(root))
        {
            consumer.accept(root);
            return;
        }
        try (FileSystem fileSystem = FileSystems.newFileSystem(root, (ClassLoader) null))
        {
            for (Path fsRoot : fileSystem.getRootDirectories())
            {
                if (Files.isDirectory(fsRoot))
                {
                    consumer.accept(fsRoot);
                }
            }
        }
        catch (Exception e)
        {
            FBBlueMap.LOGGER.debug("Couldn't read {} for OBJ models", root, e);
        }
    }

    private ObjModels() { }
}
