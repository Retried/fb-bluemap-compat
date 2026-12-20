package dev.mw.fbbluemap.snow;

import de.bluecolored.bluemap.core.world.BlockState;
import org.jetbrains.annotations.Nullable;

/**
 * A block that Snow! Real Magic covered with snow: a slab, stairs, fence, fence gate or wall under snow
 * ({@code snowrealmagic:slab}, ...) or a plant inside a snow layer ({@code snowrealmagic:snow}). The mod keeps the
 * block it covers in its block entity and draws both, while its own model is only the snow. To BlueMap it's the
 * same block state as the snowy block (same name and properties, equal to it), this mod draws the covered block
 * next to it.
 * <pre>
 * {id: "snowrealmagic:texture_tile" (or "snowrealmagic:tile"), x, y, z,
 *  State: {Name: "minecraft:stone_slab", Properties: {...}}}   (or Block: "minecraft:grass" for a default state)
 * </pre>
 */
public final class SnowCoveredState extends BlockState
{
    public static final String NAMESPACE = "snowrealmagic";

    private final BlockState covered;

    public SnowCoveredState(BlockState snowy, BlockState covered)
    {
        super(snowy.getId(), snowy.getProperties());
        this.covered = covered;
    }

    /** The block under the snow */
    public BlockState covered()
    {
        return covered;
    }

    /** A slab under snow: its snow (2 pixels on the slab) is drawn by the mod, its model is empty */
    public boolean isSlab()
    {
        return getId().getValue().equals("slab");
    }

    /** @return Whether a block entity of this id keeps a block under snow */
    public static boolean isSnowBlockEntity(String id)
    {
        return id.equals(NAMESPACE + ":texture_tile") || id.equals(NAMESPACE + ":tile");
    }

    @Nullable
    public static SnowCoveredState of(BlockState snowy, @Nullable BlockState covered)
    {
        if (covered == null || covered.isAir() || !snowy.getId().getNamespace().equals(NAMESPACE))
        {
            return null;
        }
        return new SnowCoveredState(snowy, covered);
    }
}
