package dev.mw.fbbluemap.create;

import com.flowpowered.math.vector.Vector3i;
import de.bluecolored.bluemap.core.map.TextureGallery;
import de.bluecolored.bluemap.core.map.TileMetaConsumer;
import de.bluecolored.bluemap.core.map.hires.RenderPass;
import de.bluecolored.bluemap.core.map.hires.RenderPassType;
import de.bluecolored.bluemap.core.map.hires.RenderSettings;
import de.bluecolored.bluemap.core.map.hires.TileModelView;
import de.bluecolored.bluemap.core.map.hires.block.BlockStateModelRenderer;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.util.Key;
import de.bluecolored.bluemap.core.util.math.Color;
import de.bluecolored.bluemap.core.world.World;
import de.bluecolored.bluemap.core.world.block.Block;
import de.bluecolored.bluemap.core.world.block.BlockNeighborhood;
import de.bluecolored.bluemap.core.world.mca.MCAWorld;
import dev.mw.fbbluemap.nbt.io.NBTDeserializer;
import dev.mw.fbbluemap.nbt.tag.CompoundTag;
import dev.mw.fbbluemap.nbt.tag.ListTag;
import dev.mw.fbbluemap.nbt.tag.Tag;
import dev.mw.fbbluemap.Config;
import dev.mw.fbbluemap.FBBlueMap;
import dev.mw.fbbluemap.util.RegionFiles;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Draws Create's contraptions that stay in place (windmills and other bearings, pistons, pulleys, gantries) into
 * BlueMap's tiles, as they are in the world's entity files: turned as far as they were when saved. BlueMap reads
 * no entities, so without this a windmill's sails are missing from the map.
 * <p>
 * A contraption is drawn by the tile its anchor block is in (its blocks may reach into the next tiles). BlueMap
 * renders a tile again when its blocks change, not when a contraption turns, so the map shows a contraption as it
 * was the last time its tile was rendered.
 * <p>
 * A render pass of BlueMap's hires renderer, after its blocks: one instance per render thread.
 */
public final class Contraptions implements RenderPass
{
    public static final RenderPassType TYPE = new RenderPassType.Impl(new Key("fbbluemap", "contraptions"), Contraptions::new);

    /** Called once, before BlueMap starts rendering */
    public static void register()
    {
        RenderPassType.REGISTRY.register(TYPE);
    }

    private static final byte[][] NEEDLES = {
            "create:stationary_contraption".getBytes(StandardCharsets.US_ASCII),
            "create:gantry_contraption".getBytes(StandardCharsets.US_ASCII)
    };
    private static final int REGION_SIZE = 512;
    private static final int MAX_CACHED = 64;
    /** Per entity region file: its contraptions, as long as the file stays the same */
    private static final Map<Path, Cached> CACHE = new ConcurrentHashMap<>();
    private static final AtomicBoolean FAILURE_LOGGED = new AtomicBoolean();

    private record Cached(long modified, long size, List<Contraption> contraptions) { }

    private final ResourcePack pack;
    private final RenderSettings settings;
    private final BlockStateModelRenderer blockRenderer;
    private final Color color = new Color();

    private Contraptions(ResourcePack pack, TextureGallery textures, RenderSettings settings)
    {
        this.pack = pack;
        this.settings = settings;
        this.blockRenderer = new BlockStateModelRenderer(pack, textures, settings);
    }

    /** Called when BlueMap renders a tile (min and max are its block columns, inclusive) */
    @Override
    public void render(World world, Vector3i modelMin, Vector3i modelMax, Vector3i modelAnchor, TileModelView tileModel, TileMetaConsumer tileMetaConsumer)
    {
        if (!(world instanceof MCAWorld mcaWorld) || !Config.drawContraptions())
        {
            return;
        }
        try
        {
            Path entities = mcaWorld.getDimensionFolder().resolve("entities");
            if (!Files.isDirectory(entities))
            {
                return;
            }
            int minRegionX = Math.floorDiv(modelMin.getX(), REGION_SIZE), maxRegionX = Math.floorDiv(modelMax.getX(), REGION_SIZE);
            int minRegionZ = Math.floorDiv(modelMin.getZ(), REGION_SIZE), maxRegionZ = Math.floorDiv(modelMax.getZ(), REGION_SIZE);
            for (int regionX = minRegionX; regionX <= maxRegionX; regionX++)
            {
                for (int regionZ = minRegionZ; regionZ <= maxRegionZ; regionZ++)
                {
                    for (Contraption contraption : contraptions(entities, regionX, regionZ))
                    {
                        int x = contraption.anchorX(), z = contraption.anchorZ();
                        if (x >= modelMin.getX() && x <= modelMax.getX() && z >= modelMin.getZ() && z <= modelMax.getZ()
                                && settings.isInsideRenderBoundaries(x, z))
                        {
                            draw(contraption, world, modelAnchor, tileModel);
                        }
                    }
                }
            }
        }
        catch (RuntimeException e)
        {
            if (!FAILURE_LOGGED.getAndSet(true))
            {
                FBBlueMap.LOGGER.warn("Couldn't draw Create's contraptions in a BlueMap tile (logged once)", e);
            }
        }
    }

