package dev.mw.fbbluemap.bluemap;

import com.flowpowered.math.vector.Vector3f;
import com.flowpowered.math.vector.Vector3i;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import de.bluecolored.bluemap.core.map.hires.block.BlockRendererType;
import de.bluecolored.bluemap.core.resources.ResourcePath;
import de.bluecolored.bluemap.core.resources.adapter.ResourcesGson;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.blockstate.Variant;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.model.Element;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.model.Face;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.model.Model;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.model.TextureVariable;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.texture.Texture;
import de.bluecolored.bluemap.core.util.Key;
import de.bluecolored.bluemap.core.util.Direction;
import de.bluecolored.bluemap.core.util.math.VectorM3f;
import de.bluecolored.bluemap.core.world.BlockProperties;
import de.bluecolored.bluemap.core.world.BlockState;
import dev.mw.fbbluemap.FBBlueMap;
import dev.mw.fbbluemap.domum.MaterialBlockState;
import dev.mw.fbbluemap.mixin.ModelAccessor;
import dev.mw.fbbluemap.mixin.ResourcePackAccessor;
import dev.mw.fbbluemap.shape.FramedGeometry;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;

/**
 * Builds the models BlueMap draws framed blocks with: the block's real shape ({@link FramedGeometry}), wearing
 * the textures of its camo, side by side (a log camo keeps its bark on the sides and its rings on the ends),
 * tinted like the camo (grass, leaves, water). A double block gets one model per part, each in its own camo.
 * Bare framed blocks keep the frame texture of their own model. Domum Ornamentum's blocks keep their model, with
 * the textures of the materials they're made of.
 * <p>
 * The models are made in memory, from JSON, by BlueMap's own model loader, the way it loads resource pack
 * models, and cached per resource pack (BlueMap makes a new one when it reloads).
 */
public final class CamoModels
{
    public static final String NAMESPACE = "fbbluemap";
    private static final String TINT_PREFIX = "tint/";
    /** What FramedBlocks shows on a framed block without camo */
    private static final String FRAME_TEXTURE = "framedblocks:block/framed_block";

    /** Most layers taken from a camo model (grass blocks have two: the block and the tinted side overlay) */
    private static final int MAX_LAYERS = 3;
    private static final int MAX_CACHED = 20_000;
    private static final Object NONE = new Object();
    private static final AtomicLong IDS = new AtomicLong();
    private static final AtomicBoolean FAILURE_LOGGED = new AtomicBoolean();
    private static final AtomicBoolean FIRST_MODEL_LOGGED = new AtomicBoolean();

    /**
     * Stands in for {@link ResourcePack#getBlockState(BlockState)} where BlueMap picks a block's model: a framed
     * block gets its shape and camo, everything else what BlueMap would use anyway.
     */
    public static de.bluecolored.bluemap.core.resources.pack.resourcepack.blockstate.BlockState blockState(ResourcePack pack, BlockState state)
    {
        if (state instanceof CamoBlockState framed)
        {
            var resource = resource(pack, framed);
            if (resource != null)
            {
                return resource;
            }
        }
        else if (state instanceof MaterialBlockState block)
        {
            var resource = resource(pack, block);
            if (resource != null)
            {
                return resource;
            }
        }
        return pack.getBlockState(state);
    }

    /**
     * The properties of a framed block (BlueMap asks the resource pack's extensions first): it takes the
     * properties of its camo (glass doesn't occlude and hides faces between identical neighbours), on its own
     * shape (a slab never hides its neighbours' faces). A Domum Ornamentum block takes those of its model in its
     * materials (a timber frame around glass doesn't hide what's behind it).
     */
    public static void blockProperties(ResourcePack pack, BlockState state, BlockProperties.Builder properties)
    {
        if (state instanceof MaterialBlockState block)
        {
            var resource = resource(pack, block);
            if (resource != null)
            {
                boolean[] solid = new boolean[2];
                resource.forEach(state, 0, 0, 0, variant ->
                {
                    Model model = variant.getModel().getResource(pack.getModels()::get);
                    if (model != null)
                    {
                        solid[0] |= model.isCulling();
                        solid[1] |= model.isOccluding();
                    }
                });
                properties.culling(solid[0]).occluding(solid[1]);
            }
            return;
        }
        if (!(state instanceof CamoBlockState framed) || resource(pack, framed) == null)
        {
            return;
        }
        FramedGeometry geometry = framed.geometry();
        BlockState camo = framed.camo(0) != null ? framed.camo(0) : framed.camo(1);
        // Not through BlueMap's cache: this runs while it loads another entry of it
        properties.from(((ResourcePackAccessor) pack).fbbluemap$loadBlockProperties(camo != null ? camo : framed.framed()));
        properties.randomOffset(false).alwaysWaterlogged(false);
        if (geometry == null || !geometry.fullCube())
        {
            properties.culling(false).occluding(false);
        }
    }

