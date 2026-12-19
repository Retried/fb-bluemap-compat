package dev.mw.fbbluemap;

import net.minecraftforge.common.ForgeConfigSpec;

/** config/fbbluemap-common.toml */
public final class Config
{
    public static final ForgeConfigSpec SPEC;
    public static final ForgeConfigSpec.BooleanValue RERENDER_AFTER_INSTALL;
    public static final ForgeConfigSpec.BooleanValue DRAW_CONTRAPTIONS;

    static
    {
        ForgeConfigSpec.Builder builder = new ForgeConfigSpec.Builder();
        RERENDER_AFTER_INSTALL = builder
                .comment(
                        "Render the regions with framed blocks, copycats, Create's tracks, contraptions and display boards again, once per map, the",
                        "first time BlueMap starts with this mod (and again when an update of the mod changes how they are drawn).",
                        "Without it, tiles BlueMap rendered before keep the old full cubes (and miss the rest) until something in",
                        "their region changes.",
                        "Done in the background: the region and entity files are searched, only the regions with such blocks are rendered.",
                        "To do it by hand: /fbbluemap rerender [map]")
                .define("rerenderAfterInstall", true);
        DRAW_CONTRAPTIONS = builder
                .comment(
                        "Draw Create's contraptions that stay in place (windmills and other bearings, pistons, pulleys, gantries)",
                        "on BlueMap, as far as they were turned or moved when their tile was rendered. Trains and minecart",
                        "contraptions are never drawn: they move on.")
                .define("drawContraptions", true);
        SPEC = builder.build();
    }

    static boolean rerenderAfterInstall()
    {
        try
        {
            return RERENDER_AFTER_INSTALL.get();
        }
        catch (IllegalStateException e)
        {
            // Config not loaded (yet)
            return true;
        }
    }

    public static boolean drawContraptions()
    {
        try
        {
            return DRAW_CONTRAPTIONS.get();
        }
        catch (IllegalStateException e)
        {
            return true;
        }
    }

    private Config() { }
}
