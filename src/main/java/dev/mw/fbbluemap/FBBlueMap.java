package dev.mw.fbbluemap;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.logging.LogUtils;
import de.bluecolored.bluemap.api.BlueMapAPI;
import dev.mw.fbbluemap.bluemap.BlockTints;
import dev.mw.fbbluemap.bluemap.PackExtras;
import dev.mw.fbbluemap.create.Contraptions;
import dev.mw.fbbluemap.create.TrackCurveColumns;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.config.ModConfig;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;

/**
 * Makes BlueMap draw FramedBlocks blocks in their real shape and in the camo they wear.
 * <p>
 * BlueMap reads the world from its save files and draws every block from its resource pack model. FramedBlocks
 * gives nearly all its blocks one plain cube model (the shape is made in code, in game), and keeps the camo in
 * the block entity, which BlueMap never reads. So every framed block ends up as a full wooden frame cube.
 * <p>
 * The mixins (package mixin) read the camos while BlueMap loads a chunk and hand BlueMap a model of the real
 * shape in the camo's textures. Through BlueMapAPI, regions with framed blocks are rendered again once after
 * installing, so the map doesn't keep the old cubes ({@link Rerender}).
 * <p>
 * The same way it draws what BlueMap misses of Create (package create): copycats like framed blocks, track models
 * made of OBJ files (package mesh), track curves, contraptions that stay in place and display board text.
 */
@Mod(FBBlueMap.MOD_ID)
public final class FBBlueMap
{
    public static final String MOD_ID = "fbbluemap";
    public static final Logger LOGGER = LogUtils.getLogger();

    public FBBlueMap()
    {
        ModLoadingContext.get().registerConfig(ModConfig.Type.COMMON, Config.SPEC);
        MinecraftForge.EVENT_BUS.addListener(this::registerCommands);

        // BlueMap makes its resource packs and renderers when it starts, after the mods are constructed
        PackExtras.register();
        BlockTints.register();
        Contraptions.register();
        TrackCurveColumns.register();

        BlueMapAPI.onEnable(Rerender::onEnable);
        BlueMapAPI.onDisable(Rerender::onDisable);
    }

    private void registerCommands(RegisterCommandsEvent event)
    {
        event.getDispatcher().register(Commands.literal(MOD_ID)
                .requires(source -> source.hasPermission(3))
                .then(Commands.literal("rerender")
                        .executes(context -> rerender(context, null))
                        .then(Commands.argument("map", StringArgumentType.word())
                                .executes(context -> rerender(context, StringArgumentType.getString(context, "map"))))));
    }

    private static int rerender(CommandContext<CommandSourceStack> context, @Nullable String mapId)
    {
        String result = Rerender.rerenderNow(mapId);
        context.getSource().sendSuccess(Component.literal(result), true);
        return 1;
    }
}
