package dev.mw.fbbluemap.mesh;

import org.jetbrains.annotations.Nullable;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * A Wavefront OBJ model, as Forge's OBJ loader reads it ({@code "loader": "forge:obj"}): positions in blocks,
 * faces split into triangles, each with the material it uses. A material names its texture with {@code map_Kd},
 * either a texture variable of the model ({@code #0}) or a texture path.
 * <p>
 * Create draws its diagonal, sloped and crossing train tracks, and the pieces of curved tracks, from such
 * models. BlueMap doesn't read them (to it they're models without elements), so this mod does.
 */
public final class ObjMesh
{
    /** Per triangle: 3 corners of x, y, z */
    final float[] positions;
    /** Per triangle: 3 corners of u, v, as written in the file (v up) */
    final float[] uvs;
    /** Per triangle: the texture its material names, like "#0" or "create:block/standard_track" */
    final String[] textures;

    private ObjMesh(float[] positions, float[] uvs, String[] textures)
    {
        this.positions = positions;
        this.uvs = uvs;
        this.textures = textures;
    }

    public int triangleCount()
    {
        return textures.length;
    }

    /** Reads the textures of an OBJ's materials: material name to its map_Kd */
    public static Map<String, String> readMaterials(Reader reader) throws IOException
    {
        Map<String, String> materials = new HashMap<>();
        String current = null;
        BufferedReader lines = new BufferedReader(reader);
        String line;
        while ((line = lines.readLine()) != null)
        {
            String[] parts = line.trim().split("\\s+", 2);
            if (parts.length < 2)
            {
                continue;
            }
            if (parts[0].equals("newmtl"))
            {
                current = parts[1].trim();
            }
            else if (parts[0].equals("map_Kd") && current != null)
            {
                materials.put(current, parts[1].trim());
            }
        }
        return materials;
    }

    /**
     * @param reader    the .obj file
     * @param materials the materials of its material libraries (see {@link #readMaterials})
     * @return The model, or null if it has no faces
     */
    @Nullable
    public static ObjMesh read(Reader reader, Map<String, String> materials) throws IOException
    {
        List<float[]> vertices = new ArrayList<>();
        List<float[]> texCoords = new ArrayList<>();
        FloatList positions = new FloatList();
        FloatList uvs = new FloatList();
        List<String> textures = new ArrayList<>();
        String texture = "#missing";

        BufferedReader lines = new BufferedReader(reader);
        String line;
        while ((line = lines.readLine()) != null)
        {
            line = line.trim();
            if (line.isEmpty() || line.charAt(0) == '#')
            {
                continue;
            }
            String[] parts = line.split("\\s+");
            switch (parts[0])
            {
                case "v" -> vertices.add(new float[] { parse(parts, 1), parse(parts, 2), parse(parts, 3) });
                case "vt" -> texCoords.add(new float[] { parse(parts, 1), parse(parts, 2) });
                case "usemtl" -> texture = parts.length > 1 ? materials.getOrDefault(parts[1], "#missing") : "#missing";
                case "f" ->
                {
                    int corners = parts.length - 1;
                    if (corners < 3)
                    {
                        continue;
                    }
                    int[][] corner = new int[corners][];
                    for (int i = 0; i < corners; i++)
                    {
                        corner[i] = indices(parts[i + 1], vertices.size(), texCoords.size());
                    }
                    // A fan: quads become two triangles
                    for (int i = 1; i + 1 < corners; i++)
                    {
                        add(corner[0], vertices, texCoords, positions, uvs);
                        add(corner[i], vertices, texCoords, positions, uvs);
                        add(corner[i + 1], vertices, texCoords, positions, uvs);
                        textures.add(texture);
                    }
                }
                default -> { }
            }
        }
        if (textures.isEmpty())
        {
            return null;
        }
        return new ObjMesh(positions.toArray(), uvs.toArray(), textures.toArray(new String[0]));
    }

    private static void add(int[] corner, List<float[]> vertices, List<float[]> texCoords, FloatList positions, FloatList uvs)
    {
        float[] v = vertices.get(corner[0]);
        positions.add(v[0]);
        positions.add(v[1]);
        positions.add(v[2]);
        float[] t = corner[1] >= 0 ? texCoords.get(corner[1]) : new float[2];
        uvs.add(t[0]);
        uvs.add(t[1]);
    }

    /** "v/vt/vn", "v//vn", "v/vt" or "v", 1-based or negative (from the end) */
    private static int[] indices(String corner, int vertexCount, int texCoordCount)
    {
        String[] parts = corner.split("/");
        int vertex = index(parts[0], vertexCount);
        int texCoord = parts.length > 1 && !parts[1].isEmpty() ? index(parts[1], texCoordCount) : -1;
        if (vertex < 0 || vertex >= vertexCount)
        {
            throw new IllegalArgumentException("Face corner " + corner + " names a vertex that doesn't exist");
        }
        if (texCoord >= texCoordCount)
        {
            texCoord = -1;
        }
        return new int[] { vertex, texCoord };
    }

    private static int index(String value, int count)
    {
        int index = Integer.parseInt(value);
        return index < 0 ? count + index : index - 1;
    }

    private static float parse(String[] parts, int i)
    {
        return parts.length > i ? Float.parseFloat(parts[i]) : 0;
    }

    private static final class FloatList
    {
        private float[] values = new float[256];
        private int size;

        void add(float value)
        {
            if (size == values.length)
            {
                values = java.util.Arrays.copyOf(values, size * 2);
            }
            values[size++] = value;
        }

        float[] toArray()
        {
            return java.util.Arrays.copyOf(values, size);
        }
    }
}
