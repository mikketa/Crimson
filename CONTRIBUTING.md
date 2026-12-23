# Contributing

## Getting started

Install [Blood 0.0.19](https://github.com/anomalyco/blood#get-started), then:

```sh
git clone https://github.com/mikketa/Crimson
cd Crimson/port
blood test
```

To draw a slice of a world, extract `data/minecraft` from your `26.3.jar`, then:

```sh
blood build minecraft.main -o crimson
./crimson slice path/to/data 42 slice.bmp
./crimson slice path/to/data 42 nether.bmp --dimension nether
```

To see the world from inside, extract `assets/minecraft` from the same jar too. A small software renderer draws it, without the game's shaders:

```sh
./crimson render path/to/assets path/to/data 42 view.bmp
```

To save a world that the game can open, in a new folder:

```sh
./crimson world path/to/data 42 path/to/saves/crimson
```

Add `--at X,Z` to put the middle of the world on another chunk than `0,0`.

To read a saved world and write it again as it was, or to finish its chunks up to 4 around `0,0`, whether Crimson or the game made it:

```sh
./crimson resave path/to/data path/to/saves/crimson
./crimson continue path/to/data path/to/saves/crimson 4 --at 0,0
```

Both refuse a world that is open or that another version saved. Keep a copy of a world you care about all the same.

Add `--bare` to any of these commands to keep only the terrain, without trees, ores or structures. The game then adds them itself when it opens the world.

To compare the port with the game:

```sh
MC_JAR=path/to/26.3.jar MC_LIBS=path/to/libraries MC_JAVA=path/to/jdk-25 ./tools/parity.sh
```

To compare many more whole worlds, with negative and huge seeds, other presets and places far away:

```sh
./tools/sweep.sh
./tools/sweep.sh 42 -7:amplified 99:large_biomes:3000,-500
```

Run it after a change to world generation, light or saves. It takes about 20 minutes. When it finds something new, add the smallest world that shows it to `parity.sh`.

> [!TIP]
> `MC_JAR` and `MC_LIBS` are in the `versions/26.3` and `libraries` folders of your Minecraft installation.
> Sounds are compared too when `MC_ASSETS` is the `assets` folder of that installation, and `MC_ASSETS_INDEX` the number of its index, 34 by default. No sound is played.

## Walking in the world

The [`window`](window/main.blood) package opens a window with SDL3. It is apart from `port`, whose tests and comparisons work without SDL3. You need SDL3, a graphics card with Vulkan, and `glslc` to compile the shaders. From the root of the repository, with `assets/minecraft` and the whole of `data/minecraft`, loot tables, predicates and tags included, extracted from your `26.3.jar`:

```sh
./window/tools/build.sh build
./build/crimson-window offline path/to/assets path/to/data build/shaders --seed 42
```

Chunks appear with their trees, plants, ores and structures. They are never made twice: going away and coming back shows the same world. `--bare` keeps only the terrain.

The left button breaks blocks, the right one places and uses them, the middle one takes the block in sight in hand. What you change stays when you come back, and is lost at the end without `--world`. `--items stone=64,iron_pickaxe,torch=16` fills the hotbar and `--creative` builds without using anything up. Items that break off go straight to the inventory, since dropped items aren't ported.

The keys are the game's defaults: `W` `A` `S` `D`, `Space`, left `Shift`, left `Ctrl`, `1` to `9` and the wheel for the hotbar, `F3` for details and `F11` for full screen. `Escape` frees the mouse. Run `./build/crimson-window` alone to see every option, such as `--dimension`, `--chunks`, `--time` or `--fly`.

`--world FOLDER` plays in a world of the game and saves it every five minutes, like the game, and when the window closes. If the folder doesn't exist or is empty, it creates a world there:

```sh
./build/crimson-window offline path/to/assets path/to/data build/shaders --world path/to/saves/crimson --seed 42
```

A world keeps its own seed, time, mode and player. `--time`, `--creative`, `--at` and `--look` replace them, and `--items` adds to the inventory. A world that is open elsewhere, damaged or of another version is refused and stays as it was. Try it on copies: keep a backup of a world you care about.

To draw one picture without opening a window:

```sh
./build/crimson-window offline path/to/assets path/to/data build/shaders --seed 42 --chunks 6 --shot view.bmp
```

`--do` plays before the picture, through the same mouse and keyboard events as the window. The first click only takes the mouse:

```sh
./build/crimson-window offline path/to/assets path/to/data build/shaders --items stone=5 --do "look 30,60; click left; click right; wait 5; tell" --shot view.bmp
```

To check that a changed world is drawn whole and comes back the same after a long trip:

```sh
./window/tools/check_play.sh build path/to/assets path/to/data
```

To check that a world that was closed, left behind or cut off by a crash opens as it was, here and in the game's own server:

```sh
MC_JAR=path/to/26.3.jar MC_LIBS=path/to/libraries MC_JAVA=path/to/jdk-25 ./window/tools/check_world.sh build path/to/assets path/to/data
```

To check that our shaders give the same pixels as the client's own:

```sh
./window/tools/compare_shaders.sh build path/to/assets path/to/data path/to/26.3.jar
```

> [!WARNING]
> `offline` plays without checking the Minecraft account. It is a local mode for developers and never opens a connection. Releases must be built with `./window/tools/build.sh FOLDER --published`, which makes the program refuse it. Signing in isn't ported yet, so a released build can't play. Never remove or bypass this refusal.

> [!CAUTION]
> Pictures drawn by Crimson contain Mojang's textures: don't commit them.

## What is ported

| Module | Ported | Missing |
|---|---|---|
| [`util/mth`](port/util/mth.blood) | Functions used so far | Everything else |
| [`levelgen/random`](port/levelgen/random.blood) | Legacy and Xoroshiro generators, positional factories, gaussians | Codecs |
| [`levelgen/synth`](port/levelgen/synth.blood) | Perlin, simplex, smeared and blended noise, noise stacks, normal noise, Nether variant, End islands | Codecs |
| [`levelgen/density`](port/levelgen/density.blood) | Every density function, sampled by point or by volume, with caches | Blending with old chunks |
| [`levelgen/density_json`](port/levelgen/density_json.blood) | Density functions and noises read from your copy of the game | Noises that aren't normalized |
| [`levelgen/aquifer`](port/levelgen/aquifer.blood) | Underground water and lava levels, barriers, fluid updates | |
| [`levelgen/generator`](port/levelgen/generator.blood) | Raw terrain of every noise preset | |
| [`levelgen/surface`](port/levelgen/surface.blood) | Surface rules, badlands pillars, icebergs, ore veins | |
| [`levelgen/carver`](port/levelgen/carver.blood) | Caves and canyons | |
| [`levelgen/terrain`](port/levelgen/terrain.blood) | Whole chunks of the three dimensions before features | |
| [`levelgen/decoration`](port/levelgen/decoration.blood) | Every feature and structure of the three dimensions, with their block entities | |
| [`levelgen/trees`](port/levelgen/trees.blood) | Every tree, fallen trees, huge mushrooms and huge fungi, as world generation grows them | Planted fungi |
| [`levelgen/neighbors`](port/levelgen/neighbors.blood) | Where each block can stay, and how it changes when a neighbor does | Note blocks, Nether portals |
| [`levelgen/structure`](port/levelgen/structure.blood) | Where structures start, their pieces and boxes, and the ground they reshape | |
| [`levelgen/structure_placer`](port/levelgen/structure_placer.blood) | Blocks, block entities and entities of every structure, in a new world on normal difficulty | Extra pumpkins on 31 October |
| [`levelgen/spawn`](port/levelgen/spawn.blood) | The animals of new chunks in the three dimensions, with their variants, babies, riders and equipment, on normal difficulty | |
| [`levelgen/structure_save`](port/levelgen/structure_save.blood) | Structure starts and references as chunks save them | |
| [`levelgen/jigsaw`](port/levelgen/jigsaw.blood) | Structures assembled from template pools | |
| [`world/biome`](port/world/biome.blood) | Biome maps of the three dimensions, temperatures | |
| [`world`](port/world/chunk.blood) | Block registry with states, light and fluid data, block tags, chunks, world generation heightmaps | |
| [`world/explorer`](port/world/explorer.blood) | Decoration around a moving player, the same whatever path they take; unused chunks stay packed in memory | |
| [`world/light`](port/world/light.blood) | Sky and block light of chunks, light after block changes, saved light, shapes that stop light | |
| [`world/shapes`](port/world/shapes.blood) | Outline and collision shapes of every block state, collisions, ray casts | Collisions with entities and the world border |
| [`world/player`](port/world/player.blood) | Movement of the local player: walking, jumping, sprinting, sneaking, swimming, climbing, creative flight, block effects | Elytra, vehicles, effects, enchantments |
| [`play`](port/play/play.blood) | A player who breaks, places and uses blocks: aim, speed and pauses of breaking, hotbar, picking a block, picking up and throwing items, and [the menu of the block that is clicked](port/play/opening.blood) | Drawing the menus, those of hoppers, dispensers and droppers |
| [`play/living`](port/play/living.blood) | Block changes with their flags, neighbor updates in order, heightmaps, light, waiting ticks of blocks and fluids | The weather cycle, spawning of creatures |
| [`play/growth`](port/play/growth.blood) | Random ticks: crops, trees, leaves, grass, ice, snow, copper, eggs, [fire and lava](port/play/fire.blood), [rain and frost](port/play/weather.blood) | The game's order of chunks, which changes from run to run |
| [`play/bodies`](port/play/bodies.blood) | Entities that aren't alive: movement, collisions, sections, order of ticks, [items, falling blocks, orbs, primed TNT](port/play/things.blood), [explosions](port/play/explosion.blood), [saving](port/play/body_save.blood) | Portals, tripwires, riding |
| [`play/tools`](port/play/tools.blood) | Axes, shovels, hoes, shears, flint and steel, fire charges, honeycombs, buckets, [bone meal](port/play/bone_meal.blood) | Shields that hold tools back, angry bees |
| [`play/placing`](port/play/placing.blood) | The state that each block takes from the face, the look and its neighbors, and where it can't go | Tripwire hooks |
| [`play/use`](port/play/use.blood) | Doors, trapdoors, gates, levers, buttons, note blocks, repeaters, candles, pots, buckets | See [below](#blocks-that-dont-react-yet) |
| [`play/reactions`](port/play/reactions.blood) | Plants and torches that come off, sand that starts to fall, flowing water and lava, rails, redstone wire, torches, repeaters, lamps, observers | See [below](#blocks-that-dont-react-yet) |
| [`play/pistons`](port/play/pistons.blood) | Pistons and sticky pistons: what they push or pull and in which order, moving blocks and their shapes, pushed entities, slime and honey, block events | Saving a block that moves |
| [`play/loot`](port/play/loot.blood) | Block loot, tools and their wear, experience | Enchantments, explosions, item components |
| [`mobs/creature`](port/mobs/creature.blood) | The tick of cows, pigs, sheep and chickens: [health, armor, blows, knockback, effects, death](port/mobs/life.blood), [loot](port/mobs/spoils.blood), [walking, swimming, falling, pushing](port/mobs/gait.blood), air, fire, frost, growing up | See [below](#what-creatures-dont-do-yet) |
| [`mobs/path`](port/mobs/path.blood) | Path finding of walkers, and [following a path](port/mobs/navigate.blood) with the controls that move, look, jump and turn the body | Swimmers, fliers, climbers |
| [`mobs/goals`](port/mobs/goals.blood) | Goals and their priorities: floating, panicking, breeding, following food, following parents, grazing, strolling, looking around; [breeding, wool and eggs](port/mobs/farm.blood) | Targets, attacks, creatures that use a brain |
| [`play/menus/item_stack`](port/play/menus/item_stack.blood) | Stacks with all their components, how they compare and stack, bundles, NBT | What most components do. They are kept as they were |
| [`play/menus/crafting`](port/play/menus/crafting.blood) | Every crafting, smelting, blasting, smoking, campfire and stonecutting recipe, with what is left in the grid | Brewing, the smithing table, extending a map |
| [`play/menus/menu`](port/play/menus/menu.blood) | Every kind of click in the menus of the player, the crafting table, chests, barrels, shulker boxes and furnaces | Drawing, the recipe book, statistics |
| [`play/menus/store`](port/play/menus/store.blood) | The player's inventory with armor, containers, furnaces tick by tick and their experience | The brewing stand |
| [`play/menus/enchanting`](port/play/menus/enchanting.blood) | Every enchantment's costs, items and rivals, and how the game picks them | What enchantments do |
| [`play/menus/treasure_map`](port/play/menus/treasure_map.blood) | Finding the nearest structure of a kind, and the map that leads there | Drawing the ground on a map |
| [`play/menus/chest_loot`](port/play/menus/chest_loot.blood) | Every loot table of chests, barrels, dispensers and pots, with the chest's seed, and where the stacks go | Tables of a data pack that use other functions, which are listed |
| [`play/menus/hopper`](port/play/menus/hopper.blood) | Hoppers between two containers, and items they pick up | |
| [`play/crates`](port/play/crates.blood) | Chests, barrels, shulker boxes, ender chests, furnaces, hoppers, dispensers and droppers in the world: NBT, loot, what falls out, [who looks inside](port/play/openers.blood), [hoppers and furnaces at each tick](port/play/conveying.blood) | Other blocks that hold items, minecarts and boats with a chest, the shape of an open shulker box, locks opened by a key |
| [`world/save`](port/world/save.blood) | NBT, palettes, region files, world folders | |
| [`world/resave`](port/world/resave.blood) | Reading a whole saved world and writing it back: every field is kept, known or not, a stop at any moment damages nothing, and `session.lock` keeps others out | Worlds of other versions |
| [`world/reopened`](port/world/reopened.blood) | Finishing the missing and unfinished chunks of a saved world, whatever their status | Flat worlds, worlds with their own biomes or terrain settings, chunks from older versions |
| [`world/visit`](port/world/visit.blood) | Playing in a saved world: its seed, time and structures, and the player's place, look, mode, inventory, armor, ender chest and bar | Adventure and spectator modes, which are kept but play like survival, health, hunger |
| [`world/leaving`](port/world/leaving.blood), [`world/lived`](port/world/lived.blood) | Writing chunks that were played in, with their light, heights, ticks and block entities | Entities that moved or were born while playing |
| [`world/waking`](port/world/waking.blood) | What a saved chunk does when it starts to live, in order, and doing it in [`play/living`](port/world/arrival.blood) | What block entities and entities do then |
| [`world/decorated_save`](port/world/decorated_save.blood) | Whole chunks as a server has them before their first tick: decoration, light, ticks, entities, structures, animals, and a border that the game continues | What the first tick changes |
| [`render/models`](port/render/models.blood) | Block states and models, baked for every state | Resource packs |
| [`render/atlas`](port/render/atlas.blood) | Block atlas with its mipmaps and animations, PNG reader | Other atlases |
| [`render/mesh`](port/render/mesh.blood) | Vertices of sections: hidden faces, smooth light, biome colors, fluids, translucent order | Other blend radii than the default |
| [`render/props`](port/render/props.blood) | Closed chests and still bells | Moving lids and bells, other block entities |
| [`render/marks`](port/render/marks.blood) | Lines around the block in sight, cracks of a block being broken | High contrast lines |
| [`render/mobs`](port/render/mobs.blood) | Animals and structure mobs as they appear, with their variants, babies, layers, shadows and light | Movement, name tags, glints |
| [`render/item_models`](port/render/item_models.blood) | Items in hands, frames and the hotbar | Glints, chests, shields, heads and banners as items |
| [`client/animation`](port/client/animation.blood) | Clocks of the animated textures | |
| [`client/camera`](port/client/camera.blood) | First-person camera, field of view, projection, view bobbing, mouse, tick timer | Third person, nausea, spyglass, hurt tilt |
| [`client/environment`](port/client/environment.blood) | Environment attributes of dimensions, biomes and timelines that the picture needs | Weather, other attributes |
| [`client/fog`](port/client/fog.blood) | Fog color and distances, light colors | Weather, night vision, blindness, darkness |
| [`client/sky`](port/client/sky.blood) | Sky, sunrise, sun, moon, stars, End sky | End flashes |
| [`client/clouds`](port/client/clouds.blood) | Fancy clouds: place, color, visible faces | Flat clouds |
| [`client/hud`](port/client/hud.blood) | Place of the crosshair and the hotbar, wheel, line of worn items | Hearts, experience, attack indicator, 3D crosshair of `F3` |
| [`client/hand`](port/client/hand.blood) | The arm, what both hands hold, their sway, and the gestures of breaking, placing and changing items | Items in use such as bows and food, maps, loaded crossbows, special items such as chests and shields, skins of accounts |
| [`client/gui/font`](port/client/gui/font.blood) | The fonts of the game with their Unicode characters, width, styles, shadows, line breaks | Languages written from right to left |
| [`client/gui/language`](port/client/gui/language.blood) | The words of the game in the languages of your copy | Languages written from right to left |
| [`client/gui/canvas`](port/client/gui/canvas.blood) | What a screen draws, as a list of rectangles, textures and texts: interface scale, nine-part sprites, clipping, tooltips | Items, drawing the list in the window |
| [`client/gui/widget`](port/client/gui/widget.blood) | Buttons, sliders, text fields, tabs and scrolling lists, driven by the mouse and the keyboard | Narration, input methods |
| [`client/gui/screens`](port/client/gui/screens.blood) | The options and their video, sound, control, mouse, key and language screens | Writing the options to disk, exclusive full screen modes, the other option screens |
| [`client/gui/pages`](port/client/gui/pages.blood) | Title, pause, list of worlds, creation of a world, loading, saving and death | Editing and recreating a world, game rules, data packs, flat world settings, multiplayer, Realms |
| [`client/sections`](port/client/sections.blood) | Which sections are visible, and their order | |
| [`client/sound`](port/client/sound/sound.blood) | All that a player hears, in one call per tick, from the assets that the launcher downloaded | Records, note blocks, bells, buckets and tools, creatures, menus, subtitles |
| [`client/sound/vorbis`](port/client/sound/vorbis.blood) | Ogg Vorbis, with the same samples as the JOrbis of the game | |
| [`client/sound/engine`](port/client/sound/engine.blood) | [`sounds.json`](port/client/sound/library.blood), weighted choices, volumes, pitches, distances, channels, delays, loops, fades | Sounds of resource packs |
| [`client/sound/music`](port/client/sound/music.blood) | Music and its delays, [what each biome sounds like](port/client/sound/places.blood), [loops, moods and water](port/client/sound/ambience.blood) | |
| [`client/sound/events`](port/client/sound/events.blood) | [Sounds of every block](port/client/sound/blocks.blood), doors, levers and other changes, [steps, falls, swimming](port/client/sound/steps.blood), [fire, lava, water, rain, plants](port/client/sound/nature.blood) | Creaking hearts, dripping dripstone |
| [`client/sound/mixer`](port/client/sound/mixer.blood) | Stereo mix like OpenAL Soft: direction, distance, pitch, fades. Files are read and decoded on other threads | HRTF, the exact curve of its limiter above full scale |
| [`window`](window/main.blood) | Window, keyboard, mouse, shaders of the terrain, the sky, the light, the clouds, the animated textures, chests, bells and mobs, breaking and placing blocks, the hands, crosshair and hotbar, saved worlds, offline mode for developers | Account, menus, sounds, particles, moving entities, other block entities |

## What creatures don't do yet

- Only cows, pigs, sheep and chickens live. Monsters, natural spawning and the survival of the player (health, hunger, death) aren't ported.
- The player is only a place that they look at and follow. Creatures and players don't push each other, and a click doesn't reach a creature: feeding and shearing are functions that nothing calls yet.
- Milking, saddles, riding, leashes, name tags, equipment, lightning and the golden dandelion that stops growth.
- Effects are speed, slowness, jump boost, regeneration, resistance, fire resistance, water breathing, poison, wither, absorption, levitation, slow falling, healing and harming. The game ticks the effects of one creature in an order that changes from run to run; the port keeps the order of the registry.
- Saving writes only the part that every entity shares, and creatures aren't read back.
- Sounds, particles and vibrations aren't emitted. What they draw from the random sources is.

## Blocks that don't react yet

When a player meets one of these, `World.gaps` receives its name and nothing else happens:

- **Machines:** comparators, dispensers, droppers, crafters, tripwires and their hooks, sculk sensors and shriekers, shelves, command and structure blocks.
- **Blocks that make creatures:** golems and the wither, creaking hearts, silverfish of infested blocks, bees, turtles and other eggs that hatch, dried ghasts.
- **Blocks that change alone:** potent sulfur, and the zombified piglins of Nether portals.
- **Right clicks:** menus, beds, signs, food, records, books, compost, berries, respawn anchors, dragon eggs, bundles of candles on cakes, the potion and dye uses of cauldrons.
- **Items:** tridents, snowballs, and an axe on a copper golem statue. What a removed container held is reported too.

These aren't ported either, and nothing reports them: buckets of fish, the weather cycle, and what falls on living things. Entities take their random numbers from their id, while the game takes them from the clock.

## Where the game differs from itself

For one seed, the game can give several answers. Crimson always gives the same one:

- **Biome ties:** the first point of a chunk can be as near to two biomes, and the game keeps the one its thread found last; Crimson answers like a thread that has searched nothing yet.
- **Crossing structures:** the game places two structures of one kind that share a chunk in the order of a hash set, which changes when it reads that chunk again, even from its own save; Crimson uses the order of a chunk that was never saved.

## What a reopened world changes

The game doesn't treat a chunk that it reads like one that it just made. Crimson does the same as the game:

- **Biomes beside a full chunk:** the surface of a new chunk ignores a biome that only its full neighbors have.
- **Ores beside a full chunk:** they are the only blocks of a new chunk that enter a full one, and its light and heightmaps don't notice.

## Rules

- **No comments in code.** Only a header at the top of the file, to explain the file. `port/tools/check_comments.py` enforces it.
- **No obvious explanations**, in headers, docs or pull requests.
- **No Mojang files**: no jars, assets or decompiled source.
- **Bit-exact results.** Every ported behavior gets matching lines in `port/parity/parity.blood` and `port/tools/Oracle.java`.

> [!CAUTION]
> Java integers wrap, Blood integers trap: use `@overflow(wrap)` where Java relies on it. Use `minecraft.mth.log` instead of `x.ln()`.

## License

Contributions are licensed under the [GNU AGPL, version 3 or later](LICENSE). Code taken from another project must be compatible with it and keep its copyright notice.

## AI

AI tools are allowed under the rules in [AGENTS.md](AGENTS.md).

## Commits

Commits follow [Conventional Commits 1.0.0](https://www.conventionalcommits.org/en/v1.0.0/), in English:

```
type(scope): description
```

| Type | Use |
|---|---|
| `feat` | New ported behavior or feature |
| `fix` | Bug or parity fix |
| `perf` | Performance |
| `refactor` | No behavior change |
| `test` | Tests and parity checks |
| `docs` | Documentation |
| `style` | Formatting |
| `build`, `ci`, `chore` | Tooling and maintenance |
| `revert` | Reverted commit |

Examples: `feat(levelgen): port density functions`, `fix(random)!: change the seed type`. `!` marks a breaking change.

> [!IMPORTANT]
> Enable the hook once per clone:
> ```sh
> git config core.hooksPath .githooks
> ```

## Before a pull request

```sh
./.claude/verify.sh
```

It must pass without skipping parity.
