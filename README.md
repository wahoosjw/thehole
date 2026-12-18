# The Hole Keeps Getting Bigger

A NeoForge mod for Minecraft 26.3. At the first dawn a hole opens near a player
and it grows wider and deeper about every 20 seconds, stopping at points in the story
until the players unlock them.

## Building and running

You need JDK 25. Gradle picks it up on its own even if your default Java is newer.

| Command (Windows: `.\gradlew.bat`) | What it does |
|---|---|
| `./gradlew runClient` | Launch Minecraft with the mod |
| `./gradlew runGameTestServer` | Run the in-game tests and print pass/fail |
| `./gradlew build` | Build the jar into `build/libs/` |
| `./gradlew runServer` | Start a dedicated server |

The client, the server and their worlds use the `run/` folder; the tests use
`run-gametest/`, so they always start from a clean world and never load
WorldEdit. Neither folder goes into git.

### WorldEdit

`runClient` installs [WorldEdit](https://enginehub.org/worldedit) for you, for
building structures: before the game starts it copies WorldEdit's NeoForge jar
into `run/mods/`, the same as installing it by hand. It never goes into the
mod's jar, and the tests don't load it. `runServer` shares `run/`, so it loads
WorldEdit too once the client has been run.

- To change the version, for a newer Minecraft, set `worldedit_version` in
  `gradle.properties`; the old jar is removed.
- To go without it, set `use_worldedit=false` there; the next `runClient`
  removes it. Other mods you put in `run/mods/` are left alone.
- If you installed WorldEdit by hand before, delete that jar from `run/mods/`,
  or the game refuses to start with two copies.

## Commands (op level 2)

| Command | What it does |
|---|---|
| `/makehole` | Open the hole at your position (Overworld only) |
| `/placeholetemplate` | Place the hole's structure template 25 blocks ahead |
| `/thehole` | List the content commands below |
| `/thehole item <id>` | Give yourself one of the mod's items (blocks too) |
| `/thehole block <id>` | Place one of the mod's blocks 2 blocks in front of you |
| `/thehole recipe unlock <id>` | Unlock a mod recipe in your recipe book |
| `/thehole recipe transform` | Run the held item through a `thehole:transform` recipe |
| `/thehole structure <template> [pos]` | Place a structure, big or small, 25 blocks ahead or at `pos` |
| `/thehole structure save <name> <from> <to> [skipAir]` | Save a box of any size as a big structure (see below) |
| `/thehole structure save <name> around <radius> [skipAir]` | The same, for a box reaching `radius` blocks from you |
| `/thehole advancement grant <id>` | Grant a mod advancement |
| `/thehole advancement trigger <event>` | Fire the `thehole:hole_event` advancement trigger |
| `/thehole status` | The hole's size, what it's doing, and what its next stage needs |
| `/thehole stage list` | Every stage, whether the hole has passed it, and any missing functions |
| `/thehole flag set <flag>` | Set a story flag (tab-completes the flags the stages use) |
| `/thehole flag clear <flag>` | Clear a story flag |
| `/thehole flag list` | List the story flags that are set |
| `/thehole effect open` / `resume` | Play one of the hole's rumbles (the hole must be open) |

All `<id>` arguments tab-complete with the mod's own content. The worldgen
structure also works with vanilla commands: `/place structure thehole:example_structure`
and `/locate structure thehole:example_structure`.

Try the examples: `/thehole item thehole:example_item`, `/thehole block thehole:example_ore`,
hold dirt and run `/thehole recipe transform`, `/thehole structure thehole:structure`,
`/thehole advancement trigger example`, and `/place feature thehole:example_ore` for
a vein of the ore where you stand.

## The hole: stages and story flags

The hole stops growing at **stages**, and carries on once the story moves on.
Each stage is a JSON file in `src/main/resources/data/thehole/hole_stage/`. The
example, `hole_stage/example.json`, stops the hole at radius 16 until the
`example` flag is set:

```json
{
  "radius": 16,
  "requires": ["example"],
  "hint": "Earn the example advancement: /thehole advancement trigger example",
  "on_stop": "thehole:story/example_stop",
  "on_resume": "thehole:story/example_resume"
}
```

| Field | Needed? | What it does |
|---|---|---|
| `radius` | yes | The hole stops when it reaches this radius |
| `requires` | no | Story flags that must all be set for the hole to carry on |
| `hint` | no | Shown by `/thehole status` while the hole waits here. Text, or a text component such as `{"translate": "..."}` |
| `on_stop` | no | A function to run when the hole stops here |
| `on_resume` | no | A function to run when the hole carries on, along with the rumble |
| `interval_ticks` | no | Once past this stage, the ticks between expansions (20 ticks = 1 second), in place of the config's |
| `resume_after_ticks` | no | Carry on after waiting this long, even if the flags aren't set |

A stage with no `requires` but a `resume_after_ticks` is a timed pause. A stage
with neither stops the hole for good, which makes it a maximum size. The file's
name is the stage's id: `hole_stage/example.json` is `thehole:example`.

Once the hole grows past a stage, it's passed for good: clearing a flag later
doesn't stop the hole again. If a stage's flags are all set before the hole
reaches it, the hole grows straight past without stopping, and its functions don't run.

**Functions** are text files of ordinary game commands, one per line, in
`data/thehole/function/`. The path gives the name: `function/story/example_stop.mcfunction`
is `thehole:story/example_stop`. A stage's functions run as the server, at the centre
of the hole's opening, so `~ ~ ~` is the hole and `@a[distance=..100]` is everyone near
it. For example:

```mcfunction
# Lines starting with # are comments.
tellraw @a {"text":"The ground goes quiet...","color":"gray","italic":true}
title @a title {"text":"Silence","color":"dark_red"}
playsound minecraft:ambient.cave ambient @a ~ ~ ~ 4 0.6
```

Run a function any time with `/function thehole:story/example_stop`, or try a
line on its own by typing it in chat with a `/` in front. After editing stage or
function files while the game is running, run `./gradlew processResources` in a
second terminal, then `/reload` in game. Restarting `runClient` works too. If a function has a mistake in it, the game skips the whole
file: the log says "Failed to load function", and `/thehole stage list` shows it
as a missing function.

When the hole stops and when it carries on, every player in the Overworld also
gets a `thehole:hole_event` with the event `hole_stopped` or `hole_resumed`, so
advancements can react to both.

**Story flags** are saved with the world. Set them with `/thehole flag set <flag>`,
from Java with `TheHole.get(level).setFlag("name")`, or from data: an advancement
reward or a stage's function can run `thehole flag set <flag>`. The example stage
works this way: earning the example advancement
(`/thehole advancement trigger example`) runs
`data/thehole/function/flags/example.mcfunction`, which sets `example`, and the
hole carries on past radius 16.

### Config

The technical settings are in `config/thehole-synced.toml` in the game folder
(`run/` when you use `runClient`), created with the defaults the first time a
world loads, and shared by every world. To give one world its own settings, copy
the file into that world's `syncedconfig/` folder. Edits apply while the game is
running, and servers send them to players as they join.

| Setting | Default | What it does |
|---|---|---|
| `expandIntervalTicks` | `200` | Ticks between expansions (20 ticks = 1 second), until a stage sets its own |
| `fullyDugRadius` | `128` | Radius up to which the whole hole is dug out |
| `stagesEnabled` | `true` | Turn off to make the hole ignore its stages and never stop |
| `collapseBuilds` | `true` | Turn off to make the hole eat player builds like terrain (see below) |

**Past `fullyDugRadius`** the hole keeps growing on the same schedule and looks the
same, but it stops loading chunks to dig them. It digs only the chunks that are
already loaded, and digs out every other chunk inside it as that chunk loads.
Chunks only reach players a chunk after they load, so a chunk is normally dug out
before anyone sees it. This keeps a huge hole from holding thousands of chunks
in memory; up to `fullyDugRadius` the whole hole stays loaded while it grows (about
200 chunks at 128, 800 at 256). Raising `fullyDugRadius` on a hole that is already
past it leaves anything that wasn't loaded at the time undug.

#### A world for building

The config applies to every world. To switch the hole off in one world, use the
game rule `thehole:hole_enabled`: on the Create World screen under More > Game
Rules ("The hole opens and grows"), or with `/gamerule thehole:hole_enabled false`.
With it off the hole never opens at dawn, and a hole that's already open stops
growing until it's turned back on. `/makehole` still opens one. Use it for any
world you build structures in, so the hole can't eat them.

## Player builds: support and collapse (prototype)

The hole eats terrain, including terrain-like blocks that players place, such as
dirt and cobblestone. Blocks in the `thehole:built` tag (planks, bricks, glass,
ladders, chests and so on) are treated differently:

- A connected group of built blocks inside the hole **stays while it's held up**:
  some block in the group touches solid ground outside the hole's radius (the
  walls, or the ground around the rim) or an unbreakable block such as bedrock.
