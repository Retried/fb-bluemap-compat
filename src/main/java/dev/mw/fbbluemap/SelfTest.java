package dev.mw.fbbluemap;

import com.flowpowered.math.vector.Vector2i;
import com.mojang.serialization.Codec;
import de.bluecolored.bluemap.common.BlueMapService;
import de.bluecolored.bluemap.common.config.BlueMapConfigs;
import de.bluecolored.bluemap.common.serverinterface.ServerEventListener;
import de.bluecolored.bluemap.common.rendermanager.MapUpdateTask;
import de.bluecolored.bluemap.common.rendermanager.RenderManager;
import de.bluecolored.bluemap.common.serverinterface.Player;
import de.bluecolored.bluemap.common.serverinterface.ServerInterface;
import de.bluecolored.bluemap.common.serverinterface.ServerWorld;
import de.bluecolored.bluemap.core.MinecraftVersion;
import de.bluecolored.bluemap.core.map.BmMap;
import de.bluecolored.bluemap.core.mca.MCAWorld;
import de.bluecolored.bluemap.core.resources.resourcepack.ResourcePack;
import de.bluecolored.bluemap.core.resources.resourcepack.blockmodel.BlockModel;
import de.bluecolored.bluemap.core.resources.resourcepack.blockmodel.Element;
import de.bluecolored.bluemap.core.resources.resourcepack.blockmodel.Face;
import de.bluecolored.bluemap.core.resources.resourcepack.blockstate.Variant;
import de.bluecolored.bluemap.core.util.Direction;
import de.bluecolored.bluemap.core.world.BlockProperties;
import dev.mw.fbbluemap.bluemap.PackExtras;
import dev.mw.fbbluemap.bluemap.CamoBlockState;
import dev.mw.fbbluemap.create.Contraption;
import dev.mw.fbbluemap.create.Contraptions;
import dev.mw.fbbluemap.create.DisplayState;
import dev.mw.fbbluemap.create.TrackCurve;
import dev.mw.fbbluemap.create.TrackCurves;
import dev.mw.fbbluemap.create.TrackState;
import dev.mw.fbbluemap.mesh.FontGlyphs;
import dev.mw.fbbluemap.mesh.Mesh;
import dev.mw.fbbluemap.mesh.ObjModels;
import dev.mw.fbbluemap.shape.FramedGeometry;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.storage.RegionFile;
import net.minecraft.world.level.material.Fluids;
import net.minecraftforge.data.event.GatherDataEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;
import xfacthd.framedblocks.common.block.AbstractFramedDoubleBlock;

import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * Development only (left out of the jar): renders a small test world with BlueMap, with this mod's hooks in
 * place, without starting a server. Runs in Forge's data generator ({@code ./gradlew.bat runSelftest}), which
 * loads FramedBlocks, BlueMap and the mixins.
 * <p>
 * The world is written with Minecraft's own chunk codecs, the block entities by FramedBlocks itself. BlueMap then
 * renders it like its command line version does, into {@code build/selftest/web} (a static BlueMap web app).
 * Checks along the way end up in {@code build/selftest/report.txt}; any failed check fails the run.
 */
@Mod.EventBusSubscriber(modid = FBBlueMap.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD)
public final class SelfTest
{
    private static final int Y = -60;
    private static final List<String> REPORT = new ArrayList<>();
    private static int failures;

    @SubscribeEvent
    public static void onGatherData(GatherDataEvent event)
    {
        String dir = System.getProperty("fbbluemap.selftest");
        if (dir == null)
        {
            return;
        }
        Path root = Path.of(dir).toAbsolutePath();
        try
        {
            run(root);
        }
        catch (Throwable t)
        {
            fail("Exception: " + t);
            FBBlueMap.LOGGER.error("Self test crashed", t);
        }
        finally
        {
            try
            {
                Files.write(root.resolve("report.txt"), REPORT);
            }
            catch (IOException e)
            {
                FBBlueMap.LOGGER.error("Couldn't write the report", e);
            }
        }
        REPORT.forEach(line -> FBBlueMap.LOGGER.info("[selftest] {}", line));
        FBBlueMap.LOGGER.info("[selftest] {} check(s) failed, report in {}", failures, root.resolve("report.txt"));
        // Done: other mods' data generators (Create Connected's needs Copycats+, which isn't here) aren't wanted
        System.exit(failures > 0 ? 1 : 0);
    }

    // ---- The scene ----

    private record Entry(int x, int y, int z, String block, @Nullable String camo, @Nullable String camoTwo, @Nullable CompoundTag data)
    {
        Entry(int x, int y, int z, String block, @Nullable String camo, @Nullable String camoTwo)
        {
            this(x, y, z, block, camo, camoTwo, null);
        }
    }

    /** Create's blocks, with their block entity data written by hand in the format Create saves (see a real world) */
    private static Entry create(int x, int y, int z, String block, CompoundTag data)
    {
        return new Entry(x, y, z, block, null, null, data);
    }

    private static CompoundTag copycat(String id, String material)
    {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", id);
        tag.put("Material", NbtUtils.writeBlockState(parseState(material)));
        return tag;
    }

    private static final int CURVE = 8;

    /**
     * A track turning 90 degrees over CURVE blocks: from the track at x, z heading east, to the track at
     * x + CURVE, z + CURVE heading south. Both tracks keep the curve, the first one draws it.
     */
    private static CompoundTag track(boolean start, boolean girder)
    {
        CompoundTag connection = new CompoundTag();
        int sign = start ? 1 : -1;
        ListTag positions = new ListTag();
        positions.add(NbtUtils.writeBlockPos(BlockPos.ZERO));
        positions.add(NbtUtils.writeBlockPos(new BlockPos(sign * CURVE, 0, sign * CURVE)));
        connection.put("Positions", positions);
        double[][] starts = start
                ? new double[][] { { 1.0, 0, 0.5 }, { CURVE + 0.5, 0, CURVE } }
                : new double[][] { { 0.5, 0, 0 }, { 1 - CURVE, 0, 0.5 - CURVE } };
        double[][] axes = start ? new double[][] { { 1, 0, 0 }, { 0, 0, -1 } } : new double[][] { { 0, 0, -1 }, { 1, 0, 0 } };
        connection.put("Starts", vectors(starts));
        connection.put("Axes", vectors(axes));
        connection.put("Normals", vectors(new double[][] { { 0, 1, 0 }, { 0, 1, 0 } }));
        connection.putBoolean("Primary", start);
        connection.putBoolean("Girder", girder);
        connection.putString("Material", "create:andesite");
        ListTag connections = new ListTag();
        connections.add(connection);
        CompoundTag tag = new CompoundTag();
        tag.putString("id", "create:track");
        tag.put("Connections", connections);
        return tag;
    }

    private static ListTag vectors(double[][] vectors)
    {
        ListTag list = new ListTag();
        for (double[] vector : vectors)
        {
            ListTag v = new ListTag();
            for (double d : vector)
            {
                v.add(net.minecraft.nbt.DoubleTag.valueOf(d));
            }
            CompoundTag compound = new CompoundTag();
            compound.put("V", v);
            list.add(compound);
        }
        return list;
    }

    private static CompoundTag trackEntity()
    {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", "create:track");
        return tag;
    }

    /** Where the tracks curve: first track, start of the curve, and the girder curve */
    private static final BlockPos CURVE_A = new BlockPos(60, Y, 4);
    private static final BlockPos GIRDER_A = new BlockPos(60, Y + 3, 20);
    /** Steam 'n' Rails tracks, written as Create's track and renamed in their chunk's palette (its mod can't start here) */
    private static final BlockPos OAK_A = new BlockPos(80, Y, 34);
    private static final BlockPos NARROW_A = new BlockPos(80, Y, 50);
    private static final Map<ChunkPos, Map<String, String>> RENAMED = Map.of(
            new ChunkPos(OAK_A), Map.of("create:track", "railways:track_oak"),
            new ChunkPos(NARROW_A), Map.of("create:track", "railways:track_oak_narrow"));

    /** A windmill: the bearing at WINDMILL + south, its contraption turned 30 degrees about z */
    private static final BlockPos WINDMILL = new BlockPos(40, Y + 6, 20);
    private static final float WINDMILL_ANGLE = 30;
    /** A piston's platform, part way out (no turning) */
    private static final double[] PLATFORM = { 30, Y + 3.5, 30 };

    /** A display board 3 blocks wide, 2 high, facing south: its controller (top left from the front) */
    private static final BlockPos BOARD = new BlockPos(24, Y + 2, 16);

    private static CompoundTag board()
    {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", "create:flap_display");
        tag.putBoolean("Controller", true);
        tag.putInt("XSize", 3);
        tag.putInt("YSize", 2);
        // FlapDisplayBlockEntity#getMaxCharCount: (3 * 16 - 2) / 3.5 = 13 flaps of 7
        tag.put("Display0", layout(section(91, "Stacja Łódź", false, false, false)));
        tag.put("Display1", layout(section(91, "Peron 2", false, false, false)));
        tag.putString("Dye1", "RED");
        tag.putBoolean("GlowingLine1", true);
        tag.put("Display2", layout(section(35, "12:45", true, true, false), section(42, "Kraków", false, false, true)));
        tag.put("Display3", layout());
        return tag;
    }

