package dev.mw.fbbluemap.domum;

import de.bluecolored.bluemap.core.util.Key;
import de.bluecolored.bluemap.core.world.BlockState;
import dev.mw.fbbluemap.nbt.tag.CompoundTag;
import dev.mw.fbbluemap.nbt.tag.StringTag;
import dev.mw.fbbluemap.nbt.tag.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.block.Block;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.Nullable;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * A Domum Ornamentum block (shingles, timber frames, panels, pillars, doors, fences...) with the materials it was
 * made of in the Architect's Cutter. Its model has placeholder textures (a shingle roof is clay on oak planks), the
 * game draws the materials' textures in their place. Which material replaces which placeholder is in the block
 * entity:
 * <pre>
 * {id: "domum_ornamentum:materially_retexturable", x, y, z,
 *  textureData: {"minecraft:block/clay": "minecraft:bricks", "minecraft:block/oak_planks": "minecraft:spruce_planks"}}
 * </pre>
 * It keeps the block's id and properties and adds a marker property naming the materials, so that BlueMap's caches
 * tell differently made blocks apart.
 */
public final class MaterialBlockState extends BlockState
{
    public static final String BLOCK_ENTITY = "domum_ornamentum:materially_retexturable";
    private static final String NAMESPACE = "domum_ornamentum";
    private static final String MATERIALS_PROPERTY = "fbbluemap_materials";

    private final BlockState block;
    private final Map<String, BlockState> materials;
    private final String key;

    private MaterialBlockState(BlockState block, TreeMap<String, BlockState> materials, String names)
    {
        super(block.getId(), withMarker(block.getProperties(), names));
        this.block = block;
        this.materials = materials;
        this.key = block.getId().getFormatted() + new TreeMap<>(block.getProperties()) + "|" + names;
    }

    private static Map<String, String> withMarker(Map<String, String> properties, String names)
    {
        Map<String, String> result = new LinkedHashMap<>(properties);
        result.put(MATERIALS_PROPERTY, names);
        return result;
    }

    /** @return The block with its materials, or null if the block entity names none (or belongs to another block) */
    @Nullable
    public static MaterialBlockState read(BlockState block, CompoundTag blockEntity)
    {
        if (!block.getId().getNamespace().equals(NAMESPACE) || !blockEntity.containsKey("textureData"))
        {
            return null;
        }
        TreeMap<String, BlockState> materials = new TreeMap<>();
        TreeMap<String, String> names = new TreeMap<>();
        for (Map.Entry<String, Tag<?>> entry : blockEntity.getCompoundTag("textureData"))
        {
            if (entry.getValue() instanceof StringTag material && !material.getValue().isEmpty())
            {
                BlockState state = defaultState(material.getValue());
                if (!state.isAir())
                {
                    String placeholder = Key.parse(entry.getKey(), Key.MINECRAFT_NAMESPACE).getFormatted();
                    materials.put(placeholder, state);
                    names.put(placeholder, state.getId().getFormatted());
                }
            }
        }
        return materials.isEmpty() ? null : new MaterialBlockState(block, materials, names.toString());
    }

    /** Only the material's block is saved, the game shows its default state (an upright log) */
    private static BlockState defaultState(String name)
    {
        Key id = Key.parse(name, Key.MINECRAFT_NAMESPACE);
        ResourceLocation location = ResourceLocation.tryParse(name);
        if (location == null || !ForgeRegistries.BLOCKS.containsKey(location))
        {
            return new BlockState(id);
        }
        Block block = ForgeRegistries.BLOCKS.getValue(location);
        Map<String, String> properties = new LinkedHashMap<>();
        block.defaultBlockState().getValues().forEach((property, value) ->
                properties.put(property.getName().toLowerCase(Locale.ROOT), valueName(property, value)));
        return new BlockState(id, properties);
    }

    /** Minecraft's Property by its full name: BlueMap's BlockState has a class of that name too */
    @SuppressWarnings("unchecked")
    private static <T extends Comparable<T>> String valueName(net.minecraft.world.level.block.state.properties.Property<T> property, Comparable<?> value)
    {
        return property.getName((T) value).toLowerCase(Locale.ROOT);
    }

    /** The block state as it is in the world, without the marker */
    public BlockState block()
    {
        return block;
    }

    /** @return The material drawn in place of this texture of the block's model, or null if the texture stays */
    @Nullable
    public BlockState material(String texture)
    {
        return materials.get(texture);
    }

    /** Names this state with its materials: the cache key for its model */
    public String key()
    {
        return key;
    }

    @Override
    public boolean equals(Object obj)
    {
        return this == obj || (obj instanceof MaterialBlockState other && key.equals(other.key));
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