- **The hole's floor doesn't count**, because the hole is about to eat it. Nothing
  stands on the floor, and nothing floats.
- A group that loses its support **collapses**. Within 96 blocks of a player, full
  blocks with air beneath them fall as falling blocks (up to 256 per check) and
  land as rubble, and the rest break with particles. Further away they're removed
  quietly. Nothing drops as items, though chests spill what's in them.

So a ledge or a cliffside base built into the wall holds until the hole's edge
reaches the rock it's built into, then comes down. The check runs after each
growth step finishes sweeping the hole, and when the hole first opens.

**What counts as built** is the tag file
`src/main/resources/data/thehole/tags/block/built.json`. Add or remove block ids
(`minecraft:oak_planks`) or tags (`#minecraft:planks`) there.

**Known limits of the prototype:**
- There's no limit on how far a build can reach from its support, so one block
  in the wall holds up any length of bridge. A reach limit is easy to add later.
- Groups bigger than 4,096 blocks are assumed to be held up, to keep the check
  cheap.
- Builds placed inside the hole while it's stopped at a stage aren't checked until
  it grows again.
- Anchors, which would hold builds up from inside the hole, aren't built yet.

## Rumbles: sounds, camera shake and particles

The hole rumbles when it opens and when it carries on after a stage
(`HoleEffects.java`). Each rumble is a sound, a camera shake and dust and
crumbling rock along the rim, all following one strength curve, so the shake and
the dust hit as the sound does. Players feel it more the closer they are to the
rim. The opening is felt within about 100 blocks of the rim; carrying on after a
stage is felt faintly everywhere in the Overworld, since it's a story beat. Try
them with `/thehole effect open` and `/thehole effect resume`.

