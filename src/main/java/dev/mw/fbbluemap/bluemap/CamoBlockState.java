package dev.mw.fbbluemap.bluemap;

import de.bluecolored.bluemap.core.world.BlockState;
import dev.mw.fbbluemap.shape.FramedGeometry;
import dev.mw.fbbluemap.shape.ShapeIndex;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * A framed block as BlueMap sees it once its block entity has been read: the block state from the world, plus
 * the camo(s) it wears. It keeps the framed block's id and properties (so waterlogging and everything else
 * BlueMap reads from the state still works) and adds one marker property naming the camo, so that BlueMap's
 * caches and its "same block" checks tell different camos apart.
 */
public final class CamoBlockState extends BlockState
{
    public static final String CAMO_PROPERTY = "fbbluemap_camo";

    private final BlockState framed;
    @Nullable
    private final BlockState camoOne;
    @Nullable
    private final BlockState camoTwo;
    private final boolean assembled;
    private final String shapeKey;
    private final String key;

    private volatile boolean geometryResolved;
    @Nullable
    private volatile FramedGeometry geometry;

    /**
     * @param framed  the block state BlueMap read from the world
     * @param camoOne the camo, or the first camo of a double block, null if bare
     * @param camoTwo the second camo of a double block, null if bare or not a double block
     */
    public CamoBlockState(BlockState framed, @Nullable BlockState camoOne, @Nullable BlockState camoTwo)
    {
        this(framed, camoOne, camoTwo, false);
    }

    /**
     * @param assembled whether the block shows the edges of its camo's texture on every face, the way Create
     *                  assembles a copycat from the outer parts of its material's model (a grass copycat slab has
     *                  the grass edge on its sides), instead of the part of the texture where the face is
     */
    public CamoBlockState(BlockState framed, @Nullable BlockState camoOne, @Nullable BlockState camoTwo, boolean assembled)
    {
        super(framed.getId(), withMarker(framed.getProperties(), camoName(camoOne) + "|" + camoName(camoTwo)));
        this.framed = framed;
        this.camoOne = camoOne;
        this.camoTwo = camoTwo;
        this.assembled = assembled;
        this.shapeKey = framed.getId().getFormatted() + new TreeMap<>(framed.getProperties());
        this.key = shapeKey + "|" + camoName(camoOne) + "|" + camoName(camoTwo);
    }

    private static Map<String, String> withMarker(Map<String, String> properties, String camo)
    {
        Map<String, String> result = new LinkedHashMap<>(properties);
        result.put(CAMO_PROPERTY, camo);
        return result;
    }

    private static String camoName(@Nullable BlockState camo)
    {
        if (camo == null)
        {
            return "";
        }
        return camo.getProperties().isEmpty()
                ? camo.getId().getFormatted()
                : camo.getId().getFormatted() + new TreeMap<>(camo.getProperties());
    }

    /** The block state as it is in the world, without the camo marker */
    public BlockState framed()
    {
        return framed;
    }

    /** @param part 0 for the camo (or a double block's first camo), 1 for a double block's second camo */
    @Nullable
    public BlockState camo(int part)
    {
        return part == 0 ? camoOne : camoTwo;
    }

    /** See {@link #CamoBlockState(BlockState, BlockState, BlockState, boolean)} */
    public boolean assembled()
    {
        return assembled;
    }

    /** Names this state with its camo(s): the cache key for its model */
    public String key()
    {
        return key;
    }

    /** The real shape, or null if it's unknown (then BlueMap draws the block as before) */
    @Nullable
    public FramedGeometry geometry()
    {
        if (!geometryResolved)
        {
            geometry = ShapeIndex.geometry(framed.getId().getFormatted(), framed.getProperties(), shapeKey);
            geometryResolved = true;
        }
        return geometry;
    }

    @Override
    public boolean equals(Object obj)
    {
        return this == obj || (obj instanceof CamoBlockState other && key.equals(other.key));
    }

    @Override
    public int hashCode()
    {
        return key.hashCode();
    }

    @Override
    public String toString()
    {
        return key;
    }
}
