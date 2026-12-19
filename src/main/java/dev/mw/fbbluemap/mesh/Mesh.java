package dev.mw.fbbluemap.mesh;

import com.flowpowered.math.vector.Vector3f;
import com.flowpowered.math.vector.Vector4f;
import de.bluecolored.bluemap.core.resources.ResourcePath;
import de.bluecolored.bluemap.core.resources.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.resources.resourcepack.blockmodel.BlockModel;
import de.bluecolored.bluemap.core.resources.resourcepack.blockmodel.Element;
import de.bluecolored.bluemap.core.resources.resourcepack.blockmodel.Face;
import de.bluecolored.bluemap.core.resources.resourcepack.blockmodel.TextureVariable;
import de.bluecolored.bluemap.core.resources.resourcepack.texture.Texture;
import de.bluecolored.bluemap.core.util.math.MatrixM4f;
import org.jetbrains.annotations.Nullable;

import java.util.Arrays;
import java.util.Locale;

/**
 * Triangles ready to be drawn into a BlueMap tile: positions in blocks, texture coordinates as BlueMap uses them
 * (0..1, v down) and the texture of each triangle. Made from an OBJ model, or from the elements of a JSON model,
 * with the textures of a BlueMap model.
 */
public final class Mesh
{
    /** Per triangle: 3 corners of x, y, z */
    final float[] positions;
    /** Per triangle: 3 corners of u, v */
    final float[] uvs;
    final ResourcePath<Texture>[] textures;

    private Mesh(float[] positions, float[] uvs, ResourcePath<Texture>[] textures)
    {
        this.positions = positions;
        this.uvs = uvs;
        this.textures = textures;
    }

    public int triangleCount()
    {
        return textures.length;
    }

    /** The textures of the triangles, for checks */
    public ResourcePath<Texture>[] textures()
    {
        return textures;
    }

    /**
     * @param flipV {@code "flip_v": true} in the model: the file's v counts up, Minecraft's down
     * @param model the BlueMap model the OBJ belongs to: its texture variables name the textures
     */
    @SuppressWarnings("unchecked")
    static Mesh of(ObjMesh obj, boolean flipV, BlockModel model)
    {
        float[] uvs = obj.uvs.clone();
        if (flipV)
        {
            for (int i = 1; i < uvs.length; i += 2)
            {
                uvs[i] = 1 - uvs[i];
            }
        }
        ResourcePath<Texture>[] textures = new ResourcePath[obj.textures.length];
        for (int i = 0; i < textures.length; i++)
        {
            textures[i] = texture(model, obj.textures[i]);
        }
        return new Mesh(obj.positions, uvs, textures);
    }

