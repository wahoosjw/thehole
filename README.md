# The Hole Keeps Getting Bigger

A NeoForge mod for Minecraft 26.3. At the first dawn a hole opens near a player
and it grows wider and deeper every 10 seconds, stopping at points in the story
until the players unlock them.

## Building and running

You need JDK 25. Gradle picks it up on its own even if your default Java is newer.

| Command (Windows: `.\gradlew.bat`) | What it does |
|---|---|
| `./gradlew runClient` | Launch Minecraft with the mod |
| `./gradlew runGameTestServer` | Run the in-game tests and print pass/fail |
| `./gradlew build` | Build the jar into `build/libs/` |
| `./gradlew runServer` | Start a dedicated server |

## Commands (op level 2)

| Command | What it does |
|---|---|
| `/makehole` | Open the hole at your position (Overworld only) |
| `/leveluphole` | Run the next level-up effect |
| `/placeholetemplate` | Place the hole's structure template 25 blocks ahead |
| `/thehole` | List the content commands below |
| `/thehole item <id>` | Give yourself one of the mod's items |
| `/thehole recipe unlock <id>` | Unlock a mod recipe in your recipe book |
| `/thehole recipe transform` | Run the held item through a `thehole:transform` recipe |
| `/thehole structure <template>` | Place a structure template 25 blocks ahead |
| `/thehole advancement grant <id>` | Grant a mod advancement |
| `/thehole advancement trigger <event>` | Fire the `thehole:hole_event` advancement trigger |
| `/thehole status` | The hole's size, what it's doing, and the flags its next stop needs |
| `/thehole flag set <flag>` | Set a story flag (tab-completes the flags the stops use) |
| `/thehole flag clear <flag>` | Clear a story flag |
| `/thehole flag list` | List the story flags that are set |
| `/thehole effect open` / `resume` | Play one of the hole's rumbles (the hole must be open) |

All `<id>` arguments tab-complete with the mod's own content. The worldgen
structure also works with vanilla commands: `/place structure thehole:example_structure`
and `/locate structure thehole:example_structure`.

Try the examples: `/thehole item thehole:example_item`, hold dirt and run
`/thehole recipe transform`, `/thehole structure thehole:structure`,
`/thehole advancement trigger example`.

## The hole: config, stops and story flags

The settings are in `config/thehole-synced.toml` in the game folder (`run/` when
you use `runClient`), created with the defaults the first time a world loads, and
shared by every world. To give one world its own settings, copy the file into
that world's `syncedconfig/` folder. Edits apply while the game is running, and
servers send them to players as they join.

| Setting | Default | What it does |
|---|---|---|
| `expandIntervalTicks` | `200` | Ticks between expansions (20 ticks = 1 second) |
| `stops` | `["16: example"]` | Sizes where the hole stops until story flags are set |
| `fullyDugRadius` | `128` | Radius up to which the whole hole is dug out |

**Stops.** Each entry is `"<radius>: <flag>, <flag>, ..."`. The hole grows to that
radius and waits there, not getting wider or deeper, until every listed flag is set.
For a permanent maximum size, list a flag that nothing sets. When it stops and
when it carries on, every player in the Overworld gets a `thehole:hole_event`
with the event `hole_stopped` or `hole_resumed`, so advancements can react to both.

**Story flags** are saved with the world. Set them with `/thehole flag set <flag>`,
from Java with `TheHole.get(level).setFlag("name")`, or from data: an advancement
reward can run a function containing `thehole flag set <flag>`. The default stop
works this way: earning the example advancement
(`/thehole advancement trigger example`) runs
`data/thehole/function/flags/example.mcfunction`, which sets `example`, and the
hole carries on past radius 16.

**Past `fullyDugRadius`** the hole keeps growing on the same schedule and looks the
same, but it stops loading chunks to dig them. It digs only the chunks that are
already loaded, and digs out every other chunk inside it as that chunk loads.
Chunks only reach players a chunk after they load, so a chunk is normally dug out
before anyone sees it. This keeps a huge hole from holding thousands of chunks
in memory; up to `fullyDugRadius` the whole hole stays loaded while it grows (about
200 chunks at 128, 800 at 256). Raising `fullyDugRadius` on a hole that is already
past it leaves anything that wasn't loaded at the time undug.

## Rumbles: sounds, camera shake and particles

The hole rumbles when it opens and when it carries on after a stop
(`HoleEffects.java`). Each rumble is a sound, a camera shake and dust and
crumbling rock along the rim, all following one strength curve, so the shake and
the dust hit as the sound does. Players feel it more the closer they are to the
rim. The opening is felt within about 100 blocks of the rim; carrying on after a
stop is felt faintly everywhere in the Overworld, since it's a story beat. Try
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

### Recipes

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

### Tests

`TheHoleGameTests.java` checks that the hole (including its stops, story flags
and digging past the fully dug radius), the structures and all the example
content load and work. Add a test when you add content, and run
`./gradlew runGameTestServer`.

## Resources

- NeoForge docs: https://docs.neoforged.net/
- NeoForged Discord: https://discord.neoforged.net/
- The Mojang mapping names are covered by a license:
  https://github.com/NeoForged/NeoForm/blob/main/Mojang.md