    /** @return The camo a synthetic model of this mod is tinted like, or null for any other model */
    @Nullable
    public static String tintOf(ResourcePath<Model> model)
    {
        if (!NAMESPACE.equals(model.getNamespace()))
        {
            return null;
        }
        String value = model.getValue();
        if (!value.startsWith(TINT_PREFIX))
        {
            return "";
        }
        // tint/<namespace>/<path>/<id>
        String id = value.substring(TINT_PREFIX.length(), value.lastIndexOf('/'));
        int slash = id.indexOf('/');
        return id.substring(0, slash) + ":" + id.substring(slash + 1);
    }

    @Nullable
    private static de.bluecolored.bluemap.core.resources.pack.resourcepack.blockstate.BlockState resource(ResourcePack pack, CamoBlockState state)
    {
        return cached(pack, state.key(), () -> build(pack, state));
    }

    @Nullable
    private static de.bluecolored.bluemap.core.resources.pack.resourcepack.blockstate.BlockState resource(ResourcePack pack, MaterialBlockState state)
    {
        return cached(pack, state.key(), () -> buildMaterials(pack, state));
    }

    @Nullable
    private static de.bluecolored.bluemap.core.resources.pack.resourcepack.blockstate.BlockState cached(ResourcePack pack, String key, Supplier<Object> builder)
    {
        Map<String, Object> cache = PackExtras.of(pack).camoModels();
        Object resource = cache.get(key);
        if (resource == null)
        {
            try
            {
                resource = builder.get();
            }
            catch (RuntimeException e)
            {
                if (!FAILURE_LOGGED.getAndSet(true))
                {
                    FBBlueMap.LOGGER.warn("Couldn't build the BlueMap model of {}, it's drawn as before (logged once)", key, e);
                }
                resource = NONE;
            }
            if (cache.size() >= MAX_CACHED)
            {
                cache.clear();
            }
            cache.put(key, resource);
        }
        return resource == NONE ? null : (de.bluecolored.bluemap.core.resources.pack.resourcepack.blockstate.BlockState) resource;
    }

    private static Object build(ResourcePack pack, CamoBlockState state)
    {
        if (!hasPlainCubeModel(pack, state))
        {
            // A framed block with a model of its own (torches, levers, buttons, pressure plates, ladders...)
            return buildOwnModel(pack, state);
        }
        FramedGeometry geometry = state.geometry();
        if (geometry == null)
        {
            return NONE;
        }

        Look[] looks = new Look[geometry.partCount()];
        for (int part = 0; part < looks.length; part++)
        {
            BlockState camo = state.camo(part);
            Look look = camo != null ? lookOf(pack, camo) : null;
            if (look == null)
            {
                // Bare (or a camo BlueMap has no model for): the frame texture of the block's own model
                look = lookOf(pack, state.framed());
            }
            if (look == null)
            {
                return NONE;
            }
            looks[part] = look;
        }

        boolean culling = geometry.fullCube();
        boolean occluding = geometry.fullCube();
        for (Look look : looks)
        {
            culling &= look.culling;
            occluding &= look.occluding;
        }

        Map<String, Model> models = new HashMap<>();
        JsonArray multipart = new JsonArray();
        for (int part = 0; part < looks.length; part++)
        {
            JsonObject modelJson = modelJson(geometry, part, looks[part], state.assembled());
            if (modelJson == null)
            {
                continue;
            }
            Model model = ResourcesGson.INSTANCE.fromJson(modelJson, Model.class);
            model.optimize(pack.getTextures());
            model.applyParent(pack.getModels());
            model.calculateProperties(pack.getTextures());
            ((ModelAccessor) model).fbbluemap$setCulling(culling);
            ((ModelAccessor) model).fbbluemap$setOccluding(occluding);

            String tint = looks[part].tint;
            String path = NAMESPACE + ":" + (tint != null ? TINT_PREFIX + tint.replace(':', '/') + "/" : "camo/") + IDS.incrementAndGet();
            models.put(path, model);

            JsonObject apply = new JsonObject();
            apply.addProperty("model", path);
            JsonObject entry = new JsonObject();
            entry.add("apply", apply);
            multipart.add(entry);
        }
        if (models.isEmpty())
        {
            return NONE;
        }

        JsonObject blockStateJson = new JsonObject();
        blockStateJson.add("multipart", multipart);
        var resource = ResourcesGson.INSTANCE.fromJson(blockStateJson, de.bluecolored.bluemap.core.resources.pack.resourcepack.blockstate.BlockState.class);
        // The models aren't in the resource pack: hand them to the variants directly
        resource.forEach(state, 0, 0, 0, variant -> variant.getModel().setResource(models.get(variant.getModel().getFormatted())));

        if (!FIRST_MODEL_LOGGED.getAndSet(true))
        {
            FBBlueMap.LOGGER.info("Drawing framed blocks in their shape and camo on BlueMap (first: {})", state);
        }
        return resource;
    }

