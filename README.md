# FramedBlocks BlueMap Compat

Makes [BlueMap](https://bluemap.bluecolored.de/) draw [FramedBlocks](https://modrinth.com/mod/framedblocks) blocks
the way they look in game: in their real shape and in the camo they wear. Also draws what BlueMap misses of
[Create](https://modrinth.com/mod/create) and its add-ons: copycat blocks, diagonal, sloped and curved train tracks,
contraptions such as windmills and the text of display boards (see [Create](#create)).

Built for the [Valhelsia 5](https://www.curseforge.com/minecraft/modpacks/valhelsia-5) modpack (version 5.3.0)
with BlueMap added on the server:

- Minecraft 1.19.2, Forge 43.3+ (Valhelsia 5.3.0 ships 43.3.8)
- FramedBlocks 6.8.x (Valhelsia 5.3.0 ships 6.8.6)
- optional: Create 0.5.1 (Valhelsia 5.3.0 ships 0.5.1.f), with Steam 'n' Rails (1.5.3) and Create Connected (0.7.2)
- BlueMap **5.31** backported to Forge 1.19.2 ([Retried/BlueMap](https://github.com/Retried/BlueMap)). The 1.2.0
  version for BlueMap 3.13 is on the [`bluemap-3.13`](../../tree/bluemap-3.13) branch.

## The problem

BlueMap reads the world from the save files and draws every block with the model from its resource pack.
FramedBlocks gives almost all of its blocks one plain cube model (`framedblocks:block/framed_cube`) and makes
their real shape in code, in game. The camo is kept in the block entity, which BlueMap never reads. So on the map,
every framed block - slab, slope, stairs, panel, door, fence - is a full cube in the bare wooden frame texture.

## What the mod does

- **Shape**: every framed block is drawn in its real shape, taken from the block's outline on the server (every
  orientation and variant: slabs, panels, stairs, posts, walls, fences, doors, slopes and corners as FramedBlocks'
  stepped outline). Only the outer skin is drawn, faces between filled parts are left out.
- **Camo**: each side wears the texture of the camo's matching side (a log camo keeps bark on the sides and rings on
  the ends, also lying sideways; a grass camo has grass on top, the grass side and dirt below). Tinted camos get
  BlueMap's biome tint of the camo block (grass, leaves, water). Fluid camos are drawn with the fluid's texture.
- **Double blocks** (double slabs, double panels, divided blocks, double stairs...): each part in its own camo.
- **Bare** framed blocks keep the frame texture, in their real shape.
- **Framed blocks with a model of their own** (torches, levers, buttons, pressure plates, ladders...) keep that
  model; where it has a texture BlueMap can't find (`forge:white`, undefined texture variables, which FramedBlocks
  fills in game and BlueMap would draw as missing-texture purple), the camo (or the frame) is drawn instead.
- **Hidden faces and shading** like BlueMap does for normal blocks: a full framed cube hides its neighbours' faces
  (unless its camo is see-through), partial blocks never do, glass camos hide the faces between identical glass,
  ambient occlusion follows the shape.
- **Rendering again after installing**: BlueMap only renders a region again when its file changes, so tiles rendered
  before the mod keep the old cubes. On the first start with the mod, the region files of every BlueMap map are
  searched for framed blocks in the background and only those regions are put in BlueMap's render queue (through
  BlueMapAPI). Done once per map, remembered in `config/fbbluemap/rerendered.properties`.

Camo changes show up like any other block change: when the chunk is saved, BlueMap renders the region again.

## Create

What [BluemapCreateEntityAddon](https://github.com/Retried/BluemapCreateEntityAddon) does for BlueMap 5 and Create 6,
written anew for BlueMap 3.13 (now 5.31 on Forge 1.19.2) and Create 0.5.1 (that add-on has no licence, none of its code is used; the track
maths follows Create's own code, which is MIT licensed). Create doesn't have to be installed: without it these
parts simply find nothing to draw.

- **Copycats** (Create's copycat panel and step, Create Connected's copycat block, slab, stairs, beam, board, fence,
  wall, vertical step...): their block models are empty, so BlueMap draws nothing. They're drawn like framed blocks:
  in their real shape (from the block's outline), in their material. Like Create, each face shows the edges of the
  material's texture (a grass copycat slab has the grass edge on its sides). An empty copycat shows the copycat
  base.
- **OBJ models**: Create draws its diagonal, sloped and crossing tracks from OBJ files (`"loader": "forge:obj"`),
  which BlueMap reads as models without anything in them. The mod reads the OBJ files (from the same jars and folders
  BlueMap loads its resources from) and draws them. Other mods' OBJ block models go the same way, as do models that
  take another model's OBJ with their own textures (Steam 'n' Rails' wooden tracks).
- **Curved tracks**: Create draws track curves with a block entity renderer, BlueMap never sees them. The mod reads
  each curve from the track's block entity and draws it piece by piece like Create: ties, rails and (if it has one)
  the girder below, with the track's own models, so Steam 'n' Rails' tracks keep their wood and their gauge (narrow
  and wide). A curve is drawn with the track it starts from.
- **Contraptions** that stay in place - windmills and other bearings, pistons, pulleys, gantries - are entities, which
  BlueMap doesn't read: a windmill's sails were missing. The mod reads them from the world's entity files and draws
  their blocks (framed blocks and copycats on them in their camo), turned as far as they were when the tile was
  rendered. Trains and minecart contraptions are not drawn, they move on.
- **Snow! Real Magic**: snow on slabs, stairs, fences, fence gates and walls is a block of that mod, which keeps
  the covered block in its block entity and draws both; its own model is only the snow, so the slab under it was
  missing. The mod reads the covered block and draws it under the snow.
- **Display boards**: Create draws their text with a block entity renderer. The mod reads it from the board's block
  entity and draws it letter by letter in Minecraft's font, where Create puts the letters: one per flap, in capitals,
  right aligned and single flap sections as set up, in the line's dye colour, lit up when the line glows. Letters
  outside plain ASCII (Polish ones too) come from the font's other textures, as in the game. Flaps that turn in the
  game are shown stopped, at the text they turn to.

## Domum Ornamentum

The blocks of [Domum Ornamentum](https://www.curseforge.com/minecraft/mc-mods/domum-ornamentum) (MineColonies' roofs,
timber frames, panels, pillars, doors, fences...) are made of materials picked in the Architect's Cutter. Their models
only have placeholder textures, so every shingle roof was grey clay on the map. The mod reads the materials from the
block entity and draws the block's own model in their textures, like the game does. Domum Ornamentum doesn't have to
be installed.

## Other mods' leaves and grasses

Many mods' leaves, vines and grasses have a gray texture that the game colours in client code. BlueMap only knows
Minecraft's own (and Twilight Forest's), so willows, palms or sprouts of Biomes O' Plenty were gray on the map. The mod
brings the colours those mods use (by biome, or their fixed colour) for Biomes O' Plenty, Environmental, Atmospheric,
Autumnity, Upgrade Aquatic, Windswept, Woodworks, Quark, Immersive Weathering, Blue Skies, Ecologics, Valhelsia
Structures, Farmer's Respite and Botania. They're in `assets/fbbluemap/blockColors.json`; to add or change one, put a
resource pack with a `blockColors.json` of the same format into `config/bluemap/packs`. Needs
`scan-for-mod-resources: true` (see [Installing](#installing)).

## How it works

BlueMapAPI has markers, the web app and the render queue, but nothing to change how blocks are drawn. BlueMap 5's
core has some extension points; where they're missing, small mixins (no Minecraft code, so no remapping) do it:

- **BlueMapAPI**: `BlueMapAPI.onEnable` to see BlueMap start (and check the hooks are in place), `getMaps()` and
  `BlueMapWorld.getSaveFolder()` to find the region and entity files, `RenderManager.scheduleMapUpdateTask(map,
  regions, true)` to render the regions with framed blocks, copycats, tracks and contraptions again.
- **A resource pack extension** (`ResourcePack.Extension.REGISTRY`): when BlueMap loads its resources, the OBJ models
  and Minecraft's font are read (the font's textures are added to the pack in square pages, BlueMap cuts taller
  textures down); a framed block gets the block properties (culling, occlusion) of its camo on its own shape.
- **A render pass** (`RenderPassType.REGISTRY`): after a tile's blocks, the contraptions anchored in it are added.
- **Mixins into BlueMap 5.31's core**:
  - `MCAChunkLoader.load`: BlueMap 5 keeps only the id and position of block entities it doesn't know, so for a
    chunk that has framed blocks, copycats, tracks or display boards, its NBT is read once more (with a copy of
    Querz's NBT library) and those blocks become `CamoBlockState`s (the block state plus its camo); copycats get
    their material the same way, tracks their curves.
  - `BlockStateModelRenderer.renderModel`: for a framed block, BlueMap gets a model of the real shape in the camo's
    textures, made in memory from resource pack JSON with BlueMap's own model loader and cached per resource pack.
  - `BlockStateModelRenderer.render`: after a track is drawn, its curves are added; after a display board's
    controller, its text.
  - `ResourceModelRenderer.render` / `createElementFace`: an OBJ model is drawn from its OBJ instead of its (missing)
    elements; the tint is picked by the camo's block state.
  - Accessors for `Model` (culling, occluding), `ResourcePack.loadBlockProperties` and `ExtendedBlock`.

Because these hooks reach into BlueMap's internals, the mod declares BlueMap `[5.31,6)` as a dependency: with
another BlueMap version Forge stops at startup with a clear message instead of failing later.

## Installing

Server only, players don't need it. Download `fb-bluemap-compat-1.19.2-<version>.jar` from the
[latest release](https://github.com/Retried/fb-bluemap-compat/releases/latest) and the BlueMap backport from
[its latest release](https://github.com/Retried/BlueMap/releases/latest).

1. Put `fb-bluemap-compat-1.19.2-<version>.jar` into the server's `mods` folder (next to BlueMap and FramedBlocks).
2. BlueMap needs the mods' textures and models (FramedBlocks' frame, Create's tracks, Steam 'n' Rails' wood): keep
   `scan-for-mod-resources: true` in `config/bluemap/core.conf` (that's the default), BlueMap then reads them from
   the jars in `mods`.
3. Start the server. The log shows `Read ... OBJ model(s) for BlueMap` and
   `BlueMap 5.31 is running: framed blocks and copycats are drawn in their shape and camo, ...`, then per map how
   many regions were queued for rendering.

### Settings and command

`config/fbbluemap-common.toml`:

- `rerenderAfterInstall` (default `true`): render the regions with framed blocks, copycats, Create's tracks,
  contraptions, display boards and tinted plants again once per map after installing (and once more after an update of the mod that changes how they
  look). Set to `false` to leave the existing tiles alone (they update as their regions change).
- `drawContraptions` (default `true`): draw Create's contraptions that stay in place.

`/fbbluemap rerender [map]` (permission level 3): search the map (or all maps) again and queue the regions with such
blocks for rendering, whenever you want. A full re-render works too: `/bluemap force-update`.

## Limits

- Slopes and corners are drawn as FramedBlocks' own stepped outline (a slope is 4 steps), not as smooth slants:
  BlueMap models are made of boxes. From above they show the camo just like in game.
- A camo's texture is not turned on its side (a log camo lying along x shows its bark lines the same way as one
  standing up); which texture goes on which side is right.
- Shapes that depend on the block entity (the framed collapsible block) are drawn at their default shape.
- Only blocks of the `framedblocks` namespace are handled, not those of FramedBlocks add-ons.
- Copycats are assembled from their material's texture like Create does it, but not piece by piece from the
  material's model: a copycat of a block with a model of its own (bars, a lantern...) shows that block's textures on
  a plain shape. Create's special copycat bars aren't drawn as bars.
- A contraption is shown as it was when its tile was last rendered: BlueMap renders a tile again when its blocks
  change, not when a windmill turns. Contraptions and track curves only show in the 3D (hires) view, not in the
  flat far view.
- A long curve is drawn with the tile of the track it starts from; when the web app unloads that tile from far away,
  the curve goes with it.
- Display boards: only Minecraft's default font textures are used (`ascii`, `accented`, `nonlatin_european`); a
  character only the game's fallback unicode font has is left out. Italic, bold and obfuscated text are drawn plain.
- Not drawn: the curves of Steam 'n' Rails' monorail, trains and minecart contraptions.

## Building

Needs JDK 17 for the mod itself; ModDevGradle runs its own Minecraft setup tool on Java 21 (Gradle downloads one
if needed). The BlueMap backport isn't on any maven: build it from
[Retried/BlueMap](https://github.com/Retried/BlueMap) (or take the jar from [its latest release](https://github.com/Retried/BlueMap/releases/latest)) and point the build at its Forge jar:

```powershell
./gradlew.bat build -Pbluemap_jar=C:/path/to/bluemap-5.31-forge.jar
```

(or copy it to `libs/bluemap-forge.jar`, the default). FramedBlocks comes from the Modrinth maven; with
`-Pmodrinth_maven=<url>` another copy of it can be used. The jar ends up in `build/libs/`
(`fb-bluemap-compat-1.19.2-<version>.jar`).

The self test of version 1.2.0 (`runSelftest`) is not ported to BlueMap 5.31 yet; 2.0.0 was tested on a Forge
1.19.2 server with the BlueMap backport, FramedBlocks 6.8.6 and Create 0.5.1.f.

## License

MIT, see [LICENSE](LICENSE).
