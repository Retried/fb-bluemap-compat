package dev.mw.fbbluemap.create;

import de.bluecolored.bluemap.core.world.BlockState;
import de.bluecolored.shadow.querz.nbt.CompoundTag;
import de.bluecolored.shadow.querz.nbt.ListTag;
import de.bluecolored.shadow.querz.nbt.NumberTag;
import de.bluecolored.shadow.querz.nbt.Tag;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * A Create train track (Create's own or Steam 'n' Rails') with the curves that start at it. To BlueMap it's the
 * same block state as the track (same name and properties, equal to it), so everything BlueMap works out for
 * the track stays as it is; this mod draws the curves next to the track's own model.
 */
public final class TrackState extends BlockState
{
    private final List<TrackCurve> curves;

    public TrackState(BlockState track, List<TrackCurve> curves)
    {
        super(track.getFormatted(), track.getProperties());
        this.curves = curves;
    }

    public List<TrackCurve> curves()
    {
        return curves;
    }

    /**
     * Reads the curves a track's block entity draws ({@code create:track}): each curve is kept by the tracks at
     * both of its ends, and drawn by the one marked "Primary", as Create does.
     * <pre>
     * Connections: [{Positions: [{X, Y, Z}, {X, Y, Z}], Starts: [{V: [x, y, z]}, {V: [...]}],
     *                Axes: [...], Normals: [...], Primary: 1b, Girder: 0b, Material: "create:andesite"}]
     * </pre>
     *
     * @return The curves, or null if it draws none
     */
    @Nullable
    public static List<TrackCurve> readCurves(CompoundTag blockEntity)
    {
        ListTag<?> connections = blockEntity.getListTag("Connections");
        if (connections == null || connections.size() == 0)
        {
            return null;
        }
        List<TrackCurve> curves = null;
        for (Tag<?> tag : connections)
        {
            if (!(tag instanceof CompoundTag connection) || !connection.getBoolean("Primary"))
            {
                continue;
            }
            double[][] starts = vectors(connection.getListTag("Starts"));
            double[][] axes = vectors(connection.getListTag("Axes"));
            double[][] normals = vectors(connection.getListTag("Normals"));
            if (starts == null || axes == null || normals == null)
            {
                continue;
            }
            if (curves == null)
            {
                curves = new ArrayList<>(2);
            }
            curves.add(new TrackCurve(starts[0], starts[1], axes[0], axes[1], normals[0], normals[1], connection.getBoolean("Girder")));
        }
        return curves;
    }

    /** Two vectors, each {V: [x, y, z]} */
    @Nullable
    private static double[][] vectors(@Nullable ListTag<?> list)
    {
        if (list == null || list.size() != 2)
        {
            return null;
        }
        double[][] result = new double[2][];
        for (int i = 0; i < 2; i++)
        {
            if (!(list.get(i) instanceof CompoundTag compound) || compound.getListTag("V") == null || compound.getListTag("V").size() != 3)
            {
                return null;
            }
            ListTag<?> v = compound.getListTag("V");
            result[i] = new double[3];
            for (int j = 0; j < 3; j++)
            {
                if (!(v.get(j) instanceof NumberTag<?> number))
                {
                    return null;
                }
                result[i][j] = number.asDouble();
            }
        }
        return result;
    }
}
