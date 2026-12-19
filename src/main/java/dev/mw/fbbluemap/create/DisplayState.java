package dev.mw.fbbluemap.create;

import de.bluecolored.bluemap.core.world.BlockState;
import de.bluecolored.shadow.querz.nbt.CompoundTag;
import de.bluecolored.shadow.querz.nbt.ListTag;
import de.bluecolored.shadow.querz.nbt.Tag;
import dev.mw.fbbluemap.FBBlueMap;
import net.minecraft.network.chat.Component;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * The block of a Create display board that shows the whole board's text (its "controller", the top left block
 * seen from the front), with that text. To BlueMap it's the same block state as the board's block.
 * <p>
 * Read from the block entity the way Create 0.5.1 saves it (FlapDisplayBlockEntity, FlapDisplayLayout,
 * FlapDisplaySection):
 * <pre>
 * {id: "create:flap_display", Controller: 1b, XSize: 3, YSize: 2,
 *  Display0: {Key: "Default", Sections: [{Width: 91.0f, Cycle: "alphabet", Text: "{\"text\":\"...\"}",
 *                                         RightAligned, SingleFlap, Gap, Wide (markers)}]},
 *  Display1: ..., Dye0: "RED", GlowingLine0: (marker)}
 * </pre>
 */
public final class DisplayState extends BlockState
{
    /** Create's MONOSPACE: one flap */
    static final float FLAP_WIDTH = 7;
    static final float WIDE_FLAP_WIDTH = 9;
    /** Create's DyeHelper (front colours), for lines coloured with a dye */
    private static final Map<String, Integer> DYES = Map.ofEntries(
            Map.entry("black", 0x45403B), Map.entry("red", 0xB13937), Map.entry("green", 0x208A46),
            Map.entry("brown", 0xAC855C), Map.entry("blue", 0x5391E1), Map.entry("gray", 0x5D666F),
            Map.entry("light_gray", 0x95969B), Map.entry("purple", 0x9F54AE), Map.entry("cyan", 0x3EABB4),
            Map.entry("pink", 0xD5A8CB), Map.entry("lime", 0xA3DF55), Map.entry("yellow", 0xE6D756),
            Map.entry("light_blue", 0x69CED2), Map.entry("orange", 0xEE9246), Map.entry("magenta", 0xF062B0),
            Map.entry("white", 0xEDEAE5));
    private static final int DEFAULT_COLOR = 0xD3C6BA;
    private static final AtomicBoolean FAILURE_LOGGED = new AtomicBoolean();

    /**
     * @param size   its width, in 1/32 of a block
     * @param gap    followed by a wider gap
     * @param single one flap for the whole text (otherwise a flap per character)
     * @param wide   wide flaps
     * @param text   as the flaps show it
     */
    public record Section(float size, boolean gap, boolean single, boolean wide, String text) { }

    public record Line(List<Section> sections, int color, boolean glowing) { }

    private final String facing;
    private final int width;
    private final List<Line> lines;

    private DisplayState(BlockState board, String facing, int width, List<Line> lines)
    {
        super(board.getFormatted(), board.getProperties());
        this.facing = facing;
        this.width = width;
        this.lines = lines;
    }

    /** north, south, east or west: the side the text is on */
    public String facing()
    {
        return facing;
    }

    /** How many blocks wide the board is */
    public int width()
    {
        return width;
    }

    public List<Line> lines()
    {
        return lines;
    }

    /** @return The board's controller with its text, or null if the block entity isn't a controller or shows nothing */
    @Nullable
    public static DisplayState read(BlockState board, CompoundTag blockEntity)
    {
        if (!blockEntity.getBoolean("Controller"))
        {
            return null;
        }
        String facing = board.getProperties().getOrDefault("facing", "south");
        int width = blockEntity.getInt("XSize");
        int height = blockEntity.getInt("YSize");
        List<Line> lines = new ArrayList<>(height * 2);
        boolean any = false;
        for (int i = 0; i < height * 2; i++)
        {
            List<Section> sections = new ArrayList<>();
            if (blockEntity.get("Display" + i) instanceof CompoundTag layout && layout.getListTag("Sections") != null)
            {
                for (Tag<?> tag : layout.getListTag("Sections"))
                {
                    if (tag instanceof CompoundTag section)
                    {
                        Section read = section(section);
                        sections.add(read);
                        any |= !read.text.isBlank();
                    }
                }
            }
            int color = DEFAULT_COLOR;
            if (blockEntity.containsKey("Dye" + i))
            {
                color = DYES.getOrDefault(blockEntity.getString("Dye" + i).toLowerCase(Locale.ROOT), DEFAULT_COLOR);
            }
            lines.add(new Line(sections, color, blockEntity.containsKey("GlowingLine" + i)));
        }
        return any ? new DisplayState(board, facing, width, lines) : null;
    }

    /** FlapDisplaySection.load and refresh: the text as the flaps show it once they stopped turning */
    private static Section section(CompoundTag tag)
    {
        float size = tag.getFloat("Width");
        boolean single = tag.containsKey("SingleFlap");
        boolean rightAligned = tag.containsKey("RightAligned");
        int flaps = single ? 1 : Math.max(0, (int) (size / FLAP_WIDTH));
        String text = single ? "" : " ".repeat(flaps);
        if (tag.containsKey("Text"))
        {
            String newText = textOf(tag.getString("Text"));
            if (!single)
            {
                if (rightAligned)
                {
                    newText = newText.trim();
                }
                newText = newText.toUpperCase(Locale.ROOT);
                newText = newText.substring(0, Math.min(flaps, newText.length()));
                String whitespace = " ".repeat(flaps - newText.length());
                newText = rightAligned ? whitespace + newText : newText + whitespace;
            }
            text = newText;
        }
        return new Section(size, tag.containsKey("Gap"), single, tag.containsKey("Wide"), text);
    }

    /** The text of a chat component (JSON), as the game would show it */
    private static String textOf(String json)
    {
        try
        {
            Component component = Component.Serializer.fromJson(json);
            return component == null ? "" : component.getString();
        }
        catch (RuntimeException e)
        {
            if (!FAILURE_LOGGED.getAndSet(true))
            {
                FBBlueMap.LOGGER.warn("Couldn't read the text of a display board: {} (logged once)", json, e);
            }
            return "";
        }
    }
}