    private static CompoundTag layout(CompoundTag... sections)
    {
        ListTag list = new ListTag();
        list.addAll(List.of(sections));
        CompoundTag tag = new CompoundTag();
        tag.putString("Key", "Default");
        tag.put("Sections", list);
        return tag;
    }

    private static CompoundTag section(float width, String text, boolean single, boolean gap, boolean rightAligned)
    {
        CompoundTag tag = new CompoundTag();
        tag.putFloat("Width", width);
        tag.putString("Cycle", "alphabet");
        tag.putString("Text", net.minecraft.network.chat.Component.Serializer.toJson(net.minecraft.network.chat.Component.literal(text)));
        if (single)
        {
            tag.putBoolean("SingleFlap", true);
        }
        if (gap)
        {
            tag.putBoolean("Gap", true);
        }
        if (rightAligned)
        {
            tag.putBoolean("RightAligned", true);
        }
        return tag;
    }

    private static List<Entry> createScene()
    {
        List<Entry> e = new ArrayList<>();
        // A display board: the controller keeps the text
        for (int x = 0; x < 3; x++)
        {
            for (int y = 0; y < 2; y++)
            {
                CompoundTag data = x == 0 && y == 0 ? board() : new CompoundTag();
                e.add(create(BOARD.getX() + x, BOARD.getY() - y, BOARD.getZ(), "create:display_board[facing=south]", data));
            }
        }
        // Copycats: Create's and Create Connected's
        e.add(create(0, Y, 12, "create:copycat_panel[facing=north]", copycat("create:copycat", "minecraft:oak_planks")));
        e.add(create(2, Y, 12, "create:copycat_panel[facing=up]", copycat("create:copycat", "minecraft:stone_bricks")));
        e.add(create(4, Y, 12, "create:copycat_step[facing=south,half=bottom]", copycat("create:copycat", "minecraft:bricks")));
        e.add(create(6, Y, 12, "create:copycat_panel[facing=north]", copycat("create:copycat", "create:copycat_base")));
        e.add(create(8, Y, 12, "create_connected:copycat_slab", copycat("create_connected:copycat", "minecraft:grass_block[snowy=false]")));
        e.add(create(10, Y, 12, "create_connected:copycat_stairs", copycat("create_connected:copycat", "minecraft:oak_log[axis=y]")));
        e.add(create(12, Y, 12, "create_connected:copycat_beam", copycat("create_connected:copycat", "minecraft:quartz_block")));
        e.add(create(14, Y, 12, "create_connected:copycat_vertical_step", copycat("create_connected:copycat", "minecraft:spruce_planks")));

        // Tracks: straight (a JSON model), diagonal, sloped and crossing (OBJ models)
        for (int z = -2; z <= 2; z++)
        {
            e.add(create(48, Y, z, "create:track[shape=zo]", trackEntity()));
        }
        e.add(create(50, Y, 0, "create:track[shape=pd]", trackEntity()));
        e.add(create(52, Y, 0, "create:track[shape=nd]", trackEntity()));
        e.add(create(54, Y, 0, "create:track[shape=as]", trackEntity()));
        e.add(create(56, Y, 0, "create:track[shape=cr_pdx]", trackEntity()));
        // Curves: Create's, one on a girder, and Steam 'n' Rails' oak (standard and narrow gauge)
        for (BlockPos a : List.of(CURVE_A, GIRDER_A, OAK_A, NARROW_A))
        {
            boolean girder = a == GIRDER_A;
            e.add(create(a.getX(), a.getY(), a.getZ(), "create:track[shape=xo]", track(true, girder)));
            e.add(create(a.getX() + CURVE, a.getY(), a.getZ() + CURVE, "create:track[shape=zo]", track(false, girder)));
        }
        // The windmill's bearing (its sails are a contraption, see contraptions())
        e.add(create(WINDMILL.getX(), WINDMILL.getY(), WINDMILL.getZ() + 1, "create:windmill_bearing[facing=north]", new CompoundTag()));
        return e;
    }

    /** Create's contraption entities, in the format Create saves them */
    private static List<CompoundTag> contraptions()
    {
        List<CompoundTag> entities = new ArrayList<>();

        // Windmill: sails in a cross around a framed cube (gold camo), a copycat step on it
        Map<BlockPos, String> windmill = new LinkedHashMap<>();
        Map<BlockPos, CompoundTag> windmillData = new HashMap<>();
        windmill.put(BlockPos.ZERO, "framedblocks:framed_cube");
        CompoundTag framedData = new CompoundTag();
        framedData.putString("id", "framedblocks:framed_cube");
        framedData.put("camo", camoTag("minecraft:gold_block"));
        windmillData.put(BlockPos.ZERO, framedData);
        for (int i = 1; i <= 4; i++)
        {
            windmill.put(new BlockPos(i, 0, 0), "create:white_sail[facing=north]");
            windmill.put(new BlockPos(-i, 0, 0), "create:white_sail[facing=north]");
            windmill.put(new BlockPos(0, i, 0), "create:white_sail[facing=north]");
            windmill.put(new BlockPos(0, -i, 0), "create:white_sail[facing=north]");
        }
        windmill.put(new BlockPos(1, 1, 0), "create:copycat_step[facing=north,half=bottom]");
        windmillData.put(new BlockPos(1, 1, 0), copycat("create:copycat", "minecraft:bricks"));
        CompoundTag mill = contraption(new double[] { WINDMILL.getX(), WINDMILL.getY(), WINDMILL.getZ() }, windmill, windmillData);
        mill.putFloat("Angle", WINDMILL_ANGLE);
        mill.putString("Axis", "Z");
        entities.add(mill);

        // Piston platform: 3x3 planks with a framed slab (red camo) in the middle
        Map<BlockPos, String> platform = new LinkedHashMap<>();
        Map<BlockPos, CompoundTag> platformData = new HashMap<>();
        for (int x = 0; x < 3; x++)
        {
            for (int z = 0; z < 3; z++)
            {
                platform.put(new BlockPos(x, 0, z), "minecraft:oak_planks");
            }
        }
        platform.put(new BlockPos(1, 1, 1), "framedblocks:framed_slab");
        CompoundTag slabData = new CompoundTag();
        slabData.putString("id", "framedblocks:framed_slab");
        slabData.put("camo", camoTag("minecraft:red_wool"));
        platformData.put(new BlockPos(1, 1, 1), slabData);
        entities.add(contraption(PLATFORM, platform, platformData));
        return entities;
    }

    private static CompoundTag contraption(double[] pos, Map<BlockPos, String> blocks, Map<BlockPos, CompoundTag> data)
    {
        ListTag palette = new ListTag();
        Map<String, Integer> paletteIndex = new HashMap<>();
        ListTag blockList = new ListTag();
        blocks.forEach((rel, state) ->
        {
            int index = paletteIndex.computeIfAbsent(state, s ->
            {
                palette.add(NbtUtils.writeBlockState(parseState(s)));
                return palette.size() - 1;
            });
            CompoundTag block = new CompoundTag();
            block.putLong("Pos", rel.asLong());
            block.putInt("State", index);
            if (data.containsKey(rel))
            {
                block.put("Data", data.get(rel));
            }
            blockList.add(block);
        });
        CompoundTag blocksTag = new CompoundTag();
        blocksTag.put("Palette", palette);
        blocksTag.put("BlockList", blockList);
        CompoundTag contraption = new CompoundTag();
        contraption.putString("Type", "bearing");
        contraption.put("Blocks", blocksTag);

        CompoundTag entity = new CompoundTag();
        entity.putString("id", "create:stationary_contraption");
        ListTag position = new ListTag();
        for (double d : pos)
        {
            position.add(net.minecraft.nbt.DoubleTag.valueOf(d));
        }
        entity.put("Pos", position);
        entity.put("Contraption", contraption);
        return entity;
    }