    /** The contraptions of the entity region file, or none if there's no such file */
    public static List<Contraption> contraptions(Path entitiesFolder, int regionX, int regionZ)
    {
        Path file = entitiesFolder.resolve("r." + regionX + "." + regionZ + ".mca");
        BasicFileAttributes attributes;
        try
        {
            attributes = Files.readAttributes(file, BasicFileAttributes.class);
        }
        catch (IOException e)
        {
            return List.of();
        }
        long modified = attributes.lastModifiedTime().toMillis();
        Cached cached = CACHE.get(file);
        if (cached != null && cached.modified == modified && cached.size == attributes.size())
        {
            return cached.contraptions;
        }

        List<Contraption> contraptions = new ArrayList<>();
        try
        {
            RegionFiles.forEachChunk(file, regionX, regionZ, (index, data) ->
            {
                if (RegionFiles.contains(data, NEEDLES[0]) || RegionFiles.contains(data, NEEDLES[1]))
                {
                    readChunk(data, contraptions);
                }
                return true;
            });
        }
        catch (IOException e)
        {
            FBBlueMap.LOGGER.debug("Couldn't read entity file {}", file, e);
        }
        if (CACHE.size() >= MAX_CACHED)
        {
            CACHE.clear();
        }
        CACHE.put(file, new Cached(modified, attributes.size(), List.copyOf(contraptions)));
        return contraptions;
    }

    private static void readChunk(byte[] data, List<Contraption> contraptions)
    {
        try
        {
            Tag<?> tag = new NBTDeserializer(false).fromStream(new ByteArrayInputStream(data)).getTag();
            if (!(tag instanceof CompoundTag chunk) || (chunk.getListTag("Entities") == null))
            {
                return;
            }
            for (Tag<?> entity : chunk.getListTag("Entities"))
            {
                if (entity instanceof CompoundTag compound)
                {
                    Contraption contraption = Contraption.read(compound);
                    if (contraption != null)
                    {
                        contraptions.add(contraption);
                    }
                }
            }
        }
        catch (IOException | RuntimeException e)
        {
            if (!FAILURE_LOGGED.getAndSet(true))
            {
                FBBlueMap.LOGGER.warn("Couldn't read a contraption (logged once)", e);
            }
        }
    }

    private void draw(Contraption contraption, World world, Vector3i modelAnchor, TileModelView tileModel)
    {
        TileModelView view = tileModel.initialize();
        int start = view.getStart();
        ContraptionWorld blocks = new ContraptionWorld(contraption, world);
        BlockNeighborhood block = new BlockNeighborhood(new Block(blocks, 0, 0, 0), pack, settings, world.getDimensionType());
        int anchorX = contraption.anchorX(), anchorY = contraption.anchorY(), anchorZ = contraption.anchorZ();
        for (long key : contraption.blocks().keySet())
        {
            int x = Contraption.keyX(key), y = Contraption.keyY(key), z = Contraption.keyZ(key);
            block.set(anchorX + x, anchorY + y, anchorZ + z);
            view.initialize();
            blockRenderer.render(block, view, color);
            view.translate(x, y, z);
        }
        view.initialize(start);
        if (view.getSize() == 0)
        {
            return;
        }
        if (contraption.axis() >= 0 && contraption.angle() % 360 != 0)
        {
            // Create turns it about the middle of its anchor block
            view.translate(-0.5f, -0.5f, -0.5f)
                    .rotate((float) contraption.angle(), contraption.axis() == 0 ? 1 : 0, contraption.axis() == 1 ? 1 : 0, contraption.axis() == 2 ? 1 : 0)
                    .translate(0.5f, 0.5f, 0.5f);
        }
        // Tile models are relative to the tile's anchor
        view.translate((float) (contraption.x() - modelAnchor.getX()), (float) (contraption.y() - modelAnchor.getY()), (float) (contraption.z() - modelAnchor.getZ()));
    }

}