    /**
     * Framed blocks with a model of their own keep it, with the camo (or, when bare, the frame) drawn where the
     * model has a texture BlueMap doesn't know. FramedBlocks fills those in game: "forge:white" (not in the mods
     * folder BlueMap reads) or texture variables it never defines, which BlueMap would draw as missing textures.
     */
    private static Object buildOwnModel(ResourcePack pack, CamoBlockState state)
    {
        BlockState camo = state.camo(0) != null ? state.camo(0) : state.camo(1);
        Look look = camo != null ? lookOf(pack, camo) : null;
        return retextured(pack, state.framed(), state, look != null ? look.tint : null, (texture, side) ->
        {
            if (texture != null && pack.getTextures().containsKey(texture))
            {
                return null;
            }
            if (look != null)
            {
                Layer layer = look.layers.get(0);
                if (layer.textures[side] != null)
                {
                    return new FaceTexture(layer.textures[side], layer.tinted[side] ? 0 : -1);
                }
                String camoTexture = firstTexture(layer);
                if (camoTexture != null)
                {
                    return new FaceTexture(camoTexture, -1);
                }
            }
            return new FaceTexture(FRAME_TEXTURE, -1);
        });
    }

    /**
     * A Domum Ornamentum block keeps its model. Like in the game, each placeholder texture is swapped for the
     * texture its material has on that side, where the model has it and without the material's tint.
     */
    private static Object buildMaterials(ResourcePack pack, MaterialBlockState state)
    {
        Map<BlockState, Optional<Look>> looks = new HashMap<>();
        return retextured(pack, state.block(), state, null, (texture, side) ->
        {
            BlockState material = texture != null ? state.material(texture.getFormatted()) : null;
            Look look = material != null ? looks.computeIfAbsent(material, m -> Optional.ofNullable(lookOf(pack, m))).orElse(null) : null;
            if (look == null)
            {
                return null;
            }
            Layer layer = look.layers.get(0);
            String materialTexture = layer.textures[side] != null ? layer.textures[side] : firstTexture(layer);
            return materialTexture != null ? new FaceTexture(materialTexture, -1) : null;
        });
    }

    private record FaceTexture(String texture, int tintIndex) { }

    @FunctionalInterface
    private interface Retexture
    {
        /**
         * @param texture the texture of the model's face, null if undefined
         * @param side    the side the face points to in the world
         * @return What to draw instead, or null to keep the texture
         */
        @Nullable
        FaceTexture of(@Nullable ResourcePath<Texture> texture, int side);
    }

