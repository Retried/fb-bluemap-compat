package dev.mw.fbbluemap.bluemap;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import de.bluecolored.bluemap.core.map.hires.block.color.BlockColorCalculator;
import de.bluecolored.bluemap.core.map.hires.block.color.BlockColorCalculatorType;
import de.bluecolored.bluemap.core.util.Key;
import dev.mw.fbbluemap.FBBlueMap;

import java.awt.Color;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Set;

/**
 * The tints of other mods' leaves, vines and grasses. Their textures are gray, the game colours them in client code
 * BlueMap can't see. They're listed in {@code assets/fbbluemap/blockColors.json}, a file BlueMap itself reads from
 * every jar in the mods folder (a pack in {@code config/bluemap/packs} goes first, so it can change them).
 */
public final class BlockTints
{
    private static final String FILE = "/assets/fbbluemap/blockColors.json";

    /** Called once, before BlueMap loads its first resource pack */
    public static void register()
    {
        // Biomes O' Plenty's rainbow birch: the colour goes by the place, not by the biome
        BlockColorCalculator rainbowBirch = (block, state, target) ->
                target.set(rainbowBirch(block.getX(), block.getZ()), true);
        BlockColorCalculatorType.REGISTRY.register(
                new BlockColorCalculatorType.Impl(new Key("fbbluemap", "rainbow_birch"), pack -> rainbowBirch));
    }

    private static int rainbowBirch(int x, int z)
    {
        float hue = (x + (float) Math.sin((z + x) / 35F) * 35F) % 150F / 150F;
        return Color.HSBtoRGB(hue, 0.6F, 1F);
    }

    /** @return The ids of the blocks that get a tint from this mod */
    public static Set<String> blocks()
    {
        try (InputStream in = BlockTints.class.getResourceAsStream(FILE))
        {
            if (in == null)
            {
                throw new IOException(FILE + " is missing");
            }
            JsonObject tints = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            return Set.copyOf(tints.keySet());
        }
        catch (IOException | RuntimeException e)
        {
            FBBlueMap.LOGGER.warn("Couldn't read which blocks get a tint, regions with only those aren't rendered again", e);
            return Set.of();
        }
    }

    private BlockTints() { }
}
