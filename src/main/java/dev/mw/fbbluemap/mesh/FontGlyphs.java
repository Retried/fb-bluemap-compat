package dev.mw.fbbluemap.mesh;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import de.bluecolored.bluemap.core.resources.ResourcePath;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.texture.Texture;
import dev.mw.fbbluemap.FBBlueMap;
import org.jetbrains.annotations.Nullable;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Minecraft's default font ({@code assets/minecraft/font/default.json}) the way the game builds it from its bitmap
 * providers: per character, which cell of which font texture, how far the glyph reaches and how far the next one
 * starts. The game measures a glyph's width from its pixels, so this does too.
 * <p>
 * BlueMap cuts every texture taller than wide down to a square (it takes them for animations), and most font
 * textures are tall. So each one is handed to BlueMap in pages of whole glyph rows, at most as high as wide, as
 * textures of their own ({@code fbbluemap:font/minecraft/accented_0}, ...).
 */
public final class FontGlyphs
{
    /** The font textures of Minecraft 1.19.2's default font */
    public static final List<String> TEXTURES = List.of("minecraft:font/nonlatin_european", "minecraft:font/accented", "minecraft:font/ascii");
    private static final String DEFINITION = "assets/minecraft/font/default.json";

    /**
     * One character, in the font's units (a pixel of an 8 pixel high glyph; y goes down, 0 at the top of a plain
     * letter)
     */
    public record Glyph(ResourcePath<Texture> texture, float u0, float v0, float u1, float v1,
                        float width, float top, float bottom, float advance) { }

    private final Map<Integer, Glyph> glyphs;
    private final Map<Integer, Float> spaces;

    private FontGlyphs(Map<Integer, Glyph> glyphs, Map<Integer, Float> spaces)
    {
        this.glyphs = glyphs;
        this.spaces = spaces;
    }

    /** @return The glyph, or null for a space or a character the font doesn't have */
    @Nullable
    public Glyph glyph(int codePoint)
    {
        return spaces.containsKey(codePoint) ? null : glyphs.get(codePoint);
    }

    /** How far the next character starts */
    public float advance(int codePoint)
    {
        Float space = spaces.get(codePoint);
        if (space != null)
        {
            return space;
        }
        Glyph glyph = glyphs.get(codePoint);
        // Minecraft's "missing" glyph is 5 pixels wide plus 1
        return glyph != null ? glyph.advance : 6;
    }

    public int size()
    {
        return glyphs.size();
    }

    /** The font files, as read from BlueMap's resource roots (a later root replaces an earlier one) */
    public static final class FontFiles
    {
        private byte[] definition;
        private final Map<String, byte[]> images = new HashMap<>();

        public void collect(Path root)
        {
            try
            {
                Path definition = root.resolve(DEFINITION);
                if (Files.isRegularFile(definition))
                {
                    this.definition = Files.readAllBytes(definition);
                }
                for (String texture : TEXTURES)
                {
                    Path image = root.resolve(imagePath(texture + ".png"));
                    if (Files.isRegularFile(image))
                    {
                        images.put(texture, Files.readAllBytes(image));
                    }
                }
            }
            catch (IOException e)
            {
                FBBlueMap.LOGGER.debug("Couldn't read the font from {}", root, e);
            }
        }
    }

    /** @return The font, or null if the files aren't there */
    @Nullable
    public static FontGlyphs build(FontFiles files, ResourcePack pack)
    {
        if (files.definition == null)
        {
            return null;
        }
        Map<Integer, Glyph> glyphs = new HashMap<>();
        Map<Integer, Float> spaces = new HashMap<>();
        JsonObject definition = JsonParser.parseString(new String(files.definition, StandardCharsets.UTF_8)).getAsJsonObject();
        for (JsonElement element : definition.getAsJsonArray("providers"))
        {
            JsonObject provider = element.getAsJsonObject();
            String type = provider.has("type") ? provider.get("type").getAsString() : "";
            if (type.equals("space") && provider.has("advances"))
            {
                for (Map.Entry<String, JsonElement> advance : provider.getAsJsonObject("advances").entrySet())
                {
                    spaces.putIfAbsent(advance.getKey().codePointAt(0), advance.getValue().getAsFloat());
                }
            }
            else if (type.equals("bitmap"))
            {
                readBitmap(provider, files, pack, glyphs, spaces);
            }
        }
        return glyphs.isEmpty() ? null : new FontGlyphs(glyphs, spaces);
    }

