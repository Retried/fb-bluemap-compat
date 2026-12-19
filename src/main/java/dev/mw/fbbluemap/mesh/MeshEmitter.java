package dev.mw.fbbluemap.mesh;

import de.bluecolored.bluemap.core.map.TextureGallery;
import de.bluecolored.bluemap.core.map.hires.BlockModelView;
import de.bluecolored.bluemap.core.map.hires.HiresTileModel;
import de.bluecolored.bluemap.core.map.hires.RenderSettings;
import de.bluecolored.bluemap.core.resources.ResourcePath;
import de.bluecolored.bluemap.core.resources.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.resources.resourcepack.texture.Texture;
import de.bluecolored.bluemap.core.util.math.Color;
import org.jetbrains.annotations.Nullable;

/**
 * Writes the triangles of a {@link Mesh} into a BlueMap tile, the way BlueMap writes a block model's faces:
 * texture, sunlight and block light per face, no tint, no ambient occlusion.
 */
public final class MeshEmitter
{
    private final ResourcePack pack;
    private final TextureGallery textures;
    private final RenderSettings settings;
    private final Color mapColor = new Color();

    /** What faces pointing up add to the colour BlueMap gives the block on the flat map */
    private Color topColor;
    private float topOpacity;

    public MeshEmitter(ResourcePack pack, TextureGallery textures, RenderSettings settings)
    {
        this.pack = pack;
        this.textures = textures;
        this.settings = settings;
    }

    /** Collect the flat map colour of the faces emitted next into this colour (BlueMap's block colour) */
    public void collectTopColor(@Nullable Color color)
    {
        this.topColor = color;
        this.topOpacity = 0;
    }

    /** Finishes the collected colour the way BlueMap finishes a block model's colour */
    public void finishTopColor()
    {
        if (topColor != null && topColor.a > 0)
        {
            topColor.flatten().straight();
            topColor.a = topOpacity;
        }
        topColor = null;
    }

    /**
     * @param view      where the triangles go: they're added at its end, it's left covering only them
     * @param transform a 4x4 matrix (row-major) applied to the positions, null for none
     */
    public void emit(BlockModelView view, Mesh mesh, @Nullable double[] transform, int sunLight, int blockLight)
    {
        int count = mesh.triangleCount();
        if (count == 0)
        {
            return;
        }
        view.initialize();
        int start = view.add(count);
        HiresTileModel tile = view.getHiresTile();
        float[] p = mesh.positions;
        float[] t = mesh.uvs;
        double[] v = new double[9];
        for (int i = 0; i < count; i++)
        {
            int face = start + i;
            for (int corner = 0; corner < 3; corner++)
            {
                double x = p[i * 9 + corner * 3], y = p[i * 9 + corner * 3 + 1], z = p[i * 9 + corner * 3 + 2];
                if (transform != null)
                {
                    double tx = transform[0] * x + transform[1] * y + transform[2] * z + transform[3];
                    double ty = transform[4] * x + transform[5] * y + transform[6] * z + transform[7];
                    double tz = transform[8] * x + transform[9] * y + transform[10] * z + transform[11];
                    x = tx;
                    y = ty;
                    z = tz;
                }
                v[corner * 3] = x;
                v[corner * 3 + 1] = y;
                v[corner * 3 + 2] = z;
            }
            tile.setPositions(face,
                    (float) v[0], (float) v[1], (float) v[2],
                    (float) v[3], (float) v[4], (float) v[5],
                    (float) v[6], (float) v[7], (float) v[8]);
            tile.setUvs(face, t[i * 6], t[i * 6 + 1], t[i * 6 + 2], t[i * 6 + 3], t[i * 6 + 4], t[i * 6 + 5]);
            ResourcePath<Texture> texture = mesh.textures[i];
            tile.setMaterialIndex(face, textures.get(texture));
            tile.setColor(face, 1, 1, 1);
            tile.setSunlight(face, sunLight);
            tile.setBlocklight(face, blockLight);
            tile.setAOs(face, 1, 1, 1);

            if (topColor != null && texture != null && facesUp(v))
            {
                Texture image = texture.getResource(pack::getTexture);
                if (image != null)
                {
                    mapColor.set(image.getColorPremultiplied());
                    float light = Math.max(sunLight / 15f, blockLight / 15f);
                    light = (1 - settings.getAmbientLight()) * light + settings.getAmbientLight();
                    mapColor.r *= light;
                    mapColor.g *= light;
                    mapColor.b *= light;
                    if (mapColor.a > topOpacity)
                    {
                        topOpacity = mapColor.a;
                    }
                    topColor.add(mapColor);
                }
            }
        }
    }

    /**
     * One quad, corners in order (two triangles: 0 1 2, 0 2 3), each corner x, y, z (12 values) and u, v (8)
     *
     * @param view where the quad goes: it's added at its end, it's left covering only it
     */
    public void emitQuad(BlockModelView view, double[] corners, float[] uv, ResourcePath<Texture> texture,
                         float red, float green, float blue, int sunLight, int blockLight)
    {
        view.initialize();
        int face = view.add(2);
        HiresTileModel tile = view.getHiresTile();
        int textureId = textures.get(texture);
        int[][] triangles = { { 0, 1, 2 }, { 0, 2, 3 } };
        for (int t = 0; t < 2; t++)
        {
            int a = triangles[t][0], b = triangles[t][1], c = triangles[t][2];
            tile.setPositions(face + t,
                    (float) corners[a * 3], (float) corners[a * 3 + 1], (float) corners[a * 3 + 2],
                    (float) corners[b * 3], (float) corners[b * 3 + 1], (float) corners[b * 3 + 2],
                    (float) corners[c * 3], (float) corners[c * 3 + 1], (float) corners[c * 3 + 2]);
            tile.setUvs(face + t, uv[a * 2], uv[a * 2 + 1], uv[b * 2], uv[b * 2 + 1], uv[c * 2], uv[c * 2 + 1]);
            tile.setMaterialIndex(face + t, textureId);
            tile.setColor(face + t, red, green, blue);
            tile.setSunlight(face + t, sunLight);
            tile.setBlocklight(face + t, blockLight);
            tile.setAOs(face + t, 1, 1, 1);
        }
    }

    private static boolean facesUp(double[] v)
    {
        double ax = v[3] - v[0], ay = v[4] - v[1], az = v[5] - v[2];
        double bx = v[6] - v[0], by = v[7] - v[1], bz = v[8] - v[2];
        double nx = ay * bz - az * by, ny = az * bx - ax * bz, nz = ax * by - ay * bx;
        double length = Math.sqrt(nx * nx + ny * ny + nz * nz);
        return length > 1e-12 && ny / length > 0.01;
    }
}
