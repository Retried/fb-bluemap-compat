package dev.mw.fbbluemap.create;

import de.bluecolored.bluemap.core.map.hires.BlockModelView;
import de.bluecolored.bluemap.core.resources.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.world.BlockNeighborhood;
import de.bluecolored.bluemap.core.world.LightData;
import dev.mw.fbbluemap.FBBlueMap;
import dev.mw.fbbluemap.bluemap.PackExtras;
import dev.mw.fbbluemap.mesh.FontGlyphs;
import dev.mw.fbbluemap.mesh.Matrix;
import dev.mw.fbbluemap.mesh.MeshEmitter;
import net.minecraft.ChatFormatting;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Draws the text of Create's display boards, which Create draws with a block entity renderer and BlueMap
 * doesn't see: letter by letter in Minecraft's font, where FlapDisplayRenderer (Create 0.5.1) puts them, one
 * letter per flap, in the line's colour, lit up if the line glows. Flaps that are turning in the game are shown
 * stopped.
 */
public final class DisplayBoards
{
    private static final AtomicBoolean FAILURE_LOGGED = new AtomicBoolean();

    /** Called after BlueMap drew the board's controller block; adds the text (positions relative to the block) */
    public static void render(ResourcePack pack, MeshEmitter emitter, BlockNeighborhood<?> block, DisplayState state, BlockModelView view)
    {
        FontGlyphs font = ((PackExtras) pack).fbbluemap$font();
        if (font == null)
        {
            return;
        }
        try
        {
            int[] front = switch (state.facing())
            {
                case "north" -> new int[] { 0, 0, -1 };
                case "east" -> new int[] { 1, 0, 0 };
                case "west" -> new int[] { -1, 0, 0 };
                default -> new int[] { 0, 0, 1 };
            };
            // AngleHelper.horizontalAngle: south 0, north 180, west -90, east -270
            double angle = switch (state.facing())
            {
                case "north" -> 180;
                case "west" -> -90;
                case "east" -> -270;
                default -> 0;
            };
            LightData inFront = block.getNeighborBlock(front[0], 0, front[2]).getLightData();
            int sun = inFront.getSkyLight(), blockLight = inFront.getBlockLight();

            int start = view.getStart();
            for (int j = 0; j < state.lines().size(); j++)
            {
                DisplayState.Line line = state.lines().get(j);
                float width = 0;
                for (DisplayState.Section section : line.sections())
                {
                    width += section.size() + (section.gap() ? 8 : 1);
                }
                // FlapDisplayRenderer#renderSafe: the board's text space, then this line
                double[] transform = new Matrix()
                        .translate(0.5, 0.5, 0.5).rotateY(Math.toRadians(angle)).translate(-0.5, -0.5, -0.5)
                        .translate(0, 0, -3 / 16f)
                        .translate(0, 1, 1)
                        .scale(1 / 32f, 1 / 32f, 1 / 32f)
                        .scale(1, -1, 1)
                        .translate(0, 0, 1 / 2f)
                        .translate(0, 16 * j, 0)
                        .translate(state.width() * 16 - width / 2 + 1, 4.5f, 0)
                        .values();
                int glowSun = line.glowing() ? 15 : sun, glowBlock = line.glowing() ? 15 : blockLight;
                float sectionX = 0;
                for (DisplayState.Section section : line.sections())
                {
                    drawSection(emitter, view, font, section, line.color(), transform, sectionX, front, glowSun, glowBlock);
                    sectionX += section.size() + (section.gap() ? 8 : 1);
                }
            }
            view.initialize(start);
        }
        catch (RuntimeException e)
        {
            if (!FAILURE_LOGGED.getAndSet(true))
            {
                FBBlueMap.LOGGER.warn("Couldn't draw the text of the display board at {} {} {} (logged once)", block.getX(), block.getY(), block.getZ(), e);
            }
        }
    }

    /** FlapDisplayRenderOutput#accept, per character */
    private static void drawSection(MeshEmitter emitter, BlockModelView view, FontGlyphs font, DisplayState.Section section,
                                    int lineColor, double[] transform, float sectionX, int[] front, int sun, int blockLight)
    {
        float standardWidth = section.wide() ? DisplayState.WIDE_FLAP_WIDTH : DisplayState.FLAP_WIDTH;
        boolean individually = !section.single();
        int color = lineColor;
        float x = 0;
        int[] codePoints = section.text().codePoints().toArray();
        for (int i = 0; i < codePoints.length; i++)
        {
            int codePoint = codePoints[i];
            if (codePoint == '\u00a7' && i + 1 < codePoints.length)
            {
                // A formatting code, as Minecraft's StringDecomposer reads it: a colour, or back to the line's colour
                ChatFormatting format = ChatFormatting.getByCode(Character.toLowerCase((char) codePoints[i + 1]));
                if (format != null && format.getColor() != null)
                {
                    color = format.getColor();
                }
                else if (format == ChatFormatting.RESET)
                {
                    color = lineColor;
                }
                i++;
                continue;
            }
            float advance = font.advance(codePoint);
            if (individually)
            {
                x += (standardWidth - advance) / 2f;
            }
            FontGlyphs.Glyph glyph = font.glyph(codePoint);
            if (glyph != null)
            {
                double x0 = sectionX + x, x1 = x0 + glyph.width();
                double[] topLeft = apply(transform, x0, glyph.top()), topRight = apply(transform, x1, glyph.top());
                double[] bottomRight = apply(transform, x1, glyph.bottom()), bottomLeft = apply(transform, x0, glyph.bottom());
                double[] corners;
                float[] uv;
                if (facesFront(topLeft, topRight, bottomRight, front))
                {
                    corners = concat(topLeft, topRight, bottomRight, bottomLeft);
                    uv = new float[] { glyph.u0(), glyph.v0(), glyph.u1(), glyph.v0(), glyph.u1(), glyph.v1(), glyph.u0(), glyph.v1() };
                }
                else
                {
                    corners = concat(topLeft, bottomLeft, bottomRight, topRight);
                    uv = new float[] { glyph.u0(), glyph.v0(), glyph.u0(), glyph.v1(), glyph.u1(), glyph.v1(), glyph.u1(), glyph.v0() };
                }
                emitter.emitQuad(view, corners, uv, glyph.texture(),
                        (color >> 16 & 255) / 255f, (color >> 8 & 255) / 255f, (color & 255) / 255f, sun, blockLight);
            }
            if (individually)
            {
                x += standardWidth - (standardWidth - advance) / 2f;
            }
            else
            {
                x += advance;
            }
        }
    }

    private static double[] apply(double[] m, double x, double y)
    {
        return new double[] {
                m[0] * x + m[1] * y + m[3],
                m[4] * x + m[5] * y + m[7],
                m[8] * x + m[9] * y + m[11]
        };
    }

    /** BlueMap shows a triangle from the side its corners go round anticlockwise */
    private static boolean facesFront(double[] a, double[] b, double[] c, int[] front)
    {
        double ux = b[0] - a[0], uy = b[1] - a[1], uz = b[2] - a[2];
        double vx = c[0] - a[0], vy = c[1] - a[1], vz = c[2] - a[2];
        double nx = uy * vz - uz * vy, ny = uz * vx - ux * vz, nz = ux * vy - uy * vx;
        return nx * front[0] + ny * front[1] + nz * front[2] > 0;
    }

    private static double[] concat(double[]... points)
    {
        double[] result = new double[points.length * 3];
        for (int i = 0; i < points.length; i++)
        {
            System.arraycopy(points[i], 0, result, i * 3, 3);
        }
        return result;
    }

    private DisplayBoards() { }
}