    /**
     * @param base  the block state whose models are taken
     * @param state the block state the result is made for
     * @param tint  the block the changed models are tinted like, or null
     * @return The block state's models with other textures, or {@link #NONE} if none changes
     */
    private static Object retextured(ResourcePack pack, BlockState base, BlockState state, @Nullable String tint, Retexture retexture)
    {
        var original = pack.getBlockState(base);
        if (original == null)
        {
            return NONE;
        }
        List<Variant> variants = new ArrayList<>();
        original.forEach(base, 0, 0, 0, variants::add);

        Map<String, Model> models = new HashMap<>();
        JsonArray multipart = new JsonArray();
        boolean changed = false;
        for (Variant variant : variants)
        {
            Model model = variant.getModel().getResource(pack.getModels()::get);
            if (model == null || model.getElements() == null)
            {
                return NONE;
            }
            JsonObject modelJson = retexturedJson(model, variant, retexture);
            String path;
            if (modelJson == null)
            {
                path = variant.getModel().getFormatted();
                models.put(path, model);
            }
            else
            {
                changed = true;
                Model copy = ResourcesGson.INSTANCE.fromJson(modelJson, Model.class);
                copy.optimize(pack.getTextures());
                copy.applyParent(pack.getModels());
                copy.calculateProperties(pack.getTextures());
                path = NAMESPACE + ":" + (tint != null ? TINT_PREFIX + tint.replace(':', '/') + "/" : "camo/") + IDS.incrementAndGet();
                models.put(path, copy);
            }
            JsonObject apply = new JsonObject();
            apply.addProperty("model", path);
            apply.addProperty("x", variant.getX());
            apply.addProperty("y", variant.getY());
            apply.addProperty("uvlock", variant.isUvlock());
            JsonObject entry = new JsonObject();
            entry.add("apply", apply);
            multipart.add(entry);
        }
        if (!changed)
        {
            return NONE;
        }
        JsonObject blockStateJson = new JsonObject();
        blockStateJson.add("multipart", multipart);
        var resource = ResourcesGson.INSTANCE.fromJson(blockStateJson, de.bluecolored.bluemap.core.resources.pack.resourcepack.blockstate.BlockState.class);
        resource.forEach(state, 0, 0, 0, variant -> variant.getModel().setResource(models.get(variant.getModel().getFormatted())));
        return resource;
    }

    /** @return The model with its textures replaced, or null if all of them stay */
    @Nullable
    private static JsonObject retexturedJson(Model model, Variant variant, Retexture retexture)
    {
        boolean replaced = false;
        String particle = null;
        JsonArray elements = new JsonArray();
        for (Element element : model.getElements())
        {
            if (element == null)
            {
                continue;
            }
            JsonObject faces = new JsonObject();
            for (Map.Entry<Direction, Face> entry : element.getFaces().entrySet())
            {
                Face face = entry.getValue();
                ResourcePath<Texture> texture = face.getTexture().getTexturePath(model.getTextures()::get);
                FaceTexture replacement = retexture.of(texture, sideOf(rotated(entry.getKey(), variant)));
                if (replacement == null && texture == null)
                {
                    continue;
                }
                replaced |= replacement != null;
                String texturePath = replacement != null ? replacement.texture() : texture.getFormatted();
                int tintIndex = replacement != null ? replacement.tintIndex() : face.getTintindex();
                if (particle == null)
                {
                    particle = texturePath;
                }
                JsonObject faceJson = new JsonObject();
                faceJson.addProperty("texture", texturePath);
                faceJson.add("uv", array(face.getUv().getX(), face.getUv().getY(), face.getUv().getZ(), face.getUv().getW()));
                if (face.getCullface() != null)
                {
                    faceJson.addProperty("cullface", face.getCullface().name().toLowerCase(java.util.Locale.ROOT));
                }
                if (face.getRotation() != 0)
                {
                    faceJson.addProperty("rotation", face.getRotation());
                }
                if (tintIndex >= 0)
                {
                    faceJson.addProperty("tintindex", tintIndex);
                }
                faces.add(entry.getKey().name().toLowerCase(java.util.Locale.ROOT), faceJson);
            }
            JsonObject elementJson = new JsonObject();
            elementJson.add("from", array(element.getFrom().getX(), element.getFrom().getY(), element.getFrom().getZ()));
            elementJson.add("to", array(element.getTo().getX(), element.getTo().getY(), element.getTo().getZ()));
            var rotation = element.getRotation();
            if (rotation.getAngle() != 0)
            {
                JsonObject rotationJson = new JsonObject();
                rotationJson.add("origin", array(rotation.getOrigin().getX(), rotation.getOrigin().getY(), rotation.getOrigin().getZ()));
                rotationJson.addProperty("axis", rotation.getAxis().name().toLowerCase(java.util.Locale.ROOT));
                rotationJson.addProperty("angle", rotation.getAngle());
                rotationJson.addProperty("rescale", rotation.isRescale());
                elementJson.add("rotation", rotationJson);
            }
            elementJson.addProperty("shade", element.isShade());
            elementJson.add("faces", faces);
            elements.add(elementJson);
        }
        if (!replaced)
        {
            return null;
        }
        JsonObject textures = new JsonObject();
        textures.addProperty("particle", particle != null ? particle : FRAME_TEXTURE);
        JsonObject json = new JsonObject();
        json.addProperty("ambientocclusion", model.isAmbientocclusion());
        json.add("textures", textures);
        json.add("elements", elements);
        return json;
    }