- **Sounds** are the `thehole:hole.open` and `thehole:hole.resume` sound events
  (`content/ModSounds.java`), listed in `assets/thehole/sounds.json`, with two
  variants each in `assets/thehole/sounds/hole/`. The current ones are original
  placeholders made by `tools/sounds/make_rumbles.py` (Python with numpy, plus
  ffmpeg); tweak and rerun it, or replace the `.ogg` files with your own. Use mono
  `.ogg` files so they come from the hole's direction. If you change a sound's
  length, change its curve in `HoleEffects.Kind` to match: the resume's lurch is
  timed to land 1.8 s in.
- **Camera shake** is client-side (`client/ClientShake.java`). Each player can
  turn it down or off with `screenShake` in `config/thehole-client.toml`, or from
  the Config button in the mod list.
- **Particles** are vanilla ones (block crumbs, falling dust, dust plumes, smoke),
  so they need no assets. A custom particle would need a texture and a client-side
  provider.
- To add a rumble, add a `Kind` with its sound and curve and call
  `TheHole.startEffect(level, kind)` where it should happen.

## Content framework

Java code lives in `src/main/java/com/opvi/theholekeepsgettingbigger/`.
Data lives in `src/main/resources/data/thehole/` and client assets in
`src/main/resources/assets/thehole/`. Each kind of content has a dummy
example to copy and then replace.