    private static List<Entry> scene()
    {
        List<Entry> e = new ArrayList<>();
        // Row z=0: one of each kind
        e.add(new Entry(0, Y, 0, "framedblocks:framed_cube", "minecraft:stone_bricks", null));
        e.add(new Entry(2, Y, 0, "framedblocks:framed_slab", "minecraft:oak_planks", null));
        e.add(new Entry(4, Y, 0, "framedblocks:framed_slab[top=true]", "minecraft:spruce_planks", null));
        e.add(new Entry(6, Y, 0, "framedblocks:framed_slope[facing=north]", "minecraft:grass_block[snowy=false]", null));
        e.add(new Entry(8, Y, 0, "framedblocks:framed_stairs[facing=east]", "minecraft:bricks", null));
        e.add(new Entry(10, Y, 0, "framedblocks:framed_panel[facing=north]", "minecraft:glass", null));
        e.add(new Entry(12, Y, 0, "framedblocks:framed_double_slab", "minecraft:deepslate_tiles", "minecraft:gold_block"));
        e.add(new Entry(14, Y, 0, "framedblocks:framed_slab", null, null));
        e.add(new Entry(16, Y, 0, "framedblocks:framed_cube", "minecraft:oak_log[axis=x]", null));
        e.add(new Entry(18, Y, 0, "framedblocks:framed_corner_slope", "minecraft:oak_leaves[persistent=true]", null));
        e.add(new Entry(20, Y, 0, "framedblocks:framed_post", "minecraft:oak_log[axis=y]", null));
        e.add(new Entry(22, Y, 0, "framedblocks:framed_cube", "fluid:minecraft:water", null));
        e.add(new Entry(24, Y, 0, "framedblocks:framed_torch", null, null));
        e.add(new Entry(26, Y, 0, "framedblocks:framed_wall", "minecraft:cobblestone", null));
        e.add(new Entry(28, Y, 0, "framedblocks:framed_fence", "minecraft:oak_planks", null));
        e.add(new Entry(30, Y, 0, "framedblocks:framed_door[half=lower,facing=south]", "minecraft:iron_block", null));
        e.add(new Entry(30, Y + 1, 0, "framedblocks:framed_door[half=upper,facing=south]", "minecraft:iron_block", null));
        e.add(new Entry(32, Y, 0, "framedblocks:framed_double_panel", "minecraft:red_wool", "minecraft:blue_wool"));
        e.add(new Entry(34, Y, 0, "framedblocks:framed_slope[facing=south,type=top]", "minecraft:quartz_block", null));
        e.add(new Entry(36, Y, 0, "framedblocks:framed_inner_corner_slope", "minecraft:terracotta", null));
        e.add(new Entry(38, Y, 0, "framedblocks:framed_double_slab", null, "minecraft:emerald_block"));
        e.add(new Entry(24, Y, 2, "framedblocks:framed_torch", "minecraft:spruce_planks", null));
        e.add(new Entry(26, Y, 2, "framedblocks:framed_pressure_plate", "minecraft:stone_bricks", null));
        e.add(new Entry(28, Y, 2, "framedblocks:framed_stone_button[face=floor]", "minecraft:oak_planks", null));
        e.add(new Entry(30, Y, 2, "framedblocks:framed_lever[face=floor]", "minecraft:stone_bricks", null));

        // Row z=-3: vanilla blocks to compare with
        e.add(new Entry(0, Y, -3, "minecraft:stone_bricks", null, null));
        e.add(new Entry(2, Y, -3, "minecraft:oak_slab", null, null));
        e.add(new Entry(4, Y, -3, "minecraft:spruce_slab[type=top]", null, null));
        e.add(new Entry(6, Y, -3, "minecraft:grass_block", null, null));
        e.add(new Entry(8, Y, -3, "minecraft:brick_stairs[facing=east]", null, null));
        e.add(new Entry(10, Y, -3, "minecraft:glass", null, null));
        e.add(new Entry(16, Y, -3, "minecraft:oak_log[axis=x]", null, null));
        e.add(new Entry(18, Y, -3, "minecraft:oak_leaves[persistent=true]", null, null));

        // A grass hill: slopes around grass camo cubes (tint, hidden faces between framed cubes)
        for (int x = 0; x <= 8; x++)
        {
            e.add(new Entry(x, Y, 4, "framedblocks:framed_slope[facing=south]", "minecraft:grass_block[snowy=false]", null));
            e.add(new Entry(x, Y, 5, "framedblocks:framed_cube", "minecraft:grass_block[snowy=false]", null));
            e.add(new Entry(x, Y, 6, "framedblocks:framed_cube", "minecraft:grass_block[snowy=false]", null));
            e.add(new Entry(x, Y + 1, 5, "framedblocks:framed_slope[facing=south]", "minecraft:grass_block[snowy=false]", null));
            e.add(new Entry(x, Y + 1, 6, "framedblocks:framed_slope[facing=north]", "minecraft:grass_block[snowy=false]", null));
            e.add(new Entry(x, Y, 7, "framedblocks:framed_slope[facing=north]", "minecraft:grass_block[snowy=false]", null));
        }
        // Two glass camo cubes side by side (no face between them)
        e.add(new Entry(12, Y, 4, "framedblocks:framed_cube", "minecraft:glass", null));
        e.add(new Entry(13, Y, 4, "framedblocks:framed_cube", "minecraft:glass", null));
        // A small house with a slope roof
        for (int x = 16; x <= 22; x++)
        {
            for (int z = 4; z <= 8; z++)
            {
                boolean wall = x == 16 || x == 22 || z == 4 || z == 8;
                if (wall)
                {
                    e.add(new Entry(x, Y, z, "framedblocks:framed_cube", "minecraft:stripped_spruce_log[axis=y]", null));
                }
            }
            e.add(new Entry(x, Y + 1, 4, "framedblocks:framed_slope[facing=south]", "minecraft:dark_oak_planks", null));
            e.add(new Entry(x, Y + 1, 5, "framedblocks:framed_cube", "minecraft:dark_oak_planks", null));
            e.add(new Entry(x, Y + 2, 5, "framedblocks:framed_slope[facing=south]", "minecraft:dark_oak_planks", null));
            e.add(new Entry(x, Y + 2, 6, "framedblocks:framed_slab[top=false]", "minecraft:dark_oak_planks", null));
            e.add(new Entry(x, Y + 2, 7, "framedblocks:framed_slope[facing=north]", "minecraft:dark_oak_planks", null));
            e.add(new Entry(x, Y + 1, 7, "framedblocks:framed_cube", "minecraft:dark_oak_planks", null));
            e.add(new Entry(x, Y + 1, 6, "framedblocks:framed_cube", "minecraft:dark_oak_planks", null));
            e.add(new Entry(x, Y + 1, 8, "framedblocks:framed_slope[facing=north]", "minecraft:dark_oak_planks", null));
        }
        return e;
    }

