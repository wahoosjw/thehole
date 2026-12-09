# The Hole Keeps Getting Bigger

A NeoForge mod for Minecraft 26.3. At the first dawn a hole opens near a player
and it grows wider and deeper every 10 seconds.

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

All `<id>` arguments tab-complete with the mod's own content. The worldgen
structure also works with vanilla commands: `/place structure thehole:example_structure`
and `/locate structure thehole:example_structure`.

Try the examples: `/thehole item thehole:example_item`, hold dirt and run
`/thehole recipe transform`, `/thehole structure thehole:structure`,
`/thehole advancement trigger example`.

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

`TheHoleGameTests.java` checks that the hole, the structures and all the example
content load and work. Add a test when you add content, and run
`./gradlew runGameTestServer`.

## Resources

- NeoForge docs: https://docs.neoforged.net/
- NeoForged Discord: https://discord.neoforged.net/
- The Mojang mapping names are covered by a license:
  https://github.com/NeoForged/NeoForm/blob/main/Mojang.md