### Items

1. Register it in `content/ModItems.java` (copy the `EXAMPLE_ITEM` line). Use a
   subclass like `content/ExampleItem.java` for custom behaviour, or `Item::new`
   for a plain item. Every item in `ModItems` shows up in the mod's creative tab.
2. Add `assets/thehole/items/<name>.json`, `models/item/<name>.json` and
   `textures/item/<name>.png` (16x16).
3. Add `item.thehole.<name>` to `assets/thehole/lang/en_us.json`.

### Blocks

A block needs more files than an item. The example, `example_ore`, has one of each:

| File | What it's for |
|---|---|
| `content/ModBlocks.java` | Registers the block (copy the `EXAMPLE_ORE` lines), and its item next to it so it can be held and placed. The item shows up in the creative tab with the other items |
| `assets/thehole/blockstates/<name>.json` | Which model the block uses |
| `assets/thehole/models/block/<name>.json` | The block's shape and textures. `minecraft:block/cube_all` uses one texture on every side |
| `assets/thehole/items/<name>.json` | The held item's model: usually just the block model |
| `assets/thehole/textures/block/<name>.png` | The texture, 16x16 |
| `assets/thehole/lang/en_us.json` | Its name, as `block.thehole.<name>` |
| `data/thehole/loot_table/blocks/<name>.json` | What it drops when broken. Without one it drops nothing |
| `data/minecraft/tags/block/mineable/pickaxe.json` | Makes a pickaxe mine it quickly (there are `axe`, `shovel` and `hoe` tags too) |
| `data/minecraft/tags/block/needs_stone_tool.json` | Needs a stone pickaxe or better to drop anything (`needs_iron_tool`, `needs_diamond_tool` for higher tiers). Goes with `requiresCorrectToolForDrops()` in the Java |

The example drops itself. To make it drop an item instead, like iron ore drops
raw iron, change the `name` in its loot table.


- **Normal crafting, smelting, etc.:** add a JSON file to `data/thehole/recipe/`.
  See `example_item.json` (shaped crafting). No Java needed.
- **Custom recipe type:** `content/TransformRecipe.java` and `content/ModRecipes.java`
  define `thehole:transform` (one item in, one item out). Recipes of that type go in
  `data/thehole/recipe/` too (see `example_transform.json`). Look them up in code with
  `server.getRecipeManager().getRecipeFor(ModRecipes.TRANSFORM.get(), input, level)`.
  For a recipe with different inputs, copy both classes and change the fields and codecs.

### Advancements

- Add JSON files to `data/thehole/advancement/`. `root.json` is the tab's root;
  give new ones `"parent": "thehole:root"` or another advancement.
- Vanilla triggers (`minecraft:inventory_changed`, etc.) work in JSON as-is.
- For events specific to the mod, use the `thehole:hole_event` trigger with an
  `"event"` name (see `example_advancement.json`), then fire it from Java:
  `ModTriggers.HOLE_EVENT.get().trigger(player, "your_event")`. To make a trigger
  with its own conditions, copy `content/HoleEventTrigger.java` and register it in
  `content/ModTriggers.java`.
- Titles and descriptions go in `en_us.json`.

### Structures

- **Templates** (`.nbt` from a structure block) go in `data/thehole/structure/`.
  The folder is `structure`, singular; `structures/` is silently ignored. Place one
  from code with `ModStructures.place(level, id, pos)`.
- **Natural generation** needs three files, all named after the structure:
  `worldgen/structure/`, `worldgen/template_pool/`, and `worldgen/structure_set/`
  (spacing and rarity), plus a biome tag under `tags/worldgen/biome/has_structure/`.
  The example spawns the cabin template about every 32 chunks in Overworld biomes.

#### Making and saving structures

