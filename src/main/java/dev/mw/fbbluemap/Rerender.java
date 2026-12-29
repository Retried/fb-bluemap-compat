package dev.mw.fbbluemap;

import com.flowpowered.math.vector.Vector2i;
import de.bluecolored.bluemap.api.BlueMapAPI;
import de.bluecolored.bluemap.api.BlueMapMap;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.resources.pack.resourcepack.model.Model;
import dev.mw.fbbluemap.bluemap.BlockTints;
import dev.mw.fbbluemap.bluemap.PackExtras;
import dev.mw.fbbluemap.domum.MaterialBlockState;
import dev.mw.fbbluemap.mixin.ModelAccessor;
import dev.mw.fbbluemap.util.RegionFiles;
import net.minecraftforge.fml.loading.FMLPaths;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Uses BlueMapAPI to render again the regions with what this mod draws (framed blocks, copycats, Create's train
 * tracks and contraptions, other mods' tinted plants). BlueMap only renders a region again when its file changes, so tiles rendered before
 * this mod was installed would keep the old cubes and miss the rest.
 * <p>
 * Once per map (and again when {@link #RENDER_VERSION} goes up), the map's region files (and entity files, for
 * contraptions) are searched in the background, and only the regions with such blocks are handed to BlueMap's
 * render queue ({@code RenderManager.scheduleMapUpdateTask(map, regions, force)}). {@code /fbbluemap rerender}
 * does it on demand.
 */
public final class Rerender
{
    /** Raise when a change to the mod changes how something it draws looks on the map */
    static final int RENDER_VERSION = 7;

    /** In region files: framed blocks, copycats, train tracks (and their curves), display boards, Domum Ornamentum */
    static final byte[][] BLOCK_NEEDLES = needles("framedblocks:", "copycat", "create:track", "create:flap_display", "snowrealmagic:", MaterialBlockState.BLOCK_ENTITY);
    /** In entity files: Create's contraptions that stand still (see create.Contraptions) */
    static final byte[][] ENTITY_NEEDLES = needles("create:stationary_contraption", "create:gantry_contraption");
    private static final Pattern REGION_FILE = Pattern.compile("^r\\.(-?\\d+)\\.(-?\\d+)\\.mca$");
    private static final ExecutorService SCANNER = Executors.newSingleThreadExecutor(r ->
    {
        Thread thread = new Thread(r, "FBBlueMap-RegionScan");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        return thread;
    });
    /** Goes up whenever BlueMap is (re)enabled or disabled: scans of an older BlueMap instance stop */
    private static final AtomicInteger GENERATION = new AtomicInteger();

    @Nullable
    private static volatile BlueMapAPI api;

    static void onEnable(BlueMapAPI blueMap)
    {
        // Runs on BlueMap's loading thread: never let it fail BlueMap's start
        try
        {
            enable(blueMap);
        }
        catch (RuntimeException e)
        {
            FBBlueMap.LOGGER.error("Couldn't queue the regions with framed blocks, copycats, tracks or contraptions for rendering after BlueMap started", e);
        }
    }

    private static void enable(BlueMapAPI blueMap)
    {
        api = blueMap;
        int generation = GENERATION.incrementAndGet();

        // The mixins took (ModelAccessor is one) and BlueMap makes its resource packs with this mod's extension
        boolean hooked = ModelAccessor.class.isAssignableFrom(Model.class)
                && ResourcePack.Extension.REGISTRY.get(PackExtras.TYPE.getKey()) != null;
        if (hooked)
        {
            FBBlueMap.LOGGER.info("BlueMap {} is running: framed blocks and copycats are drawn in their shape and camo, with Create's tracks, curves and contraptions", blueMap.getBlueMapVersion());
        }
        else
        {
            FBBlueMap.LOGGER.error("BlueMap {} is running, but this mod couldn't hook into it: framed blocks stay plain cubes, copycats, curves and contraptions invisible. " +
                    "This mod needs BlueMap 5.31 (the Forge 1.19.2 backport).", blueMap.getBlueMapVersion());
            return;
        }

        if (!Config.rerenderAfterInstall())
        {
            return;
        }
        List<BlueMapMap> maps = new ArrayList<>();
        for (BlueMapMap map : blueMap.getMaps())
        {
            if (doneVersion(map.getId()) < RENDER_VERSION)
            {
                maps.add(map);
            }
        }
        if (!maps.isEmpty())
        {
            SCANNER.execute(() -> scan(blueMap, generation, maps, true));
        }
    }

    static void onDisable(BlueMapAPI blueMap)
    {
        if (api == blueMap)
        {
            api = null;
        }
        GENERATION.incrementAndGet();
    }

    /** For the command: scans the map (or all maps) now, whether it was done before or not */
    static String rerenderNow(@Nullable String mapId)
    {
        BlueMapAPI blueMap = api;
        if (blueMap == null)
        {
            return "BlueMap isn't running (yet).";
        }
        List<BlueMapMap> maps = new ArrayList<>();
        for (BlueMapMap map : blueMap.getMaps())
        {
            if (mapId == null || map.getId().equals(mapId))
            {
                maps.add(map);
            }
        }
        if (maps.isEmpty())
        {
            return "No BlueMap map with the id '" + mapId + "'.";
        }
        int generation = GENERATION.get();
        SCANNER.execute(() -> scan(blueMap, generation, maps, false));
        return "Searching " + maps.size() + " map(s) for framed blocks, copycats, tracks, contraptions and tinted plants, their regions go into BlueMap's render queue (see the server log).";
    }

    private static void scan(BlueMapAPI blueMap, int generation, List<BlueMapMap> maps, boolean remember)
    {
        // Maps of the same world share one search
        Map<Path, List<Vector2i>> regionsByWorld = new HashMap<>();
        Set<String> tintedBlocks = BlockTints.blocks();
        for (BlueMapMap map : maps)
        {
            if (GENERATION.get() != generation)
            {
                return;
            }
            if (map.isFrozen())
            {
                FBBlueMap.LOGGER.info("BlueMap map '{}' is frozen, it's rendered again once it's unfrozen and rendered", map.getId());
                continue;
            }
            try
            {
                Path worldFolder = map.getWorld().getSaveFolder().toAbsolutePath().normalize();
                List<Vector2i> regions = regionsByWorld.get(worldFolder);
                if (regions == null)
                {
                    long start = System.currentTimeMillis();
                    List<Vector2i> blocks = regionsWith(worldFolder.resolve("region"), BLOCK_NEEDLES, tintedBlocks, generation);
                    List<Vector2i> entities = regionsWith(worldFolder.resolve("entities"), ENTITY_NEEDLES, Set.of(), generation);
                    if (blocks == null || entities == null)
                    {
                        return;
                    }
                    regions = new ArrayList<>(blocks);
                    for (Vector2i region : entities)
                    {
                        if (!regions.contains(region))
                        {
                            regions.add(region);
                        }
                    }
                    regionsByWorld.put(worldFolder, regions);
                    FBBlueMap.LOGGER.info("Found framed blocks, copycats, tracks, contraptions or tinted plants in {} region(s) of {} ({} ms)",
                            regions.size(), worldFolder, System.currentTimeMillis() - start);
                }
                if (!regions.isEmpty())
                {
                    blueMap.getRenderManager().scheduleMapUpdateTask(map, regions, true);
                    FBBlueMap.LOGGER.info("BlueMap map '{}': {} region(s) queued for rendering", map.getId(), regions.size());
                }
                if (remember)
                {
                    setDoneVersion(map.getId(), RENDER_VERSION);
                }
            }
            catch (Exception e)
            {
                FBBlueMap.LOGGER.warn("Couldn't queue the regions of BlueMap map '{}' for rendering", map.getId(), e);
            }
        }
    }

    /** @return The regions whose file has any of the names, or null if BlueMap was stopped meanwhile */
    @Nullable
    private static List<Vector2i> regionsWith(Path regionFolder, byte[][] needles, Set<String> ids, int generation) throws IOException
    {
        List<Vector2i> regions = new ArrayList<>();
        if (!Files.isDirectory(regionFolder))
        {
            return regions;
        }
        List<Path> files;
        try (Stream<Path> list = Files.list(regionFolder))
        {
            files = list.toList();
        }
        for (Path file : files)
        {
            if (GENERATION.get() != generation)
            {
                return null;
            }
            Matcher matcher = REGION_FILE.matcher(file.getFileName().toString());
            if (!matcher.matches())
            {
                continue;
            }
            int regionX = Integer.parseInt(matcher.group(1));
            int regionZ = Integer.parseInt(matcher.group(2));
            try
            {
                if (contains(file, regionX, regionZ, needles, ids))
                {
                    regions.add(new Vector2i(regionX, regionZ));
                }
            }
            catch (IOException e)
            {
                FBBlueMap.LOGGER.debug("Couldn't read region file {}", file, e);
            }
        }
        return regions;
    }

    /**
     * Reads the region file (read only; the server may be writing it meanwhile, then a chunk might just be
     * missed) and looks for any of the names (parts of ids) and ids in its chunks: block names are in the chunk's block palette, block
     * entity and entity ids in their data. Stops at the first hit.
     */
    static boolean contains(Path file, int regionX, int regionZ, byte[][] needles, Set<String> ids) throws IOException
    {
        boolean[] found = new boolean[1];
        RegionFiles.forEachChunk(file, regionX, regionZ, (index, data) ->
        {
            for (byte[] needle : needles)
            {
                if (RegionFiles.contains(data, needle))
                {
                    found[0] = true;
                    return false;
                }
            }
            if (RegionFiles.containsId(data, ids))
            {
                found[0] = true;
                return false;
            }
            return true;
        });
        return found[0];
    }

    private static byte[][] needles(String... names)
    {
        byte[][] needles = new byte[names.length][];
        for (int i = 0; i < names.length; i++)
        {
            needles[i] = names[i].getBytes(StandardCharsets.US_ASCII);
        }
        return needles;
    }

    // ---- Which maps were rendered again already: config/fbbluemap/rerendered.properties ----

    private static Path stateFile()
    {
        return FMLPaths.CONFIGDIR.get().resolve(FBBlueMap.MOD_ID).resolve("rerendered.properties");
    }

    private static synchronized int doneVersion(String mapId)
    {
        try
        {
            return Integer.parseInt(loadState().getProperty(mapId, "0"));
        }
        catch (NumberFormatException e)
        {
            return 0;
        }
    }

    private static synchronized void setDoneVersion(String mapId, int version)
    {
        Properties state = loadState();
        state.setProperty(mapId, Integer.toString(version));
        Path file = stateFile();
        try
        {
            Files.createDirectories(file.getParent());
            try (Writer writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8))
            {
                state.store(writer, "BlueMap maps rendered again for this mod (map id = render version of FramedBlocks BlueMap Compat)."
                        + " Remove a line to render that map's framed blocks, copycats, tracks and contraptions again on the next start.");
            }
        }
        catch (IOException e)
        {
            FBBlueMap.LOGGER.warn("Couldn't save {}", file, e);
        }
    }

    private static Properties loadState()
    {
        Properties state = new Properties();
        Path file = stateFile();
        if (Files.isRegularFile(file))
        {
            try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8))
            {
                state.load(reader);
            }
            catch (IOException e)
            {
                FBBlueMap.LOGGER.warn("Couldn't read {}", file, e);
            }
        }
        return state;
    }

    private Rerender() { }
}