    /** The faces of a JSON model's elements, the way BlueMap would draw them (without culling) */
    @Nullable
    @SuppressWarnings("unchecked")
    public static Mesh ofElements(BlockModel model)
    {
        Element[] elements = model.getElements();
        if (elements == null)
        {
            return null;
        }
        int faces = 0;
        for (Element element : elements)
        {
            faces += element == null ? 0 : element.getFaces().size();
        }
        float[] positions = new float[faces * 2 * 9];
        float[] uvs = new float[faces * 2 * 6];
        ResourcePath<Texture>[] textures = new ResourcePath[faces * 2];
        int triangle = 0;
        float[][] c = new float[8][];
        for (Element element : elements)
        {
            if (element == null)
            {
                continue;
            }
            Vector3f from = element.getFrom(), to = element.getTo();
            float minX = Math.min(from.getX(), to.getX()), maxX = Math.max(from.getX(), to.getX());
            float minY = Math.min(from.getY(), to.getY()), maxY = Math.max(from.getY(), to.getY());
            float minZ = Math.min(from.getZ(), to.getZ()), maxZ = Math.max(from.getZ(), to.getZ());
            c[0] = new float[] { minX, minY, minZ };
            c[1] = new float[] { minX, minY, maxZ };
            c[2] = new float[] { maxX, minY, minZ };
            c[3] = new float[] { maxX, minY, maxZ };
            c[4] = new float[] { minX, maxY, minZ };
            c[5] = new float[] { minX, maxY, maxZ };
            c[6] = new float[] { maxX, maxY, minZ };
            c[7] = new float[] { maxX, maxY, maxZ };
            MatrixM4f rotation = element.getRotation().getMatrix();
            for (int i = 0; i < 8; i++)
            {
                float x = c[i][0], y = c[i][1], z = c[i][2];
                c[i] = new float[] {
                        (rotation.m00 * x + rotation.m01 * y + rotation.m02 * z + rotation.m03) / 16f,
                        (rotation.m10 * x + rotation.m11 * y + rotation.m12 * z + rotation.m13) / 16f,
                        (rotation.m20 * x + rotation.m21 * y + rotation.m22 * z + rotation.m23) / 16f
                };
            }
            for (var entry : element.getFaces().entrySet())
            {
                float[][] q = switch (entry.getKey())
                {
                    case DOWN -> new float[][] { c[0], c[2], c[3], c[1] };
                    case UP -> new float[][] { c[5], c[7], c[6], c[4] };
                    case NORTH -> new float[][] { c[2], c[0], c[4], c[6] };
                    case SOUTH -> new float[][] { c[1], c[3], c[7], c[5] };
                    case WEST -> new float[][] { c[0], c[1], c[5], c[4] };
                    case EAST -> new float[][] { c[3], c[2], c[6], c[7] };
                };
                Face face = entry.getValue();
                Vector4f uv = face.getUv();
                float[][] raw = {
                        { uv.getX() / 16f, uv.getW() / 16f },
                        { uv.getZ() / 16f, uv.getW() / 16f },
                        { uv.getZ() / 16f, uv.getY() / 16f },
                        { uv.getX() / 16f, uv.getY() / 16f }
                };
                int steps = Math.floorMod(Math.floorDiv(face.getRotation(), 90), 4);
                float[][] t = new float[4][];
                for (int i = 0; i < 4; i++)
                {
                    t[i] = raw[(steps + i) % 4];
                }
                ResourcePath<Texture> texture = face.getTexture().getTexturePath(model.getTextures()::get);
                put(positions, uvs, triangle++, q[0], q[1], q[2], t[0], t[1], t[2]);
                textures[triangle - 1] = texture;
                put(positions, uvs, triangle++, q[0], q[2], q[3], t[0], t[2], t[3]);
                textures[triangle - 1] = texture;
            }
        }
        return new Mesh(Arrays.copyOf(positions, triangle * 9), Arrays.copyOf(uvs, triangle * 6), Arrays.copyOf(textures, triangle));
    }

    private static void put(float[] positions, float[] uvs, int triangle, float[] a, float[] b, float[] c, float[] ta, float[] tb, float[] tc)
    {
        int p = triangle * 9;
        System.arraycopy(a, 0, positions, p, 3);
        System.arraycopy(b, 0, positions, p + 3, 3);
        System.arraycopy(c, 0, positions, p + 6, 3);
        int u = triangle * 6;
        uvs[u] = ta[0];
        uvs[u + 1] = ta[1];
        uvs[u + 2] = tb[0];
        uvs[u + 3] = tb[1];
        uvs[u + 4] = tc[0];
        uvs[u + 5] = tc[1];
    }

    /** "#0" names a texture variable of the model, anything else a texture ("create:block/x", maybe as a file path) */
    private static ResourcePath<Texture> texture(BlockModel model, String name)
    {
        if (name.startsWith("#"))
        {
            TextureVariable variable = model.getTextures().get(name.substring(1));
            if (variable == null)
            {
                variable = model.getTextures().get("particle");
            }
            ResourcePath<Texture> path = variable == null ? null : variable.getTexturePath(model.getTextures()::get);
            return path != null ? path : ResourcePack.MISSING_TEXTURE;
        }
        String path = name.toLowerCase(Locale.ROOT);
        if (path.endsWith(".png"))
        {
            path = path.substring(0, path.length() - 4);
        }
        path = path.replace(":textures/", ":");
        if (path.startsWith("textures/"))
        {
            path = path.substring("textures/".length());
        }
        return new ResourcePath<>(path);
    }
}