    @Nullable
    private static String firstTexture(Layer layer)
    {
        for (String texture : layer.textures)
        {
            if (texture != null)
            {
                return texture;
            }
        }
        return null;
    }

    private static VectorM3f rotated(Direction direction, Variant variant)
    {
        Vector3i normal = direction.toVector();
        VectorM3f rotated = new VectorM3f(normal.getX(), normal.getY(), normal.getZ());
        if (variant.isTransformed())
        {
            rotated.rotateAndScale(variant.getTransformMatrix());
        }
        return rotated;
    }

    /** FramedBlocks gives most of its blocks a plain cube model and makes their shape in code */
    private static boolean hasPlainCubeModel(ResourcePack pack, CamoBlockState state)
    {
        var resource = pack.getBlockState(state.framed());
        if (resource == null)
        {
            return true;
        }
        List<Variant> variants = new ArrayList<>();
        resource.forEach(state.framed(), 0, 0, 0, variants::add);
        for (Variant variant : variants)
        {
            Model model = variant.getModel().getResource(pack.getModels()::get);
            if (model == null || model.getElements() == null)
            {
                continue;
            }
            for (Element element : model.getElements())
            {
                if (element != null && !coversBlock(element))
                {
                    return false;
                }
            }
        }
        return true;
    }

    /** How a camo looks: per layer, per side, its texture and whether it's tinted */
    private record Look(List<Layer> layers, boolean ambientOcclusion, boolean culling, boolean occluding, @Nullable String tint) { }

    private record Layer(String[] textures, boolean[] tinted) { }

    /**
     * Reads a block's model the way BlueMap would draw it as a full block: per side, the texture of each
     * element that covers the whole block, with the variant's rotation applied (a sideways log shows its rings
     * on the sides it faces).
     */
    @Nullable
    private static Look lookOf(ResourcePack pack, BlockState camo)
    {
        var resource = pack.getBlockState(camo);
        if (resource == null)
        {
            return null;
        }
        List<Variant> variants = new ArrayList<>();
        resource.forEach(camo, 0, 0, 0, variants::add);

        List<Layer> layers = new ArrayList<>();
        Layer fallback = null;
        float fallbackVolume = -1;
        boolean ambientOcclusion = true, culling = true, occluding = true, tinted = false;
        String particle = null;

        for (Variant variant : variants)
        {
            Model model = variant.getModel().getResource(pack.getModels()::get);
            if (model == null)
            {
                continue;
            }
            if (variant.getRenderer() == BlockRendererType.LIQUID)
            {
                String still = texture(model, "still");
                if (still == null)
                {
                    still = texture(model, "particle");
                }
                if (still == null)
                {
                    still = camo.getId().getNamespace() + ":block/" + camo.getId().getValue() + "_still";
                }
                String[] textures = new String[6];
                boolean[] tints = new boolean[6];
                java.util.Arrays.fill(textures, still);
                // BlueMap tints water itself; other liquids keep their texture's colour
                boolean water = camo.getId().getFormatted().equals("minecraft:water");
                java.util.Arrays.fill(tints, water);
                tinted |= water;
                layers.add(new Layer(textures, tints));
                culling = false;
                occluding = false;
                continue;
            }

            ambientOcclusion &= model.isAmbientocclusion();
            culling &= model.isCulling();
            occluding &= model.isOccluding();
            if (particle == null)
            {
                particle = texture(model, "particle");
            }
            Element[] elements = model.getElements();
            if (elements == null)
            {
                continue;
            }
            for (Element element : elements)
            {
                if (element == null)
                {
                    continue;
                }
                Layer layer = layerOf(model, variant, element);
                if (layer == null)
                {
                    continue;
                }
                if (coversBlock(element))
                {
                    if (layers.size() < MAX_LAYERS)
                    {
                        layers.add(layer);
                    }
                }
                else
                {
                    float volume = volume(element);
                    if (volume > fallbackVolume)
                    {
                        fallback = layer;
                        fallbackVolume = volume;
                    }
                }
            }
        }

        if (layers.isEmpty())
        {
            if (fallback != null)
            {
                layers.add(fallback);
            }
            else if (particle != null)
            {
                String[] textures = new String[6];
                java.util.Arrays.fill(textures, particle);
                layers.add(new Layer(textures, new boolean[6]));
            }
            else
            {
                return null;
            }
        }
        for (Layer layer : layers)
        {
            for (boolean t : layer.tinted)
            {
                tinted |= t;
            }
        }
        return new Look(layers, ambientOcclusion, culling, occluding, tinted ? camo.getId().getFormatted() : null);
    }