    private static void run(Path root) throws Exception
    {
        deleteRecursively(root.resolve("world"));
        deleteRecursively(root.resolve("web"));
        deleteRecursively(root.resolve("config"));
        deleteRecursively(root.resolve("data"));
        Files.createDirectories(root);

        // Done in FramedBlocks' common setup, which the data generator skips
        AbstractFramedDoubleBlock.cacheStatePairs();

        // ---- 1. The world, written like Minecraft writes it ----
        Map<BlockPos, BlockState> blocks = new HashMap<>();
        Map<BlockPos, CompoundTag> blockEntities = new HashMap<>();
        // BlueMap only renders a tile once every chunk under it exists: ground well around the scene
        for (int x = -48; x < 128; x++)
        {
            for (int z = -48; z < 96; z++)
            {
                blocks.put(new BlockPos(x, Y - 4, z), Blocks.BEDROCK.defaultBlockState());
                blocks.put(new BlockPos(x, Y - 3, z), Blocks.DIRT.defaultBlockState());
                blocks.put(new BlockPos(x, Y - 2, z), Blocks.DIRT.defaultBlockState());
                blocks.put(new BlockPos(x, Y - 1, z), Blocks.GRASS_BLOCK.defaultBlockState());
            }
        }
        Map<BlockPos, Entry> framedAt = new LinkedHashMap<>();
        List<Entry> entries = new ArrayList<>(scene());
        boolean connected = ModList.get().isLoaded("create_connected");
        for (Entry entry : createScene())
        {
            if (connected || !entry.block.startsWith("create_connected:"))
            {
                entries.add(entry);
            }
        }
        for (Entry entry : entries)
        {
            BlockPos pos = new BlockPos(entry.x, entry.y, entry.z);
            BlockState state = parseState(entry.block);
            blocks.put(pos, state);
            if (entry.data != null)
            {
                CompoundTag data = entry.data.copy();
                if (!data.isEmpty())
                {
                    data.putInt("x", pos.getX());
                    data.putInt("y", pos.getY());
                    data.putInt("z", pos.getZ());
                    blockEntities.put(pos, data);
                }
            }
            else if (state.getBlock() instanceof EntityBlock entityBlock)
            {
                BlockEntity be = entityBlock.newBlockEntity(pos, state);
                if (be != null)
                {
                    CompoundTag in = new CompoundTag();
                    if (entry.camo != null)
                    {
                        in.put("camo", camoTag(entry.camo));
                    }
                    if (entry.camoTwo != null)
                    {
                        in.put("camo_two", camoTag(entry.camoTwo));
                    }
                    be.load(in);
                    CompoundTag saved = be.saveWithFullMetadata();
                    keepCamo(saved, "camo", entry.camo, entry.block);
                    keepCamo(saved, "camo_two", entry.camoTwo, entry.block);
                    blockEntities.put(pos, saved);
                }
            }
            if ("framedblocks".equals(ForgeRegistries.BLOCKS.getKey(state.getBlock()).getNamespace()))
            {
                framedAt.put(pos, entry);
            }
        }
        CompoundTag sample = blockEntities.get(new BlockPos(12, Y, 0));
        report("Block entity NBT written by FramedBlocks (double slab): " + sample);
        writeWorld(root.resolve("world"), blocks, blockEntities);
        writeEntities(root.resolve("world/entities"), contraptions());
        check(Rerender.contains(root.resolve("world/region/r.0.0.mca"), 0, 0, Rerender.BLOCK_NEEDLES), "Region scan finds framed blocks in r.0.0.mca");
        check(!Rerender.contains(root.resolve("world/region/r.-1.-1.mca"), -1, -1, Rerender.BLOCK_NEEDLES), "Region scan finds no framed blocks in r.-1.-1.mca");
        check(Rerender.contains(root.resolve("world/entities/r.0.0.mca"), 0, 0, Rerender.ENTITY_NEEDLES), "Entity scan finds contraptions in entities/r.0.0.mca");

        // ---- 2. BlueMap, set up like its command line version ----
        Path config = root.resolve("config");
        Path data = root.resolve("data");
        Path web = root.resolve("web");
        Files.createDirectories(config.resolve("maps"));
        Files.createDirectories(config.resolve("storages"));
        Files.createDirectories(config.resolve("resourcepacks"));
        Files.createDirectories(data);
        // Where BlueMap would download Minecraft's client jar to (its assets: textures, models)
        String clientJar = "minecraft-client-" + MinecraftVersion.of("1.19.2").getResource().getVersion().getVersionString() + ".jar";
        Files.copy(Path.of(System.getProperty("fbbluemap.selftest.assets")), data.resolve(clientJar), StandardCopyOption.REPLACE_EXISTING);
        // On a server BlueMap finds FramedBlocks' textures in the mods folder
        for (String mod : List.of("framedblocks", "create", "create_connected"))
        {
            if (ModList.get().isLoaded(mod))
            {
                Files.copy(ModList.get().getModFileById(mod).getFile().getFilePath(), config.resolve("resourcepacks/" + mod + ".jar"), StandardCopyOption.REPLACE_EXISTING);
            }
        }
        // Mods that can't start here, only their assets (Steam 'n' Rails)
        Path packs = Path.of(System.getProperty("fbbluemap.selftest.packs"));
        if (Files.isDirectory(packs))
        {
            try (Stream<Path> jars = Files.list(packs))
            {
                for (Path jar : jars.toList())
                {
                    Files.copy(jar, config.resolve("resourcepacks/" + jar.getFileName()), StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
        Files.writeString(config.resolve("core.conf"), "accept-download: false\ndata: \"" + slashes(data) + "\"\nrender-thread-count: 2\nscan-for-mod-resources: false\nmetrics: false\n");
        Files.writeString(config.resolve("webserver.conf"), "enabled: false\nwebroot: \"" + slashes(web) + "\"\nport: 8100\n");
        Files.writeString(config.resolve("webapp.conf"), "enabled: true\nwebroot: \"" + slashes(web) + "\"\nupdate-settings-file: true\nuse-cookies: false\n");
        Files.writeString(config.resolve("storages/file.conf"), "storage-type: FILE\nroot: \"" + slashes(web.resolve("maps")) + "\"\ncompression: NONE\n");
        Files.writeString(config.resolve("maps/world.conf"), "name: \"FramedBlocks test\"\nworld: \"" + slashes(root.resolve("world")) + "\"\nsorting: 0\n" +
                "sky-color: \"#7dabff\"\nambient-light: 0.1\nworld-sky-light: 15\nremove-caves-below-y: -10000\ncave-detection-ocean-floor: -5\n" +
                "cave-detection-uses-block-light: false\nmin-inhabited-time: 0\nrender-edges: true\nsave-hires-layer: true\nstorage: \"file\"\n" +
                "ignore-missing-light-data: false\nmarker-sets: {}\n");

        TestServer server = new TestServer(config);
        BlueMapService blueMap = new BlueMapService(server, new BlueMapConfigs(server, data, web, false));
        blueMap.createOrUpdateWebApp(true);
        ResourcePack pack = blueMap.getResourcePack();
        check(pack instanceof PackExtras, "Mixin into BlueMap's ResourcePack is applied");
        BmMap map = blueMap.getMaps().get("world");
        check(map != null, "BlueMap loaded the test map");
        if (map == null)
        {
            return;
        }

        // ---- 3. What BlueMap reads from the world ----
        MCAWorld world = (MCAWorld) map.getWorld();
        check(world.getChunk(0, 0).getClass().getSimpleName().equals("CamoChunk"), "Chunk with framed blocks is read with camos (got " + world.getChunk(0, 0) + ")");
        check(!world.getChunk(-1, -1).getClass().getSimpleName().equals("CamoChunk"), "Chunk without framed blocks is left alone");
        for (Map.Entry<BlockPos, Entry> e : framedAt.entrySet())
        {
            BlockPos pos = e.getKey();
            Entry entry = e.getValue();
            var state = world.getChunk(pos.getX() >> 4, pos.getZ() >> 4).getBlockState(pos.getX(), pos.getY(), pos.getZ());
            if (!(state instanceof CamoBlockState framed))
            {
                fail(entry.block + " at " + pos.toShortString() + " isn't read as a framed block: " + state);
                continue;
            }
            if (pos.getZ() != 0)
            {
                continue;
            }
            FramedGeometry geometry = framed.geometry();
            String camos = camoName(framed.camo(0)) + (framed.camo(1) != null ? " + " + camoName(framed.camo(1)) : "");
            report(String.format("%-52s camo %-36s %s", entry.block, camos.isEmpty() ? "(bare)" : camos,
                    geometry == null ? "no shape" : geometry.quadCount() + " quads, " + (geometry.fullCube() ? "full" : "partial") + ", " + geometry.partCount() + " part(s)"));
            describeModel(pack, framed);
        }

        // ---- 4. Specific checks on the models BlueMap gets ----
        checkModels(pack, world);

        // ---- 5. Create: copycats, OBJ track models, curves, contraptions ----
        checkCreate(pack, world, map, connected);

        // ---- 6. Render, like BlueMap's command line version ----
        RenderManager renderManager = new RenderManager();
        MapUpdateTask update = new MapUpdateTask(map, true);
        report("Regions to render: " + update.getRegions());
        renderManager.scheduleRenderTask(update);
        long start = System.currentTimeMillis();
        renderManager.start(2);
        // awaitIdle() can return before a worker took the task
        while (renderManager.getScheduledRenderTaskCount() > 0 && System.currentTimeMillis() - start < 300_000)
        {
            Thread.sleep(200);
        }
        renderManager.stop();
        renderManager.awaitShutdown();
        map.save();
        report("Rendered in " + (System.currentTimeMillis() - start) + " ms");

        List<Path> tiles;
        try (Stream<Path> files = Files.walk(web.resolve("maps/world")))
        {
            tiles = files.filter(Files::isRegularFile).filter(f -> f.toString().contains("tiles")).toList();
        }
        check(!tiles.isEmpty(), "BlueMap wrote " + tiles.size() + " tile file(s): " + tiles.stream().map(t -> web.relativize(t).toString()).toList());
        report("Web app: " + web);
    }

    /** One line per model part: the textures (and tints) BlueMap draws the block with */
    private static void describeModel(ResourcePack pack, CamoBlockState state)
    {
        var resource = dev.mw.fbbluemap.bluemap.CamoModels.blockState(pack, state);
        List<Variant> variants = new ArrayList<>();
        resource.forEach(state, 0, 0, 0, variants::add);
        BlockProperties properties = pack.getBlockProperties(state);
        for (Variant variant : variants)
        {
            BlockModel model = variant.getModel().getResource(pack::getBlockModel);
            Map<String, String> sides = new LinkedHashMap<>();
            int faces = 0;
            if (model != null && model.getElements() != null)
            {
                for (Element element : model.getElements())
                {
                    for (Map.Entry<Direction, Face> face : element.getFaces().entrySet())
                    {
                        faces++;
                        var texture = face.getValue().getTexture().getTexturePath(model.getTextures()::get);
                        String name = (texture == null ? "?" : texture.getFormatted().replace("minecraft:block/", "")) + (face.getValue().getTintindex() >= 0 ? "*" : "");
                        sides.merge(face.getKey().name().toLowerCase(), name, (a, b) -> a.contains(b) ? a : a + "+" + b);
                    }
                }
            }
            report("    model " + variant.getModel().getFormatted() + ": " + faces + " faces " + sides +
                    " culling=" + properties.isCulling() + " occluding=" + properties.isOccluding());
        }
    }

    private static void checkModels(ResourcePack pack, MCAWorld world)
    {
        // Grass camo slope: grass top, tinted; tinted with the grass colour
        CamoBlockState slope = framedAt(world, 6, Y, 0);
        Map<String, String> slopeSides = sides(pack, slope, 0);
        check(slopeSides.getOrDefault("up", "").contains("grass_block_top*"), "Grass camo: top is grass_block_top, tinted (" + slopeSides + ")");
        check(paths(pack, slope).stream().anyMatch(p -> p.startsWith("fbbluemap:tint/minecraft/grass_block/")), "Grass camo is tinted like minecraft:grass_block");

        // Sideways log: its rings face east and west
        CamoBlockState log = framedAt(world, 16, Y, 0);
        Map<String, String> logSides = sides(pack, log, 0);
        check(logSides.getOrDefault("east", "").startsWith("oak_log_top") && logSides.getOrDefault("up", "").startsWith("oak_log"),
                "Log camo (axis=x): rings on east/west, bark on top (" + logSides + ")");

        // Slab: half height, doesn't hide its neighbours
        CamoBlockState slab = framedAt(world, 2, Y, 0);
        check(slab.geometry() != null && !slab.geometry().fullCube(), "Framed slab is a partial shape");
        check(!pack.getBlockProperties(slab).isCulling(), "Framed slab doesn't hide neighbouring faces");
        check(maxY(pack, slab) == 8, "Framed slab is 8 pixels high (got " + maxY(pack, slab) + ")");

        // Cube: hides neighbours like stone does
        CamoBlockState cube = framedAt(world, 0, Y, 0);
        check(pack.getBlockProperties(cube).isCulling() && pack.getBlockProperties(cube).isOccluding(), "Framed stone brick cube hides neighbouring faces");

        // Glass cube: see-through, hides faces between identical glass
        CamoBlockState glass = framedAt(world, 12, Y, 4);
        BlockProperties glassProperties = pack.getBlockProperties(glass);
        check(!glassProperties.isCulling() && glassProperties.getCullingIdentical(), "Framed glass cube: not culling, culls identical neighbours");

        // Double slab: two parts, two camos
        CamoBlockState doubleSlab = framedAt(world, 12, Y, 0);
        List<String> doubleSlabModels = paths(pack, doubleSlab);
        check(doubleSlabModels.size() == 2, "Framed double slab has a model per part (" + doubleSlabModels + ")");
        check(sides(pack, doubleSlab, 0).getOrDefault("down", "").startsWith("deepslate_tiles")
                        && sides(pack, doubleSlab, 1).getOrDefault("up", "").startsWith("gold_block"),
                "Framed double slab: deepslate tiles below, gold on top");

        // Bare slab: frame texture
        CamoBlockState bare = framedAt(world, 14, Y, 0);
        check(sides(pack, bare, 0).getOrDefault("up", "").startsWith("framedblocks:block/framed_block"), "Bare framed slab keeps the frame texture (" + sides(pack, bare, 0) + ")");

        // Torch: its own model, the stick (forge:white, which BlueMap doesn't have) in the frame texture when bare
        CamoBlockState torch = framedAt(world, 24, Y, 0);
        check(sides(pack, torch, 0).getOrDefault("north", "").contains("framedblocks:block/framed_block")
                        && sides(pack, torch, 0).getOrDefault("up", "").contains("torch"),
                "Bare framed torch: stick in the frame texture, flame kept (" + sides(pack, torch, 0) + ")");
        CamoBlockState camoTorch = framedAt(world, 24, Y, 2);
        check(sides(pack, camoTorch, 0).getOrDefault("north", "").contains("spruce_planks"), "Framed torch with camo: stick in the camo (" + sides(pack, camoTorch, 0) + ")");
        CamoBlockState plate = framedAt(world, 26, Y, 2);
        check(sides(pack, plate, 0).getOrDefault("up", "").contains("stone_bricks") && !sides(pack, plate, 0).toString().contains("?"),
                "Framed pressure plate with camo: no missing textures (" + sides(pack, plate, 0) + ")");
    }

    private static CamoBlockState framedAt(MCAWorld world, int x, int y, int z)
    {
        var state = world.getChunk(x >> 4, z >> 4).getBlockState(x, y, z);
        if (!(state instanceof CamoBlockState framed))
        {
            throw new IllegalStateException("No framed block at " + x + " " + y + " " + z + ": " + state);
        }
        return framed;
    }

    private static List<Variant> variants(ResourcePack pack, CamoBlockState state)
    {
        var resource = dev.mw.fbbluemap.bluemap.CamoModels.blockState(pack, state);
        List<Variant> variants = new ArrayList<>();
        resource.forEach(state, 0, 0, 0, variants::add);
        return variants;
    }

    private static List<String> paths(ResourcePack pack, CamoBlockState state)
    {
        return variants(pack, state).stream().map(v -> v.getModel().getFormatted()).toList();
    }

    private static Map<String, String> sides(ResourcePack pack, CamoBlockState state, int part)
    {
        Map<String, String> sides = new LinkedHashMap<>();
        List<Variant> variants = variants(pack, state);
        if (part >= variants.size())
        {
            return sides;
        }
        BlockModel model = variants.get(part).getModel().getResource(pack::getBlockModel);
        if (model == null || model.getElements() == null)
        {
            return sides;
        }
        for (Element element : model.getElements())
        {
            for (Map.Entry<Direction, Face> face : element.getFaces().entrySet())
            {
                var texture = face.getValue().getTexture().getTexturePath(model.getTextures()::get);
                String name = (texture == null ? "?" : texture.getFormatted().replace("minecraft:block/", "")) + (face.getValue().getTintindex() >= 0 ? "*" : "");
                sides.merge(face.getKey().name().toLowerCase(), name, (a, b) -> a.contains(b) ? a : a + "+" + b);
            }
        }
        return sides;
    }

    private static float maxY(ResourcePack pack, CamoBlockState state)
    {
        float max = 0;
        for (Variant variant : variants(pack, state))
        {
            BlockModel model = variant.getModel().getResource(pack::getBlockModel);
            if (model != null && model.getElements() != null)
            {
                for (Element element : model.getElements())
                {
                    max = Math.max(max, Math.max(element.getFrom().getY(), element.getTo().getY()));
                }
            }
        }
        return max;
    }

    private static String camoName(@Nullable de.bluecolored.bluemap.core.world.BlockState camo)
    {
        return camo == null ? "" : camo.toString().replace("[]", "");
    }

    // ---- World writing ----

    /**
     * The data generator loads no tags, and FramedBlocks allows some camos (glass, leaves...) through tags, so
     * it drops them there: then the camo is written by hand, in the format FramedBlocks wrote for the others
     */
    private static void keepCamo(CompoundTag saved, String key, @Nullable String camo, String block)
    {
        if (camo == null)
        {
            return;
        }
        CompoundTag expected = camoTag(camo);
        CompoundTag written = saved.getCompound(key);
        String expectedName = expected.contains("state") ? expected.getCompound("state").getString("Name") : expected.getCompound("fluid").getString("Name");
        String writtenName = written.contains("state") ? written.getCompound("state").getString("Name") : written.getCompound("fluid").getString("Name");
        if (!expectedName.equals(writtenName))
        {
            report("note: FramedBlocks dropped camo " + camo + " of " + block + " here (no tags in the data generator), written by hand");
            saved.put(key, expected);
        }
    }

    private static CompoundTag camoTag(String camo)
    {
        CompoundTag tag = new CompoundTag();
        if (camo.startsWith("fluid:"))
        {
            tag.putString("type", "framedblocks:fluid");
            tag.put("fluid", NbtUtils.writeFluidState(Fluids.WATER.defaultFluidState()));
        }
        else
        {
            tag.putString("type", "framedblocks:block");
            tag.put("state", NbtUtils.writeBlockState(parseState(camo)));
        }
        return tag;
    }

    private static BlockState parseState(String text)
    {
        int bracket = text.indexOf('[');
        String id = bracket < 0 ? text : text.substring(0, bracket);
        Block block = ForgeRegistries.BLOCKS.getValue(new ResourceLocation(id));
        if (block == null || block == Blocks.AIR)
        {
            throw new IllegalArgumentException("Unknown block " + id);
        }
        BlockState state = block.defaultBlockState();
        if (bracket >= 0)
        {
            for (String pair : text.substring(bracket + 1, text.length() - 1).split(","))
            {
                String[] kv = pair.split("=");
                Property<?> property = block.getStateDefinition().getProperty(kv[0]);
                if (property == null)
                {
                    throw new IllegalArgumentException(id + " has no property " + kv[0] + " (has " + block.getStateDefinition().getProperties() + ")");
                }
                state = with(state, property, kv[1]);
            }
        }
        return state;
    }

    private static <T extends Comparable<T>> BlockState with(BlockState state, Property<T> property, String value)
    {
        return state.setValue(property, property.getValue(value).orElseThrow(() -> new IllegalArgumentException(property + " has no value " + value)));
    }

    private static void writeWorld(Path folder, Map<BlockPos, BlockState> blocks, Map<BlockPos, CompoundTag> blockEntities) throws IOException
    {
        Path regionFolder = folder.resolve("region");
        Files.createDirectories(regionFolder);
        int dataVersion = SharedConstants.getCurrentVersion().getWorldVersion();

        CompoundTag levelData = new CompoundTag();
        levelData.putString("LevelName", "fbbluemap test");
        levelData.putInt("SpawnX", 16);
        levelData.putInt("SpawnY", Y);
        levelData.putInt("SpawnZ", 4);
        levelData.putInt("DataVersion", dataVersion);
        CompoundTag level = new CompoundTag();
        level.put("Data", levelData);
        NbtIo.writeCompressed(level, folder.resolve("level.dat").toFile());

        Codec<PalettedContainer<BlockState>> codec = PalettedContainer.codecRW(Block.BLOCK_STATE_REGISTRY, BlockState.CODEC,
                PalettedContainer.Strategy.SECTION_STATES, Blocks.AIR.defaultBlockState());

        // chunk -> section y -> states
        Map<ChunkPos, Map<Integer, PalettedContainer<BlockState>>> chunks = new HashMap<>();
        blocks.forEach((pos, state) -> chunks.computeIfAbsent(new ChunkPos(pos), c -> new HashMap<>())
                .computeIfAbsent(pos.getY() >> 4, y -> new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, Blocks.AIR.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES))
                .set(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15, state));

        byte[] fullSkyLight = new byte[2048];
        java.util.Arrays.fill(fullSkyLight, (byte) 0xFF);
        Map<Path, RegionFile> regions = new HashMap<>();
        try
        {
            for (Map.Entry<ChunkPos, Map<Integer, PalettedContainer<BlockState>>> chunk : chunks.entrySet())
            {
                ChunkPos pos = chunk.getKey();
                CompoundTag tag = new CompoundTag();
                tag.putInt("DataVersion", dataVersion);
                tag.putInt("xPos", pos.x);
                tag.putInt("yPos", -4);
                tag.putInt("zPos", pos.z);
                tag.putLong("LastUpdate", 0);
                tag.putLong("InhabitedTime", 0);
                tag.putString("Status", "full");
                tag.putBoolean("isLightOn", true);

                ListTag sections = new ListTag();
                for (int sectionY = -4; sectionY <= -2; sectionY++)
                {
                    CompoundTag section = new CompoundTag();
                    section.putByte("Y", (byte) sectionY);
                    PalettedContainer<BlockState> states = chunk.getValue().get(sectionY);
                    if (states == null)
                    {
                        states = new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, Blocks.AIR.defaultBlockState(), PalettedContainer.Strategy.SECTION_STATES);
                    }
                    Tag blockStates = codec.encodeStart(NbtOps.INSTANCE, states).getOrThrow(false, FBBlueMap.LOGGER::error);
                    Map<String, String> renames = RENAMED.get(pos);
                    if (renames != null && blockStates instanceof CompoundTag compound)
                    {
                        for (Tag entry : compound.getList("palette", Tag.TAG_COMPOUND))
                        {
                            CompoundTag state = (CompoundTag) entry;
                            String renamed = renames.get(state.getString("Name"));
                            if (renamed != null)
                            {
                                state.putString("Name", renamed);
                            }
                        }
                    }
                    section.put("block_states", blockStates);
                    CompoundTag biomes = new CompoundTag();
                    ListTag biomePalette = new ListTag();
                    biomePalette.add(StringTag.valueOf("minecraft:plains"));
                    biomes.put("palette", biomePalette);
                    section.put("biomes", biomes);
                    section.putByteArray("SkyLight", fullSkyLight);
                    sections.add(section);
                }
                tag.put("sections", sections);

                ListTag bes = new ListTag();
                blockEntities.forEach((bePos, be) ->
                {
                    if (new ChunkPos(bePos).equals(pos))
                    {
                        bes.add(be);
                    }
                });
                tag.put("block_entities", bes);

                Path regionPath = regionFolder.resolve("r." + pos.getRegionX() + "." + pos.getRegionZ() + ".mca");
                RegionFile region = regions.computeIfAbsent(regionPath, p ->
                {
                    try
                    {
                        return new RegionFile(p, regionFolder, false);
                    }
                    catch (IOException e)
                    {
                        throw new UncheckedIOException(e);
                    }
                });
                try (DataOutputStream out = region.getChunkDataOutputStream(pos))
                {
                    NbtIo.write(tag, out);
                }
            }
        }
        finally
        {
            for (RegionFile region : regions.values())
            {
                region.close();
            }
        }
    }

    /** The entity files: chunks of {DataVersion, Position: [x, z], Entities: [...]} */
    private static void writeEntities(Path folder, List<CompoundTag> entities) throws IOException
    {
        Files.createDirectories(folder);
        Map<ChunkPos, ListTag> chunks = new HashMap<>();
        for (CompoundTag entity : entities)
        {
            ListTag pos = entity.getList("Pos", Tag.TAG_DOUBLE);
            ChunkPos chunk = new ChunkPos(new BlockPos(Math.floor(pos.getDouble(0)), Math.floor(pos.getDouble(1)), Math.floor(pos.getDouble(2))));
            chunks.computeIfAbsent(chunk, c -> new ListTag()).add(entity);
        }
        Map<Path, RegionFile> regions = new HashMap<>();
        try
        {
            for (Map.Entry<ChunkPos, ListTag> chunk : chunks.entrySet())
            {
                ChunkPos pos = chunk.getKey();
                CompoundTag tag = new CompoundTag();
                tag.putInt("DataVersion", SharedConstants.getCurrentVersion().getWorldVersion());
                tag.putIntArray("Position", new int[] { pos.x, pos.z });
                tag.put("Entities", chunk.getValue());
                Path regionPath = folder.resolve("r." + pos.getRegionX() + "." + pos.getRegionZ() + ".mca");
                RegionFile region = regions.computeIfAbsent(regionPath, p ->
                {
                    try
                    {
                        return new RegionFile(p, folder, false);
                    }
                    catch (IOException e)
                    {
                        throw new UncheckedIOException(e);
                    }
                });
                try (DataOutputStream out = region.getChunkDataOutputStream(pos))
                {
                    NbtIo.write(tag, out);
                }
            }
        }
        finally
        {
            for (RegionFile region : regions.values())
            {
                region.close();
            }
        }
    }

    // ---- Create ----

    private static void checkCreate(ResourcePack pack, MCAWorld world, BmMap map, boolean connected) throws ReflectiveOperationException
    {
        // Copycats: shape of the copycat, looks of the material
        de.bluecolored.bluemap.core.world.BlockState panelState = stateAt(world, 0, Y, 12);
        check(panelState instanceof CamoBlockState panel && "minecraft:oak_planks".equals(camoName(panel.camo(0))),
                "Copycat panel is read with its material (" + panelState + ")");
        if (panelState instanceof CamoBlockState panel)
        {
            check(panel.geometry() != null && !panel.geometry().fullCube(), "Copycat panel has its thin shape (" + describe(panel) + ")");
            check(sides(pack, panel, 0).toString().contains("oak_planks"), "Copycat panel wears oak planks " + sides(pack, panel, 0));
            report("Copycat panel model: " + sides(pack, panel, 0) + ", " + describe(panel));
        }
        if (stateAt(world, 4, Y, 12) instanceof CamoBlockState step)
        {
            check(step.geometry() != null && maxY(pack, step) == 8 && sides(pack, step, 0).toString().contains("bricks"),
                    "Copycat step: half high, in bricks (" + sides(pack, step, 0) + ")");
        }
        else
        {
            fail("Copycat step isn't read with its material: " + stateAt(world, 4, Y, 12));
        }
        if (stateAt(world, 6, Y, 12) instanceof CamoBlockState empty)
        {
            check(sides(pack, empty, 0).toString().contains("copycat_base"), "Empty copycat panel shows the copycat base (" + sides(pack, empty, 0) + ")");
        }
        else
        {
            fail("Empty copycat panel isn't read: " + stateAt(world, 6, Y, 12));
        }
        if (connected)
        {
            for (int x = 8; x <= 14; x += 2)
            {
                if (stateAt(world, x, Y, 12) instanceof CamoBlockState copycat)
                {
                    report(String.format("%-40s camo %-30s %s %s", copycat.framed().getFormatted(), camoName(copycat.camo(0)), describe(copycat), sides(pack, copycat, 0)));
                    check(copycat.geometry() != null && !variants(pack, copycat).isEmpty(), "Create Connected " + copycat.framed().getFormatted() + " has a shape and model");
                }
                else
                {
                    fail("Create Connected copycat at x=" + x + " isn't read: " + stateAt(world, x, Y, 12));
                }
            }
            if (stateAt(world, 8, Y, 12) instanceof CamoBlockState grassSlab)
            {
                check(paths(pack, grassSlab).stream().anyMatch(p -> p.startsWith("fbbluemap:tint/minecraft/grass_block/")), "Grass copycat slab is tinted like grass");
            }
        }
        else
        {
            report("note: Create Connected isn't loaded, its copycats aren't tested");
        }

        // OBJ models (Create draws diagonal, sloped and crossing tracks and curve pieces from OBJ files)
        check(ObjModels.isObj(pack, "create:block/track/diag"), "create:block/track/diag is read as an OBJ model");
        Mesh diag = ObjModels.mesh(pack, "create:block/track/diag");
        check(diag != null && diag.triangleCount() == 92 && textureNames(diag).contains("create:block/standard_track"),
                "Diagonal track mesh: 46 quads in standard_track (" + (diag == null ? "none" : diag.triangleCount() + " triangles, " + textureNames(diag)) + ")");
        Mesh ascending = ObjModels.mesh(pack, "create:block/track/ascending");
        check(ascending != null && !textureNames(ascending).contains(ResourcePack.MISSING_TEXTURE.getFormatted()),
                "Sloped track mesh has its textures (" + (ascending == null ? "none" : textureNames(ascending)) + ")");
        Mesh oakDiag = ObjModels.mesh(pack, "railways:block/track/oak/diag");
        check(oakDiag != null && textureNames(oakDiag).contains("railways:block/track/oak/standard_track_oak"),
                "Steam 'n' Rails oak diagonal: Create's OBJ with oak textures (" + (oakDiag == null ? "none" : textureNames(oakDiag)) + ")");
        Mesh narrowTie = ObjModels.mesh(pack, "railways:block/track/oak_narrow/tie");
        check(narrowTie != null && ObjModels.isObj(pack, "railways:block/track/oak_narrow/tie"), "Steam 'n' Rails narrow gauge tie is an OBJ model");
        Mesh girder = ObjModels.mesh(pack, "create:block/metal_girder/segment_middle");
        check(girder != null && girder.triangleCount() > 0, "Girder piece (a JSON model) as triangles: " + (girder == null ? "none" : girder.triangleCount()));

        // Curves
        de.bluecolored.bluemap.core.world.BlockState curveStart = stateAt(world, CURVE_A.getX(), CURVE_A.getY(), CURVE_A.getZ());
        check(curveStart instanceof TrackState t && t.curves().size() == 1, "Track with a curve is read with it (" + curveStart.getClass().getSimpleName() + ")");
        de.bluecolored.bluemap.core.world.BlockState curveEnd = stateAt(world, CURVE_A.getX() + CURVE, CURVE_A.getY(), CURVE_A.getZ() + CURVE);
        check(!(curveEnd instanceof TrackState), "The curve's other track doesn't draw it again");
        if (curveStart instanceof TrackState t)
        {
            List<TrackCurve.Piece> pieces = t.curves().get(0).pieces(TrackCurve.STANDARD_GAUGE);
            report("Curve: " + pieces.size() + " pieces, model folder " + TrackCurves.modelFolder(pack, t));
            check(pieces.size() >= 2 * CURVE, "The curve is cut into pieces like Create does (" + pieces.size() + ")");
        }
        if (stateAt(world, OAK_A.getX(), OAK_A.getY(), OAK_A.getZ()) instanceof TrackState oak)
        {
            check("railways:block/track/oak".equals(TrackCurves.modelFolder(pack, oak)), "Steam 'n' Rails oak track: models from " + TrackCurves.modelFolder(pack, oak));
        }
        else
        {
            fail("Steam 'n' Rails oak track with a curve isn't read: " + stateAt(world, OAK_A.getX(), OAK_A.getY(), OAK_A.getZ()));
        }

        // Contraptions
        List<Contraption> contraptions = Contraptions.contraptions(world.getSaveFolder().resolve("entities"), 0, 0);
        check(contraptions.size() == 2, "Contraptions read from the entity file: " + contraptions.size());
        Contraption mill = contraptions.stream().filter(c -> c.axis() == 2).findFirst().orElse(null);
        check(mill != null && mill.blocks().size() == 18 && mill.angle() == WINDMILL_ANGLE, "Windmill: 18 blocks, turned " + WINDMILL_ANGLE + " degrees about z");
        if (mill != null)
        {
            check(mill.blocks().get(Contraption.key(0, 0, 0)) instanceof CamoBlockState c && "minecraft:gold_block".equals(camoName(c.camo(0))),
                    "Framed block on the windmill keeps its camo (" + mill.blocks().get(Contraption.key(0, 0, 0)) + ")");
            check(mill.blocks().get(Contraption.key(1, 1, 0)) instanceof CamoBlockState c && "minecraft:bricks".equals(camoName(c.camo(0))),
                    "Copycat on the windmill keeps its material");
        }

        // What BlueMap draws: one column (or a few) rendered on its own
        int track = textureId(map, "create:block/standard_track");
        Drawn plainDiag = draw(map, world, 50, 0, 50, 0);
        check(plainDiag.count(track) > 0, "Diagonal track is drawn (" + plainDiag.count(track) + " triangles in standard_track)");
        Drawn sloped = draw(map, world, 54, 0, 54, 0);
        check(sloped.count(track) > 0 && sloped.maxY(track) > Y + 0.9, "Sloped track is drawn, up to the next block (" + sloped.count(track) + " triangles, top " + sloped.maxY(track) + ")");
        Drawn straight = draw(map, world, 48, 0, 48, 0);
        Drawn curve = draw(map, world, CURVE_A.getX(), CURVE_A.getZ(), CURVE_A.getX(), CURVE_A.getZ());
        report("Track triangles: straight " + straight.count(track) + ", diagonal " + plainDiag.count(track) + ", curve start " + curve.count(track));
        check(curve.count(track) > straight.count(track) + 100, "The curve is drawn with its first track");
        check(curve.anyNear(track, CURVE_A.getX() + CURVE / 2.0 + 1.5, Y + 0.2, CURVE_A.getZ() + CURVE / 2.0 - 1.0, 1.5),
                "Curve pieces lie between its two tracks");
        Drawn girderCurve = draw(map, world, GIRDER_A.getX(), GIRDER_A.getZ(), GIRDER_A.getX(), GIRDER_A.getZ());
        check(girderCurve.size() > curve.size() + 100 && girderCurve.minY() < GIRDER_A.getY() - 0.5, "Curve on a girder: the girder is drawn below it (lowest point " + girderCurve.minY() + ")");
        int oakTexture = textureId(map, "railways:block/track/oak/standard_track_oak");
        Drawn oakCurve = draw(map, world, OAK_A.getX(), OAK_A.getZ(), OAK_A.getX(), OAK_A.getZ());
        check(oakCurve.count(oakTexture) > 100, "Steam 'n' Rails oak curve is drawn in oak (" + oakCurve.count(oakTexture) + " triangles)");
        Drawn narrowCurve = draw(map, world, NARROW_A.getX(), NARROW_A.getZ(), NARROW_A.getX(), NARROW_A.getZ());
        check(narrowCurve.size() > 100 && narrowCurve.width() < oakCurve.width(), "Narrow gauge curve is narrower (" + narrowCurve.width() + " < " + oakCurve.width() + ")");

        Drawn windmill = draw(map, world, WINDMILL.getX(), WINDMILL.getZ(), WINDMILL.getX(), WINDMILL.getZ());
        double angle = Math.toRadians(WINDMILL_ANGLE);
        double sailX = WINDMILL.getX() + 0.5 + 4 * Math.cos(angle), sailY = WINDMILL.getY() + 0.5 + 4 * Math.sin(angle);
        check(windmill.maxY() > WINDMILL.getY() + 4, "Windmill sails are drawn (top " + windmill.maxY() + ")");
        check(windmill.anyNear(-1, sailX, sailY, WINDMILL.getZ() + 0.5, 1.0) && !windmill.anyNear(-1, sailX, WINDMILL.getY() + 0.5 - 4 * Math.sin(angle), WINDMILL.getZ() + 0.5, 0.6),
                "Windmill is turned " + WINDMILL_ANGLE + " degrees the way Create turns it (a sail near " + String.format("%.2f %.2f", sailX, sailY) + ")");
        // Display board text
        de.bluecolored.bluemap.core.world.BlockState boardState = stateAt(world, BOARD.getX(), BOARD.getY(), BOARD.getZ());
        check(boardState instanceof DisplayState, "Display board controller is read with its text (" + boardState.getClass().getSimpleName() + ")");
        if (boardState instanceof DisplayState board)
        {
            List<String> texts = board.lines().stream().map(l -> l.sections().stream().map(DisplayState.Section::text).toList().toString()).toList();
            report("Display board lines: " + texts);
            check(board.lines().size() == 4 && board.lines().get(0).sections().get(0).text().equals("STACJA ŁÓDŹ  "),
                    "Display board text as the flaps show it: upper case, one character per flap");
            check(board.lines().get(1).glowing() && board.lines().get(1).color() == 0xB13937, "Second line: red, glowing");
            check(board.lines().get(2).sections().get(0).text().equals("12:45") && board.lines().get(2).sections().get(1).text().equals("KRAKÓW"),
                    "Third line: a single flap and a right aligned section");
        }
        FontGlyphs font = ((PackExtras) pack).fbbluemap$font();
        check(font != null && font.glyph('A') != null && font.glyph('Ł') != null && font.glyph(' ') == null && font.advance(' ') == 4,
                "Minecraft's font is read (" + (font == null ? "no font" : font.size() + " characters, A advances " + font.advance('A')) + ")");
        int[] fontPages = java.util.stream.IntStream.range(0, 0).toArray();
        if (font != null)
        {
            fontPages = java.util.stream.Stream.of('A', 'Ł', 'Ó', 'Ź').map(c -> font.glyph(c).texture().getFormatted()).distinct()
                    .mapToInt(t -> textureIdOrFail(map, t)).toArray();
            report("Font pages of A, Ł, Ó, Ź: " + java.util.stream.Stream.of('A', 'Ł', 'Ó', 'Ź').map(c -> font.glyph(c).texture().getFormatted()).toList());
        }
        check(fontPages.length >= 2 && java.util.Arrays.stream(fontPages).allMatch(id -> id > 0), "BlueMap has the font pages (" + java.util.Arrays.toString(fontPages) + ")");
        Drawn boardText = draw(map, world, BOARD.getX(), BOARD.getZ(), BOARD.getX(), BOARD.getZ());
        int letters = 0;
        for (int page : fontPages)
        {
            letters += boardText.count(page);
        }
        double[] bounds = boardText.bounds(fontPages);
        report("Display board text: " + letters / 2 + " letters, x " + fmt(bounds[0]) + ".." + fmt(bounds[3]) + ", y " + fmt(bounds[1]) + ".." + fmt(bounds[4])
                + ", z " + fmt(bounds[2]) + ".." + fmt(bounds[5]));
        check(letters >= 2 * 20, "Display board text is drawn (" + letters / 2 + " letters)");
        check(bounds[0] >= BOARD.getX() && bounds[3] <= BOARD.getX() + 3 && bounds[1] >= BOARD.getY() - 1 && bounds[4] <= BOARD.getY() + 1
                        && bounds[2] > BOARD.getZ() + 0.8 && bounds[5] < BOARD.getZ() + 0.9,
                "Display board text lies on the board's front, within its 3 x 2 blocks");

        int redWool = textureId(map, "minecraft:block/red_wool");
        Drawn platform = draw(map, world, (int) PLATFORM[0], (int) PLATFORM[2], (int) PLATFORM[0], (int) PLATFORM[2]);
        check(platform.count(redWool) > 0 && Math.abs(platform.minY(textureId(map, "minecraft:block/oak_planks")) - PLATFORM[1]) < 0.01,
                "Piston platform drawn where the piston left it (y " + PLATFORM[1] + "), framed slab in red wool on it");
    }

    private static String fmt(double value)
    {
        return String.format(java.util.Locale.ROOT, "%.3f", value);
    }

    private static de.bluecolored.bluemap.core.world.BlockState stateAt(MCAWorld world, int x, int y, int z)
    {
        return world.getChunk(x >> 4, z >> 4).getBlockState(x, y, z);
    }

    private static String describe(CamoBlockState state)
    {
        FramedGeometry geometry = state.geometry();
        return geometry == null ? "no shape" : geometry.quadCount() + " quads, " + (geometry.fullCube() ? "full" : "partial");
    }

    private static List<String> textureNames(Mesh mesh)
    {
        return java.util.Arrays.stream(mesh.textures()).map(t -> t == null ? "null" : t.getFormatted()).distinct().toList();
    }

    private static int textureIdOrFail(BmMap map, String texture)
    {
        try
        {
            return textureId(map, texture);
        }
        catch (ReflectiveOperationException e)
        {
            throw new IllegalStateException(e);
        }
    }

    private static int textureId(BmMap map, String texture) throws ReflectiveOperationException
    {
        var field = BmMap.class.getDeclaredField("textureGallery");
        field.setAccessible(true);
        return ((de.bluecolored.bluemap.core.map.TextureGallery) field.get(map)).get(new de.bluecolored.bluemap.core.resources.ResourcePath<>(texture));
    }

    /** Triangles BlueMap drew for some block columns: positions in world coordinates */
    private record Drawn(double[] positions, int[] materials, int size)
    {
        int count(int material)
        {
            int count = 0;
            for (int i = 0; i < size; i++)
            {
                count += materials[i] == material ? 1 : 0;
            }
            return count;
        }

        boolean anyNear(int material, double x, double y, double z, double distance)
        {
            for (int i = 0; i < size; i++)
            {
                if (material >= 0 && materials[i] != material)
                {
                    continue;
                }
                for (int c = 0; c < 3; c++)
                {
                    double dx = positions[i * 9 + c * 3] - x, dy = positions[i * 9 + c * 3 + 1] - y, dz = positions[i * 9 + c * 3 + 2] - z;
                    if (dx * dx + dy * dy + dz * dz < distance * distance)
                    {
                        return true;
                    }
                }
            }
            return false;
        }

        double maxY()
        {
            return maxY(-1);
        }

        double maxY(int material)
        {
            double max = Double.NEGATIVE_INFINITY;
            for (int i = 0; i < size; i++)
            {
                if (material < 0 || materials[i] == material)
                {
                    for (int c = 0; c < 3; c++)
                    {
                        max = Math.max(max, positions[i * 9 + c * 3 + 1]);
                    }
                }
            }
            return max;
        }

        double minY()
        {
            return minY(-1);
        }

        /** Lowest point above the ground */
        double minY(int material)
        {
            double min = Double.POSITIVE_INFINITY;
            for (int i = 0; i < size; i++)
            {
                if (material < 0 || materials[i] == material)
                {
                    for (int c = 0; c < 3; c++)
                    {
                        double y = positions[i * 9 + c * 3 + 1];
                        if (y > Y + 0.01 || material >= 0)
                        {
                            min = Math.min(min, y);
                        }
                    }
                }
            }
            return min;
        }

        /** {minX, minY, minZ, maxX, maxY, maxZ} of the triangles in these textures */
        double[] bounds(int... materialIds)
        {
            double[] b = { Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY, Double.POSITIVE_INFINITY,
                    Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY, Double.NEGATIVE_INFINITY };
            for (int i = 0; i < size; i++)
            {
                int material = materials[i];
                if (java.util.Arrays.stream(materialIds).noneMatch(m -> m == material))
                {
                    continue;
                }
                for (int c = 0; c < 3; c++)
                {
                    for (int a = 0; a < 3; a++)
                    {
                        double v = positions[i * 9 + c * 3 + a];
                        b[a] = Math.min(b[a], v);
                        b[a + 3] = Math.max(b[a + 3], v);
                    }
                }
            }
            return b;
        }

        /** How wide the drawing is across x and z, above the ground */
        double width()
        {
            double minX = Double.POSITIVE_INFINITY, maxX = Double.NEGATIVE_INFINITY;
            for (int i = 0; i < size * 3; i++)
            {
                if (positions[i * 3 + 1] > Y + 0.01)
                {
                    minX = Math.min(minX, positions[i * 3]);
                    maxX = Math.max(maxX, positions[i * 3]);
                }
            }
            return maxX - minX;
        }
    }

    /** Renders the columns minX..maxX, minZ..maxZ the way BlueMap renders a tile, into a model of their own */
    private static Drawn draw(BmMap map, MCAWorld world, int minX, int minZ, int maxX, int maxZ) throws ReflectiveOperationException
    {
        var rendererField = de.bluecolored.bluemap.core.map.hires.HiresModelManager.class.getDeclaredField("renderer");
        rendererField.setAccessible(true);
        var renderer = (de.bluecolored.bluemap.core.map.hires.HiresModelRenderer) rendererField.get(map.getHiresModelManager());
        var model = new de.bluecolored.bluemap.core.map.hires.HiresTileModel(1000);
        renderer.render(world, new com.flowpowered.math.vector.Vector3i(minX, Integer.MIN_VALUE, minZ),
                new com.flowpowered.math.vector.Vector3i(maxX, Integer.MAX_VALUE, maxZ), model);
        var positionField = model.getClass().getDeclaredField("position");
        var materialField = model.getClass().getDeclaredField("materialIndex");
        positionField.setAccessible(true);
        materialField.setAccessible(true);
        double[] positions = ((double[]) positionField.get(model)).clone();
        int size = model.size();
        for (int i = 0; i < size * 3; i++)
        {
            positions[i * 3] += minX;
            positions[i * 3 + 2] += minZ;
        }
        return new Drawn(positions, ((int[]) materialField.get(model)).clone(), size);
    }

    // ---- Helpers ----

    private static void check(boolean ok, String what)
    {
        if (ok)
        {
            REPORT.add("OK    " + what);
        }
        else
        {
            fail(what);
        }
    }

    private static void fail(String what)
    {
        failures++;
        REPORT.add("FAIL  " + what);
    }

    private static void report(String line)
    {
        REPORT.add("      " + line);
    }

    private static String slashes(Path path)
    {
        return path.toAbsolutePath().toString().replace('\\', '/');
    }

    private static void deleteRecursively(Path path) throws IOException
    {
        if (!Files.exists(path))
        {
            return;
        }
        try (Stream<Path> files = Files.walk(path))
        {
            for (Path file : files.sorted(Comparator.reverseOrder()).toList())
            {
                Files.delete(file);
            }
        }
    }

    /** What BlueMap needs to know about "the server": nothing is running, there are no players */
    private record TestServer(Path configFolder) implements ServerInterface
    {
        @Override
        public MinecraftVersion getMinecraftVersion()
        {
            return MinecraftVersion.of("1.19.2");
        }

        @Override
        public void registerListener(ServerEventListener listener) { }

        @Override
        public void unregisterAllListeners() { }

        @Override
        public Collection<ServerWorld> getLoadedWorlds()
        {
            return List.of();
        }

        @Override
        public Path getConfigFolder()
        {
            return configFolder;
        }

        @Override
        public Optional<Path> getModsFolder()
        {
            return Optional.empty();
        }

        @Override
        public Collection<Player> getOnlinePlayers()
        {
            return List.of();
        }

        @Override
        public Optional<Player> getPlayer(UUID uuid)
        {
            return Optional.empty();
        }
    }

    private SelfTest() { }
}