    /** As Minecraft's BitmapProvider: a grid of cells, one per character of "chars" */
    private static void readBitmap(JsonObject provider, FontFiles files, ResourcePack pack, Map<Integer, Glyph> glyphs, Map<Integer, Float> spaces)
    {
        String file = provider.get("file").getAsString();
        String texture = file.endsWith(".png") ? file.substring(0, file.length() - 4) : file;
        if (!texture.contains(":"))
        {
            texture = "minecraft:" + texture;
        }
        byte[] bytes = files.images.get(texture);
        if (bytes == null)
        {
            return;
        }
        BufferedImage image;
        try
        {
            image = ImageIO.read(new ByteArrayInputStream(bytes));
        }
        catch (IOException e)
        {
            FBBlueMap.LOGGER.debug("Couldn't read font texture {}", texture, e);
            return;
        }
        if (image == null)
        {
            return;
        }
        int height = provider.has("height") ? provider.get("height").getAsInt() : 8;
        int ascent = provider.get("ascent").getAsInt();
        JsonArray rows = provider.getAsJsonArray("chars");
        int[][] chars = new int[rows.size()][];
        int columns = 0;
        for (int row = 0; row < chars.length; row++)
        {
            chars[row] = rows.get(row).getAsString().codePoints().toArray();
            columns = Math.max(columns, chars[row].length);
        }
        if (chars.length == 0 || columns == 0)
        {
            return;
        }
        int cellWidth = image.getWidth() / columns;
        int cellHeight = image.getHeight() / chars.length;
        if (cellWidth == 0 || cellHeight == 0)
        {
            return;
        }
        float scale = (float) height / cellHeight;

        // Pages of whole rows, at most as high as the image is wide
        int rowsPerPage = Math.max(1, image.getWidth() / cellHeight);
        int pageCount = (chars.length + rowsPerPage - 1) / rowsPerPage;
        List<ResourcePath<Texture>> pages = new java.util.ArrayList<>(pageCount);
        int colon = texture.indexOf(':');
        for (int page = 0; page < pageCount; page++)
        {
            int pageRows = Math.min(rowsPerPage, chars.length - page * rowsPerPage);
            ResourcePath<Texture> path = new ResourcePath<>("fbbluemap", "font/" + texture.substring(0, colon) + "/"
                    + texture.substring(colon + 1).replace("font/", "") + "_" + page);
            try
            {
                pack.getTextures().put(path, Texture.from(path, image.getSubimage(0, page * rowsPerPage * cellHeight, image.getWidth(), pageRows * cellHeight)));
            }
            catch (IOException e)
            {
                FBBlueMap.LOGGER.debug("Couldn't make font texture {}", path, e);
                return;
            }
            pages.add(path);
        }
        // BitmapProvider.Glyph: drawn from 7 - ascent (below the top of a plain letter) down by its height
        float top = 7 - ascent;
        for (int row = 0; row < chars.length; row++)
        {
            for (int column = 0; column < chars[row].length; column++)
            {
                int codePoint = chars[row][column];
                if (codePoint == 0 || glyphs.containsKey(codePoint) || spaces.containsKey(codePoint))
                {
                    // Taken by an earlier provider: Minecraft uses the first one that has the character
                    continue;
                }
                int width = actualWidth(image, cellWidth, cellHeight, column, row);
                float advance = (int) (0.5 + width * scale) + 1;
                int page = row / rowsPerPage, pageRow = row % rowsPerPage;
                float pageHeight = Math.min(rowsPerPage, chars.length - page * rowsPerPage) * cellHeight;
                glyphs.put(codePoint, new Glyph(pages.get(page),
                        (float) (column * cellWidth) / image.getWidth(), pageRow * cellHeight / pageHeight,
                        (float) ((column + 1) * cellWidth) / image.getWidth(), (pageRow + 1) * cellHeight / pageHeight,
                        cellWidth * scale, top, top + cellHeight * scale, advance));
            }
        }
    }

    /** BitmapProvider.Builder#getActualGlyphWidth: up to the last column with a visible pixel */
    private static int actualWidth(BufferedImage image, int cellWidth, int cellHeight, int column, int row)
    {
        for (int x = cellWidth - 1; x >= 0; x--)
        {
            for (int y = 0; y < cellHeight; y++)
            {
                if ((image.getRGB(column * cellWidth + x, row * cellHeight + y) >>> 24) != 0)
                {
                    return x + 1;
                }
            }
        }
        return 0;
    }

    /** "minecraft:font/ascii.png" -> assets/minecraft/textures/font/ascii.png */
    private static String imagePath(String file)
    {
        int colon = file.indexOf(':');
        return "assets/" + file.substring(0, colon) + "/textures/" + file.substring(colon + 1);
    }
}