    @Nullable
    private static Layer layerOf(Model model, Variant variant, Element element)
    {
        String[] textures = new String[6];
        boolean[] tinted = new boolean[6];
        boolean any = false;
        for (Map.Entry<Direction, Face> entry : element.getFaces().entrySet())
        {
            Face face = entry.getValue();
            ResourcePath<Texture> texture = face.getTexture().getTexturePath(model.getTextures()::get);
            if (texture == null)
            {
                continue;
            }
            int side = sideOf(rotated(entry.getKey(), variant));
            if (textures[side] == null)
            {
                textures[side] = texture.getFormatted();
                tinted[side] = face.getTintindex() >= 0;
                any = true;
            }
        }
        return any ? new Layer(textures, tinted) : null;
    }

    @Nullable
    private static String texture(Model model, String name)
    {
        TextureVariable variable = model.getTextures().get(name);
        if (variable == null)
        {
            return null;
        }
        ResourcePath<Texture> path = variable.getTexturePath(model.getTextures()::get);
        return path == null ? null : path.getFormatted();
    }

    /** The side of {@link FramedGeometry} a (rotated) face normal points to */
    private static int sideOf(VectorM3f normal)
    {
        float ax = Math.abs(normal.x), ay = Math.abs(normal.y), az = Math.abs(normal.z);
        if (ay >= ax && ay >= az)
        {
            return normal.y > 0 ? FramedGeometry.UP : FramedGeometry.DOWN;
        }
        if (az >= ax)
        {
            return normal.z > 0 ? FramedGeometry.SOUTH : FramedGeometry.NORTH;
        }
        return normal.x > 0 ? FramedGeometry.EAST : FramedGeometry.WEST;
    }

    private static boolean coversBlock(Element element)
    {
        Vector3f from = element.getFrom(), to = element.getTo();
        float minX = Math.min(from.getX(), to.getX()), maxX = Math.max(from.getX(), to.getX());
        float minY = Math.min(from.getY(), to.getY()), maxY = Math.max(from.getY(), to.getY());
        float minZ = Math.min(from.getZ(), to.getZ()), maxZ = Math.max(from.getZ(), to.getZ());
        return minX <= 0.01f && minY <= 0.01f && minZ <= 0.01f && maxX >= 15.99f && maxY >= 15.99f && maxZ >= 15.99f;
    }

    private static float volume(Element element)
    {
        Vector3f size = element.getTo().sub(element.getFrom()).abs();
        return size.getX() * size.getY() * size.getZ();
    }