Build in a separate creative world with the hole switched off (see "A world
for building" below). WorldEdit sees the mod's blocks by their ids, for example
`//set thehole:example_ore`.

**Up to 48 blocks on each side**, use a structure block (`/give @s structure_block`):
place it, set it to Save, type a name like `thehole:vault` and a size bigger
than you need, build inside the outline, and click Save. The file lands in the
world folder at `generated/thehole/structure/vault.nbt` (in `run/saves/<world>/`
when you use `runClient`; Singleplayer > Edit > Open World Folder finds it). Copy
it into `src/main/resources/data/thehole/structure/` to ship it.

**Bigger than that**, use `/thehole structure save`:

```
/thehole structure save thehole:antenna <corner> <corner>
/thehole structure save thehole:antenna around 80
```

- The box can be rough: it's trimmed to the blocks inside it, up to 1,024 blocks
  on each side. Every chunk in it must be loaded, so stand nearby.
- It's cut into pieces of up to 48 blocks, saved as ordinary templates
  (`antenna/0_0_0.nbt`, `antenna/1_0_0.nbt` and so on), plus `antenna.json`, which
  says where each piece goes. Any single piece can still be loaded and edited with
  a structure block.
- Add `skipAir` to leave air out, so placing it keeps whatever is already in the
  world where the air was. Without it, air overwrites the world, as with a
  structure block. Structure void blocks are never saved, so they always keep the
  world as it is.
- Saving again under the same name replaces it, and deletes any leftover pieces.
- To ship it, copy `antenna.json` **and** the `antenna` folder from the world's
  `generated/thehole/structure/` into `src/main/resources/data/thehole/structure/`.

`/thehole structure thehole:antenna` places it, and so does the same command in a
stage function. Pieces go in one chunk column at a time, about 10 ms of work per
tick, so a huge structure takes a few seconds rather than freezing the server; it
waits for any chunk that isn't loaded. From code, use `BigStructures.place`.
Limits for now: no rotating or mirroring, and a placement that's still going when
the server stops doesn't resume, so run it again.

### Ores and other world features

Ores, boulders, plants and other small things scattered through the world are
**features**. The example ore needs three files:

- `worldgen/feature/example_ore.json`: what to place. Here, veins of up to 9 ore
  blocks, replacing stone and deepslate.
- `worldgen/placed_feature/example_ore.json`: where and how often. Here, 8 tries
  per chunk, anywhere from the bottom of the world up to Y 64.
- `neoforge/biome_modifier/add_example_ore.json`: which biomes get it. Here, every
  Overworld biome (`#minecraft:is_overworld`), in the `underground_ores` step.

Worldgen only affects chunks generated after the change, so look in new terrain.
`/place feature thehole:example_ore` places one vein where you stand. In 26.3
features live in `worldgen/feature/`: older guides call the folder
`configured_feature`, which no longer works. Vanilla's own features are good
examples to copy: they're in the game's jar under `data/minecraft/worldgen/`.


### Tests

`TheHoleGameTests.java` checks that the hole (including its stages, story flags
and digging past the fully dug radius), the structures, the example block and
its ore generation, and all the other example content load and work. It also checks that every stage file loads and every
function a stage names exists, so a typo there fails the tests. Add a test when
you add content, and run `./gradlew runGameTestServer`. Its log is
`run-gametest/logs/latest.log`.

GitHub runs the build and all the tests on every push and pull request
(`.github/workflows/build.yml`). The result shows as a tick or a cross next to
each commit, and on pull requests. If it fails, open the run from the cross to
see which step failed; for failed tests, the server log is attached to the run
as `game-test-log`. Every run also attaches the built mod jar (`thehole-jar`,
kept for 14 days), so you can try a build without compiling it yourself.

## Resources

- NeoForge docs: https://docs.neoforged.net/
- NeoForged Discord: https://discord.neoforged.net/
- The Mojang mapping names are covered by a license:
  https://github.com/NeoForged/NeoForm/blob/main/Mojang.md