    /**
     * @param assembled show the camo texture's edges (see {@link CamoBlockState#assembled()})
     * @return The model of one part, as resource pack JSON, or null if the part shows no face
     */
    @Nullable
    private static JsonObject modelJson(FramedGeometry geometry, int part, Look look, boolean assembled)
    {
        JsonObject textures = new JsonObject();
        String particle = null;
        for (int l = 0; l < look.layers.size(); l++)
        {
            Layer layer = look.layers.get(l);
            for (int side = 0; side < 6; side++)
            {
                if (layer.textures[side] != null)
                {
                    textures.addProperty(textureName(l, side), layer.textures[side]);
                    if (particle == null)
                    {
                        particle = layer.textures[side];
                    }
                }
            }
        }
        if (particle == null)
        {
            return null;
        }
        textures.addProperty("particle", particle);

        JsonArray elements = new JsonArray();
        int[] q = geometry.quads();
        for (int i = 0; i < q.length; i += FramedGeometry.STRIDE)
        {
            int side = q[i];
            if (q[i + 1] != part)
            {
                continue;
            }
            float[] from = { q[i + 2], q[i + 3], q[i + 4] }, to = { q[i + 5], q[i + 6], q[i + 7] };
            boolean boundary = q[i + 8] != 0;
            // The two axes in the face's plane
            int a = side <= FramedGeometry.UP ? 0 : side <= FramedGeometry.SOUTH ? 0 : 2;
            int b = side <= FramedGeometry.UP ? 2 : 1;
            for (float[] spanA : spans(from[a], to[a], assembled))
            {
                for (float[] spanB : spans(from[b], to[b], assembled))
                {
                    float[] partFrom = from.clone(), partTo = to.clone(), textureFrom = from.clone(), textureTo = to.clone();
                    partFrom[a] = spanA[0];
                    partTo[a] = spanA[1];
                    textureFrom[a] = spanA[2];
                    textureTo[a] = spanA[3];
                    partFrom[b] = spanB[0];
                    partTo[b] = spanB[1];
                    textureFrom[b] = spanB[2];
                    textureTo[b] = spanB[3];
                    for (int l = 0; l < look.layers.size(); l++)
                    {
                        Layer layer = look.layers.get(l);
                        if (layer.textures[side] == null)
                        {
                            continue;
                        }
                        JsonObject face = new JsonObject();
                        face.addProperty("texture", "#" + textureName(l, side));
                        face.add("uv", uv(side, textureFrom, textureTo));
                        if (boundary)
                        {
                            face.addProperty("cullface", FramedGeometry.DIRECTION_NAMES[side]);
                        }
                        if (layer.tinted[side])
                        {
                            face.addProperty("tintindex", 0);
                        }
                        JsonObject faces = new JsonObject();
                        faces.add(FramedGeometry.DIRECTION_NAMES[side], face);

                        JsonObject element = new JsonObject();
                        element.add("from", array(partFrom));
                        element.add("to", array(partTo));
                        element.add("faces", faces);
                        elements.add(element);
                    }
                }
            }
        }
        if (elements.size() == 0)
        {
            return null;
        }

        JsonObject model = new JsonObject();
        model.addProperty("ambientocclusion", look.ambientOcclusion);
        model.add("textures", textures);
        model.add("elements", elements);
        return model;
    }

    private static String textureName(int layer, int side)
    {
        return "fb" + layer + "_" + FramedGeometry.DIRECTION_NAMES[side];
    }

    /**
     * Where along one axis the parts of a face are, and which part of the texture each shows: {from, to,
     * texture from, texture to}. Normally one part showing the texture where it is. Assembled (a copycat), a
     * face that doesn't span the block is cut in two halves, the lower showing the texture's lower edge, the
     * upper its upper edge: Create builds a copycat slab from the bottom and the top quarter of its material.
     */
    private static float[][] spans(float from, float to, boolean assembled)
    {
        if (!assembled || (from <= 0 && to >= 16))
        {
            return new float[][] { { from, to, from, to } };
        }
        float middle = (from + to) / 2;
        return new float[][] { { from, middle, 0, middle - from }, { middle, to, 16 - (to - middle), 16 } };
    }

    /** The texture area a face shows, the same as Minecraft picks for a face without "uv": it's where the face is */
    private static JsonArray uv(int side, float[] from, float[] to)
    {
        float x0 = from[0], y0 = from[1], z0 = from[2], x1 = to[0], y1 = to[1], z1 = to[2];
        return switch (side)
        {
            case FramedGeometry.DOWN -> array(x0, 16 - z1, x1, 16 - z0);
            case FramedGeometry.UP -> array(x0, z0, x1, z1);
            case FramedGeometry.NORTH -> array(16 - x1, 16 - y1, 16 - x0, 16 - y0);
            case FramedGeometry.SOUTH -> array(x0, 16 - y1, x1, 16 - y0);
            case FramedGeometry.WEST -> array(z0, 16 - y1, z1, 16 - y0);
            default -> array(16 - z1, 16 - y1, 16 - z0, 16 - y0);
        };
    }

    private static JsonArray array(float... values)
    {
        JsonArray array = new JsonArray();
        for (float value : values)
        {
            array.add(value);
        }
        return array;
    }

    private static JsonArray array(int... values)
    {
        JsonArray array = new JsonArray();
        for (int value : values)
        {
            array.add(value);
        }
        return array;
    }

    private CamoModels() { }
}
