package com.opvi.theholekeepsgettingbigger;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import com.opvi.theholekeepsgettingbigger.content.ModBlocks;
import com.opvi.theholekeepsgettingbigger.content.ModItems;
import com.opvi.theholekeepsgettingbigger.content.ModRecipes;
import com.opvi.theholekeepsgettingbigger.content.ModStructures;
import com.opvi.theholekeepsgettingbigger.content.ModTriggers;
import com.opvi.theholekeepsgettingbigger.content.TransformRecipe;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.FunctionGameTestInstance;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import com.opvi.theholekeepsgettingbigger.content.BigStructures;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.server.level.Ticket;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.TicketStorage;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.levelgen.GenerationStep;
import net.minecraft.world.level.levelgen.feature.Feature;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Function;

/**
 * In-game tests. Run them with {@code ./gradlew runGameTestServer}, or with {@code /test runall} in a dev client.
 * They only load when game tests are enabled, so they never run in normal play.
 */
@EventBusSubscriber(modid = TheHoleKeepsGettingBigger.MODID)
public class TheHoleGameTests {
    public static final DeferredRegister<Consumer<GameTestHelper>> TEST_FUNCTIONS =
        DeferredRegister.create(Registries.TEST_FUNCTION, TheHoleKeepsGettingBigger.MODID);

    private static final DeferredHolder<Consumer<GameTestHelper>, Consumer<GameTestHelper>> STRUCTURE_PLACES =
        TEST_FUNCTIONS.register("structure_places", () -> TheHoleGameTests::structurePlaces);
    private static final DeferredHolder<Consumer<GameTestHelper>, Consumer<GameTestHelper>> HOLE_OPENS_AND_GROWS =
        TEST_FUNCTIONS.register("hole_opens_and_grows", () -> withSettings(TheHoleGameTests::holeOpensAndGrows));
    private static final DeferredHolder<Consumer<GameTestHelper>, Consumer<GameTestHelper>> SHAFT_SWEEP_CLEARS =
        TEST_FUNCTIONS.register("shaft_sweep_clears", () -> withSettings(TheHoleGameTests::shaftSweepClears));
    private static final DeferredHolder<Consumer<GameTestHelper>, Consumer<GameTestHelper>> HOLE_TICK_CYCLE =
        TEST_FUNCTIONS.register("hole_tick_cycle", () -> withSettings(TheHoleGameTests::holeTickCycle));
    private static final DeferredHolder<Consumer<GameTestHelper>, Consumer<GameTestHelper>> CONTENT_LOADS =
        TEST_FUNCTIONS.register("content_loads", () -> TheHoleGameTests::contentLoads);
    private static final DeferredHolder<Consumer<GameTestHelper>, Consumer<GameTestHelper>> HOLE_EVENT_TRIGGER =
        TEST_FUNCTIONS.register("hole_event_trigger", () -> TheHoleGameTests::holeEventTrigger);
    private static final DeferredHolder<Consumer<GameTestHelper>, Consumer<GameTestHelper>> BLOCK_AND_ORE =
        TEST_FUNCTIONS.register("block_and_ore", () -> TheHoleGameTests::blockAndOre);
    private static final DeferredHolder<Consumer<GameTestHelper>, Consumer<GameTestHelper>> STAGE_PARSING =
        TEST_FUNCTIONS.register("stage_parsing", () -> withSettings(TheHoleGameTests::stageParsing));
    private static final DeferredHolder<Consumer<GameTestHelper>, Consumer<GameTestHelper>> SHIPPED_STAGES_VALID =
        TEST_FUNCTIONS.register("shipped_stages_valid", () -> TheHoleGameTests::shippedStagesValid);
    private static final DeferredHolder<Consumer<GameTestHelper>, Consumer<GameTestHelper>> STAGE_ACTIONS =
        TEST_FUNCTIONS.register("stage_actions", () -> withSettings(TheHoleGameTests::stageActions));
    private static final DeferredHolder<Consumer<GameTestHelper>, Consumer<GameTestHelper>> HOLE_STOPS_FOR_FLAGS =
        TEST_FUNCTIONS.register("hole_stops_for_flags", () -> withSettings(TheHoleGameTests::holeStopsForFlags));
    private static final DeferredHolder<Consumer<GameTestHelper>, Consumer<GameTestHelper>> DIG_LOADED_ONLY =
        TEST_FUNCTIONS.register("dig_loaded_only", () -> withSettings(TheHoleGameTests::digLoadedOnly));
    private static final DeferredHolder<Consumer<GameTestHelper>, Consumer<GameTestHelper>> CHUNK_LOAD_CATCH_UP =
        TEST_FUNCTIONS.register("chunk_load_catch_up", () -> TheHoleGameTests::chunkLoadCatchUp);
    private static final DeferredHolder<Consumer<GameTestHelper>, Consumer<GameTestHelper>> FLAG_COMMANDS =
        TEST_FUNCTIONS.register("flag_commands", () -> withSettings(TheHoleGameTests::flagCommands));
    private static final DeferredHolder<Consumer<GameTestHelper>, Consumer<GameTestHelper>> RUMBLES =
        TEST_FUNCTIONS.register("rumbles", () -> withSettings(TheHoleGameTests::rumbles));
    private static final DeferredHolder<Consumer<GameTestHelper>, Consumer<GameTestHelper>> CATCH_UP_DIGS =
        TEST_FUNCTIONS.register("catch_up_digs", () -> withSettings(TheHoleGameTests::catchUpDigs));
    private static final DeferredHolder<Consumer<GameTestHelper>, Consumer<GameTestHelper>> BIG_STRUCTURE_PIECES =
        TEST_FUNCTIONS.register("big_structure_pieces", () -> TheHoleGameTests::bigStructurePieces);
    private static final DeferredHolder<Consumer<GameTestHelper>, Consumer<GameTestHelper>> BIG_STRUCTURE_FAR =
        TEST_FUNCTIONS.register("big_structure_far", () -> TheHoleGameTests::bigStructureFar);
    private static final DeferredHolder<Consumer<GameTestHelper>, Consumer<GameTestHelper>> HOLE_GAME_RULE =
        TEST_FUNCTIONS.register("hole_game_rule", () -> withSettings(TheHoleGameTests::holeGameRule));
    private static final DeferredHolder<Consumer<GameTestHelper>, Consumer<GameTestHelper>> BUILT_BLOCKS_COLLAPSE =
        TEST_FUNCTIONS.register("built_blocks_collapse", () -> withSettings(TheHoleGameTests::builtBlocksCollapse));

    @SubscribeEvent
    public static void registerTests(RegisterGameTestsEvent event) {
        Holder<TestEnvironmentDefinition<?>> environment = event.registerEnvironment(id("default"));
        event.registerTest(id("structure_places"), new FunctionGameTestInstance(STRUCTURE_PLACES.key(), testData(environment)));
        event.registerTest(id("hole_opens_and_grows"), new FunctionGameTestInstance(HOLE_OPENS_AND_GROWS.key(), testData(environment)));
        event.registerTest(id("shaft_sweep_clears"), new FunctionGameTestInstance(SHAFT_SWEEP_CLEARS.key(), testData(environment)));
        event.registerTest(id("hole_tick_cycle"), new FunctionGameTestInstance(HOLE_TICK_CYCLE.key(), testData(environment)));
        event.registerTest(id("content_loads"), new FunctionGameTestInstance(CONTENT_LOADS.key(), testData(environment)));
        event.registerTest(id("hole_event_trigger"), new FunctionGameTestInstance(HOLE_EVENT_TRIGGER.key(), testData(environment)));
        event.registerTest(id("block_and_ore"), new FunctionGameTestInstance(BLOCK_AND_ORE.key(), testData(environment)));
        event.registerTest(id("stage_parsing"), new FunctionGameTestInstance(STAGE_PARSING.key(), testData(environment)));
        event.registerTest(id("shipped_stages_valid"), new FunctionGameTestInstance(SHIPPED_STAGES_VALID.key(), testData(environment)));
        event.registerTest(id("stage_actions"), new FunctionGameTestInstance(STAGE_ACTIONS.key(), testData(environment)));
        event.registerTest(id("hole_stops_for_flags"), new FunctionGameTestInstance(HOLE_STOPS_FOR_FLAGS.key(), testData(environment)));
        event.registerTest(id("dig_loaded_only"), new FunctionGameTestInstance(DIG_LOADED_ONLY.key(), testData(environment)));
        // Waits for a chunk to generate, which the test server doesn't slow down for: allow plenty of ticks.
        event.registerTest(id("chunk_load_catch_up"), new FunctionGameTestInstance(CHUNK_LOAD_CATCH_UP.key(), testData(environment, 6000)));
        event.registerTest(id("flag_commands"), new FunctionGameTestInstance(FLAG_COMMANDS.key(), testData(environment)));
        event.registerTest(id("rumbles"), new FunctionGameTestInstance(RUMBLES.key(), testData(environment)));
        event.registerTest(id("catch_up_digs"), new FunctionGameTestInstance(CATCH_UP_DIGS.key(), testData(environment)));
        event.registerTest(id("big_structure_pieces"), new FunctionGameTestInstance(BIG_STRUCTURE_PIECES.key(), testData(environment)));
        // Loads and generates far-off chunks: allow plenty of ticks.
        event.registerTest(id("big_structure_far"), new FunctionGameTestInstance(BIG_STRUCTURE_FAR.key(), testData(environment, 6000)));
        event.registerTest(id("hole_game_rule"), new FunctionGameTestInstance(HOLE_GAME_RULE.key(), testData(environment)));
        event.registerTest(id("built_blocks_collapse"), new FunctionGameTestInstance(BUILT_BLOCKS_COLLAPSE.key(), testData(environment)));
    }

    private static TestData<Holder<TestEnvironmentDefinition<?>>> testData(Holder<TestEnvironmentDefinition<?>> environment) {
        return testData(environment, 100);
    }

    private static TestData<Holder<TestEnvironmentDefinition<?>>> testData(Holder<TestEnvironmentDefinition<?>> environment, int maxTicks) {
        // An empty arena with plenty of padding: each test builds what it needs.
        return new TestData<>(environment, Level.OVERWORLD, Identifier.withDefaultNamespace("empty"),
            maxTicks, 0, true, Rotation.NONE, false, 1, 1, false, 24);
    }

    /** The settings the hole tests run with, whatever the world's config file says: no stops. */
    private static final int INTERVAL = 200;
    private static final HoleConfig.Settings TEST_SETTINGS = new HoleConfig.Settings(INTERVAL, 128, List.of());

    /**
     * Runs a test with {@link #TEST_SETTINGS} (or what the test sets) in place of the config file. Tests
     * run their whole body in one call, so the override never leaks into another test or the real hole.
     */
    private static Consumer<GameTestHelper> withSettings(Consumer<GameTestHelper> test) {
        return helper -> {
            HoleConfig.override = TEST_SETTINGS;
            try {
                test.accept(helper);
            } finally {
                HoleConfig.override = null;
            }
        };
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(TheHoleKeepsGettingBigger.MODID, path);
    }

    /** The mod's structure file is found and places all of its blocks. */
    private static void structurePlaces(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        StructureTemplate template = level.getStructureTemplateManager().get(ModStructures.CABIN).orElse(null);
        helper.assertTrue(template != null, ModStructures.CABIN + " was not found");
        helper.assertValueEqual(template.getSize(), new Vec3i(9, 12, 13), "template size");

        BlockPos origin = helper.absolutePos(new BlockPos(2, 1, 2));
        BlockPos corner = origin.offset(8, 11, 12);
        for (BlockPos pos : BlockPos.betweenClosed(origin, corner)) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        helper.assertTrue(ModStructures.place(level, ModStructures.CABIN, origin), "placeTemplate returned false");

        int placed = 0;
        for (BlockPos pos : BlockPos.betweenClosed(origin, corner)) {
            if (!level.getBlockState(pos).isAir()) placed++;
        }
        helper.assertValueEqual(placed, 262, "non-air blocks placed"); // 262 non-air blocks in structure.nbt
        helper.succeed();
    }

    /** The hole finds the ground, opens, expands by one step, saves and loads, and leaves bedrock alone. */
    private static void holeOpensAndGrows(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        // A fresh TheHole rather than the world's, so the test doesn't touch the real hole.
        TheHole hole = new TheHole();

        // Build a 19x19 block of stone with grass on top, a tuft of grass and a tree trunk standing on it,
        // and one bedrock block just below where the floor will be after the first expansion.
        BlockPos center = helper.absolutePos(new BlockPos(12, 10, 12));
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-9, -9, -9), center.offset(9, 0, 9))) {
            level.setBlock(pos, (pos.getY() == center.getY() ? Blocks.GRASS_BLOCK : Blocks.STONE).defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-9, 1, -9), center.offset(9, 12, 9))) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        level.setBlock(center.above(), Blocks.SHORT_GRASS.defaultBlockState(), Block.UPDATE_CLIENTS);
        BlockPos trunk = center.offset(2, 0, 0);
        for (int y = 1; y <= 4; y++) {
            level.setBlock(trunk.above(y), Blocks.OAK_LOG.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        BlockPos bedrock = center.offset(3, -6, 0);
        level.setBlock(bedrock, Blocks.BEDROCK.defaultBlockState(), Block.UPDATE_CLIENTS);

        // The ground is the grass block, not the plant above it, not the log, and not the dirt/stone below it.
        helper.assertValueEqual(TheHole.findSurfaceY(level, center.getX(), center.getZ()), center.getY(), "surface Y under short grass");
        helper.assertValueEqual(TheHole.findSurfaceY(level, trunk.getX(), trunk.getZ()), center.getY(), "surface Y under a tree trunk");

        hole.generateHoleAt(level, center);
        helper.assertTrue(hole.holeGenerated, "hole should be generated");
        assertAir(helper, center.above(), "the grass tuft");
        assertAir(helper, center, "the surface at the centre");
        assertAir(helper, center.below(TheHole.INITIAL_RADIUS), "the bottom of the initial pit");
        assertAir(helper, center.offset(TheHole.INITIAL_RADIUS, 0, 0), "the edge of the initial pit");
        assertAir(helper, trunk.above(4), "the tree trunk inside the hole");
        assertBlock(helper, center.below(TheHole.INITIAL_RADIUS + 1), Blocks.STONE, "below the initial pit");
        assertBlock(helper, center.offset(TheHole.INITIAL_RADIUS + 1, 0, 0), Blocks.GRASS_BLOCK, "outside the initial pit");

        hole.expandHole(level);
        helper.assertValueEqual(hole.holeRadiusX, TheHole.INITIAL_RADIUS + 1, "radius after one expansion");
        helper.assertValueEqual(hole.holeDepth, TheHole.INITIAL_RADIUS + 1, "depth after one expansion");
        helper.assertValueEqual(hole.scanPhase, TheHole.SCAN_FLOOR, "an expansion starts a scan");

        // With a small budget the scan takes many ticks. Save part-way through: the loaded copy must
        // carry on from the same place and end up with the same queue.
        int budget = TheHole.SCAN_CHECKS_PER_TICK;
        TheHole.SCAN_CHECKS_PER_TICK = 50;
        try {
            hole.scanStep(level);
            hole.scanStep(level);
            helper.assertValueEqual(hole.scanPhase, TheHole.SCAN_FLOOR, "the scan is still on the floor after two small steps");
            Tag midScan = TheHole.CODEC.encodeStart(NbtOps.INSTANCE, hole).getOrThrow();
            TheHole resumed = TheHole.CODEC.parse(NbtOps.INSTANCE, midScan).getOrThrow();
            helper.assertTrue(runScan(helper, hole) > 10, "a small budget spreads the scan over many ticks");
            runScan(helper, resumed);
            helper.assertValueEqual(List.copyOf(resumed.blocksToRemove), List.copyOf(hole.blocksToRemove),
                "a scan resumed from a save queues the same blocks");
        } finally {
            TheHole.SCAN_CHECKS_PER_TICK = budget;
        }
        helper.assertFalse(hole.blocksToRemove.isEmpty(), "expansion should queue blocks");
        helper.assertFalse(hole.blocksToRemove.contains(bedrock), "bedrock should never be queued");

        // The saved form loads back to the same hole.
        Tag saved = TheHole.CODEC.encodeStart(NbtOps.INSTANCE, hole).getOrThrow();
        TheHole loaded = TheHole.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
        helper.assertValueEqual(loaded.holeRadiusX, hole.holeRadiusX, "loaded radius");
        helper.assertValueEqual(loaded.center(), hole.center(), "loaded centre");
        helper.assertValueEqual(loaded.blocksPerTick, hole.blocksPerTick, "loaded blocksPerTick");
        helper.assertValueEqual(hole.sweepCursor, 0, "an expansion schedules a shaft sweep");
        helper.assertValueEqual(loaded.sweepCursor, hole.sweepCursor, "loaded sweepCursor");
        CompoundTag oldSave = new CompoundTag();
        oldSave.putBoolean("needsShaftClear", true);
        helper.assertValueEqual(TheHole.CODEC.parse(NbtOps.INSTANCE, oldSave).getOrThrow().sweepCursor, 0,
            "a save from before the gradual sweep still runs its pending sweep");
        helper.assertValueEqual(java.util.List.copyOf(loaded.blocksToRemove), java.util.List.copyOf(hole.blocksToRemove), "loaded queue (in order)");

        int ticks = 0;
        while (!hole.blocksToRemove.isEmpty()) {
            hole.removeQueuedBlocks(level);
            ticks++;
        }
        helper.assertTrue(ticks <= INTERVAL, "queue should drain within one interval, took " + ticks + " ticks");
        assertAir(helper, center.offset(TheHole.INITIAL_RADIUS + 1, 0, 0), "the new ring");
        assertAir(helper, center.below(TheHole.INITIAL_RADIUS + 1), "the new floor");
        assertBlock(helper, bedrock, Blocks.BEDROCK, "bedrock inside the hole");
        assertBlock(helper, center.offset(TheHole.INITIAL_RADIUS + 2, 0, 0), Blocks.GRASS_BLOCK, "outside the expanded hole");
        assertBlock(helper, center.below(TheHole.INITIAL_RADIUS + 2), Blocks.STONE, "below the expanded hole");
        helper.succeed();
    }

    /**
     * The shaft sweep removes blocks that end up inside the hole (above the surface and down in the pit),
     * while leaving bedrock and everything outside the hole alone.
     */
    private static void shaftSweepClears(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        TheHole hole = new TheHole();
        BlockPos center = helper.absolutePos(new BlockPos(12, 10, 12));
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-8, -8, -8), center.offset(8, 0, 8))) {
            level.setBlock(pos, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-8, 1, -8), center.offset(8, 40, 8))) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        hole.generateHoleAt(level, center);

        // Things that land in the hole after it was dug, plus bedrock and a block just outside it.
        List<BlockPos> strays = List.of(center.below(2), center.offset(-3, -4, 2), center.above(3), center.offset(4, 30, -1));
        for (BlockPos pos : strays) {
            level.setBlock(pos, Blocks.SAND.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        BlockPos bedrock = center.offset(1, -3, 0);
        level.setBlock(bedrock, Blocks.BEDROCK.defaultBlockState(), Block.UPDATE_CLIENTS);
        BlockPos outside = center.offset(TheHole.INITIAL_RADIUS + 2, 5, 0);
        level.setBlock(outside, Blocks.COBBLESTONE.defaultBlockState(), Block.UPDATE_CLIENTS);

        hole.sweepCursor = 0;
        int ticks = 0;
        while (hole.sweepCursor >= 0 && ticks < 1000) {
            hole.sweepStep(level);
            ticks++;
        }
        helper.assertValueEqual(hole.sweepCursor, -1, "the sweep finishes");
        for (BlockPos pos : strays) {
            assertAir(helper, pos, "a stray block inside the hole");
        }
        assertBlock(helper, bedrock, Blocks.BEDROCK, "bedrock inside the hole");
        assertBlock(helper, outside, Blocks.COBBLESTONE, "a block outside the hole");
        assertBlock(helper, center.below(TheHole.INITIAL_RADIUS + 1), Blocks.STONE, "below the floor");
        helper.succeed();
    }

    /**
     * Driven only by its tick, the hole goes through two full cycles (wait, expand, scan, remove,
     * sweep), never scans and removes at the same time, and ends up dug out to its new size.
     */
    private static void holeTickCycle(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        TheHole hole = new TheHole();
        BlockPos center = helper.absolutePos(new BlockPos(12, 10, 12));
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-10, -10, -10), center.offset(10, 0, 10))) {
            level.setBlock(pos, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-10, 1, -10), center.offset(10, 12, 10))) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        hole.generateHoleAt(level, center);

        int target = TheHole.INITIAL_RADIUS + 2;
        int ticks = 0;
        while (!(hole.holeRadiusX == target && hole.scanPhase == TheHole.SCAN_NONE
                && hole.blocksToRemove.isEmpty() && hole.sweepCursor < 0)) {
            helper.assertTrue(ticks++ < 5 * INTERVAL, "two expansions should finish within "
                + 5 * INTERVAL + " ticks; radius is " + hole.holeRadiusX);
            boolean scanning = hole.scanPhase != TheHole.SCAN_NONE;
            int queued = hole.blocksToRemove.size();
            hole.tick(level);
            helper.assertFalse(scanning && hole.blocksToRemove.size() < queued, "blocks were removed while the scan was still running");
        }
        helper.assertTrue(ticks > 2 * INTERVAL, "each expansion should wait its interval, but two took " + ticks + " ticks");
        assertAir(helper, center.offset(target, 0, 0), "the edge after two expansions");
        assertAir(helper, center.below(target), "the floor after two expansions");
        assertBlock(helper, center.offset(target + 1, 0, 0), Blocks.STONE, "just outside the hole");
        assertBlock(helper, center.below(target + 1), Blocks.STONE, "just below the floor");
        helper.succeed();
    }

    /** Every example item, recipe, advancement and worldgen structure loads, and the transform recipe works. */
    private static void contentLoads(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();

        helper.assertTrue(BuiltInRegistries.ITEM.containsKey(id("example_item")), "item thehole:example_item is registered");

        RecipeManager recipes = server.getRecipeManager();
        for (String recipe : List.of("example_item", "example_transform")) {
            helper.assertTrue(recipes.byKey(ResourceKey.create(Registries.RECIPE, id(recipe))).isPresent(), "recipe thehole:" + recipe + " loaded");
        }
        SingleRecipeInput dirt = new SingleRecipeInput(new ItemStack(Items.DIRT));
        Optional<RecipeHolder<TransformRecipe>> transform = recipes.getRecipeFor(ModRecipes.TRANSFORM.get(), dirt, level);
        helper.assertTrue(transform.isPresent(), "dirt has a thehole:transform recipe");
        helper.assertTrue(transform.get().value().assemble(dirt).is(ModItems.EXAMPLE_ITEM.get()), "dirt transforms into example_item");
        helper.assertTrue(recipes.getRecipeFor(ModRecipes.TRANSFORM.get(), new SingleRecipeInput(new ItemStack(Items.STONE)), level).isEmpty(),
            "stone has no thehole:transform recipe");

        for (String advancement : List.of("root", "example_advancement")) {
            helper.assertTrue(server.getAdvancements().get(id(advancement)) != null, "advancement thehole:" + advancement + " loaded");
        }

        helper.assertTrue(level.registryAccess().lookupOrThrow(Registries.STRUCTURE).get(ModStructures.EXAMPLE_STRUCTURE).isPresent(),
            "worldgen structure thehole:example_structure loaded");
        helper.assertTrue(level.registryAccess().lookupOrThrow(Registries.STRUCTURE_SET).get(ResourceKey.create(Registries.STRUCTURE_SET, id("example_structure"))).isPresent(),
            "structure set thehole:example_structure loaded");
        helper.succeed();
    }

    /** Firing thehole:hole_event grants example_advancement, but only for the "example" event. */
    private static void holeEventTrigger(GameTestHelper helper) {
        ServerPlayer player = (ServerPlayer) helper.makeMockServerPlayer(GameType.SURVIVAL);
        AdvancementHolder advancement = helper.getLevel().getServer().getAdvancements().get(id("example_advancement"));
        helper.assertTrue(advancement != null, "advancement thehole:example_advancement loaded");

        ModTriggers.HOLE_EVENT.get().trigger(player, "some_other_event");
        helper.assertFalse(player.getAdvancements().getOrStartProgress(advancement).isDone(), "a different event must not grant it");
        ModTriggers.HOLE_EVENT.get().trigger(player, "example");
        helper.assertTrue(player.getAdvancements().getOrStartProgress(advancement).isDone(), "the example event grants it");
        helper.succeed();
    }

    /**
     * The example block is registered with its item, can be placed with /thehole block, needs a stone
     * pickaxe or better, drops itself, and its ore generates: the feature places ore in stone, and the
     * biome modifier adds it to Overworld biomes.
     */
    private static void blockAndOre(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockState ore = ModBlocks.EXAMPLE_ORE.get().defaultBlockState();
        helper.assertTrue(ModBlocks.EXAMPLE_ORE_ITEM.get() instanceof BlockItem item && item.getBlock() == ModBlocks.EXAMPLE_ORE.get(),
            "the ore has an item that places it");
        helper.assertTrue(ModItems.ITEMS.getEntries().contains(ModBlocks.EXAMPLE_ORE_ITEM), "the ore's item is in the creative tab");

        helper.assertTrue(ore.is(BlockTags.MINEABLE_WITH_PICKAXE), "mined quickly with a pickaxe");
        helper.assertTrue(new ItemStack(Items.STONE_PICKAXE).isCorrectToolForDrops(ore), "a stone pickaxe can mine it");
        helper.assertFalse(new ItemStack(Items.WOODEN_PICKAXE).isCorrectToolForDrops(ore), "a wooden pickaxe can't");
        BlockPos pos = helper.absolutePos(new BlockPos(1, 2, 1));
        List<ItemStack> drops = Block.getDrops(ore, level, pos, null, null, new ItemStack(Items.STONE_PICKAXE));
        helper.assertTrue(drops.size() == 1 && drops.get(0).is(ModBlocks.EXAMPLE_ORE_ITEM.get()), "it drops itself: " + drops);

        // Worldgen: the feature, its placement, and the biome modifier that adds it to the Overworld.
        Holder<Feature> feature = level.registryAccess().lookupOrThrow(Registries.FEATURE).getOrThrow(
            ResourceKey.create(Registries.FEATURE, id("example_ore")));
        Holder<PlacedFeature> placed = level.registryAccess().lookupOrThrow(Registries.PLACED_FEATURE).getOrThrow(
            ResourceKey.create(Registries.PLACED_FEATURE, id("example_ore")));
        Biome plains = level.registryAccess().lookupOrThrow(Registries.BIOME).getOrThrow(Biomes.PLAINS).value();
        List<net.minecraft.core.HolderSet<PlacedFeature>> steps = plains.getGenerationSettings().features();
        helper.assertTrue(steps.get(GenerationStep.Decoration.UNDERGROUND_ORES.ordinal()).contains(placed),
            "the biome modifier adds the ore to Overworld biomes");

        BlockPos center = helper.absolutePos(new BlockPos(12, 10, 12));
        fillArena(level, center, 8);
        BlockPos origin = center.below(4);
        RandomSource random = RandomSource.create(42);
        int count = 0;
        for (int attempt = 0; attempt < 5 && count == 0; attempt++) {
            feature.value().place(level, level.getChunkSource().getGenerator(), random, origin);
            for (BlockPos check : BlockPos.betweenClosed(origin.offset(-6, -6, -6), origin.offset(6, 6, 6))) {
                if (level.getBlockState(check).is(ModBlocks.EXAMPLE_ORE.get())) count++;
            }
        }
        helper.assertTrue(count > 0, "the ore feature places ore in stone");

        // Placing it by command, as a player would.
        ServerPlayer player = (ServerPlayer) helper.makeMockServerPlayer(GameType.CREATIVE);
        player.setPos(center.getX() + 0.5, center.getY() + 1, center.getZ() + 0.5);
        level.getServer().getCommands().performPrefixedCommand(
            player.createCommandSourceStack().withPermission(PermissionSet.ALL_PERMISSIONS).withSuppressedOutput(), "thehole block thehole:example_ore");
        BlockPos ahead = player.blockPosition().relative(player.getDirection(), 2);
        helper.assertTrue(level.getBlockState(ahead).is(ModBlocks.EXAMPLE_ORE.get()), "/thehole block places it 2 blocks ahead");
        // And the vanilla command the README suggests for trying the ore.
        CommandSourceStack atOrigin = level.getServer().createCommandSourceStack().withLevel(level)
            .withPosition(net.minecraft.world.phys.Vec3.atCenterOf(origin)).withSuppressedOutput();
        try {
            helper.assertTrue(level.getServer().getCommands().getDispatcher().execute("place feature thehole:example_ore", atOrigin) > 0,
                "/place feature thehole:example_ore works");
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            helper.fail("/place feature thehole:example_ore failed: " + e.getMessage());
        }
        helper.succeed();
    }

    /** Stage files parse as expected, optional fields can be left out, and invalid ones are rejected. */
    private static void stageParsing(GameTestHelper helper) {
        HoleStage full = parseStage("""
            {"radius": 40, "requires": ["found_the_map", "ch2.done"], "hint": "Look down.",
             "on_stop": "thehole:story/a", "on_resume": "thehole:story/b", "interval_ticks": 100, "resume_after_ticks": 1200}""");
        helper.assertValueEqual(full.radius(), 40, "radius");
        helper.assertValueEqual(full.requires(), List.of("found_the_map", "ch2.done"), "requires");
        helper.assertValueEqual(full.hint().map(Component::getString), Optional.of("Look down."), "hint");
        helper.assertValueEqual(full.onStop(), Optional.of(id("story/a")), "on_stop");
        helper.assertValueEqual(full.onResume(), Optional.of(id("story/b")), "on_resume");
        helper.assertValueEqual(full.intervalTicks(), Optional.of(100), "interval_ticks");
        helper.assertValueEqual(full.resumeAfterTicks(), Optional.of(1200), "resume_after_ticks");

        HoleStage minimal = parseStage("{\"radius\": 512}");
        helper.assertValueEqual(minimal.requires(), List.of(), "requires defaults to none");
        helper.assertTrue(minimal.onStop().isEmpty() && minimal.hint().isEmpty() && minimal.resumeAfterTicks().isEmpty(), "optional fields default to empty");

        for (String bad : List.of("{}", "{\"radius\": 0}", "{\"radius\": 8, \"requires\": [\"Bad Flag\"]}",
                "{\"radius\": 8, \"interval_ticks\": 0}", "{\"radius\": 8, \"on_stop\": \"Not An Id\"}")) {
            helper.assertTrue(HoleStage.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(bad)).isError(), bad + " should be rejected");
        }
        helper.succeed();
    }

    private static HoleStage parseStage(String json) {
        return HoleStage.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString(json)).getOrThrow();
    }

    /**
     * The stages that ship with the mod loaded, and every function they name exists. A typo in a stage
     * file, or a command a function can't parse (which makes the game skip the whole function), fails here.
     */
    private static void shippedStagesValid(GameTestHelper helper) {
        MinecraftServer server = helper.getLevel().getServer();
        List<HoleStage> stages = HoleStages.all();
        helper.assertTrue(stages.stream().anyMatch(stage -> stage.id().equals(id("example"))), "the example stage loaded: " + stages);
        for (HoleStage stage : stages) {
            helper.assertValueEqual(HoleStages.missingFunctions(server, stage), List.of(), "functions named by stage " + stage.id() + " that don't exist");
        }
        helper.succeed();
    }

    /**
     * A stage runs its on_stop function when the hole stops there and its on_resume function when it
     * carries on. A timed stage lets the hole carry on by itself, its interval_ticks applies once the
     * hole is past it, and a stage with no flags and no timer stops the hole for good.
     * The functions used set the "example" flag on the world's own hole; its flags are put back afterwards.
     */
    private static void stageActions(GameTestHelper helper) {
        HoleStage pause = new HoleStage(id("test_pause"), 6, List.of(), Optional.empty(),
            Optional.of(id("flags/example")), Optional.of(id("flags/example")), Optional.of(3), Optional.of(30));
        HoleConfig.Settings settings = new HoleConfig.Settings(1, 128, List.of(pause, HoleStage.of("test_end", 8)));
        HoleConfig.override = settings;
        ServerLevel level = helper.getLevel();
        TheHole world = TheHole.get(level.getServer().overworld());
        Set<String> flagsBefore = Set.copyOf(world.storyFlags);
        try {
            world.storyFlags.remove("example");
            BlockPos center = helper.absolutePos(new BlockPos(12, 10, 12));
            fillArena(level, center, 10);
            TheHole hole = new TheHole();
            hole.generateHoleAt(level, center);

            tickUntilStopped(helper, hole, 6);
            helper.assertValueEqual(hole.stoppedAtStage, "thehole:test_pause", "stopped at the timed stage");
            helper.assertTrue(world.storyFlags.contains("example"), "on_stop ran when the hole stopped");
            helper.assertValueEqual(hole.intervalTicks(settings), 1, "the config's interval until the stage is passed");
            world.storyFlags.remove("example");

            tickFor(level, hole, 20);
            helper.assertValueEqual(hole.radius(), 6, "still waiting before the timer runs out");
            tickFor(level, hole, 15);
            helper.assertTrue(hole.passedStages.contains("thehole:test_pause"), "the timer passed the stage");
            helper.assertTrue(world.storyFlags.contains("example"), "on_resume ran when the hole carried on");
            helper.assertValueEqual(hole.intervalTicks(settings), 3, "the stage's interval_ticks once past it");

            tickUntilStopped(helper, hole, 8);
            tickFor(level, hole, 100);
            helper.assertValueEqual(hole.radius(), 8, "a stage with no flags and no timer stops the hole for good");

            Tag saved = TheHole.CODEC.encodeStart(NbtOps.INSTANCE, hole).getOrThrow();
            TheHole loaded = TheHole.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
            helper.assertValueEqual(loaded.stoppedAtStage, "thehole:test_end", "stage after loading");
            helper.assertValueEqual(List.copyOf(loaded.passedStages), List.of("thehole:test_pause"), "passed stages after loading");
        } finally {
            world.storyFlags.clear();
            world.storyFlags.addAll(flagsBefore);
        }
        helper.succeed();
    }

    /**
     * The hole grows up to a stop and waits there until every one of its flags is set, then carries on
     * to the next. Its flags and stop survive a save.
     */
    private static void holeStopsForFlags(GameTestHelper helper) {
        HoleConfig.override = new HoleConfig.Settings(1, 128, List.of(
            HoleStage.of("test_first", 7, "first"), HoleStage.of("test_second", 9, "second", "third")));
        ServerLevel level = helper.getLevel();
        TheHole hole = new TheHole();
        BlockPos center = helper.absolutePos(new BlockPos(12, 10, 12));
        fillArena(level, center, 12);
        hole.generateHoleAt(level, center);

        tickUntilStopped(helper, hole, 7);
        helper.assertValueEqual(hole.radius(), 7, "the hole grows to the first stop and no further");
        int depth = hole.holeDepth;
        tickFor(level, hole, 100);
        helper.assertValueEqual(hole.radius(), 7, "the hole waits at the stop");
        helper.assertValueEqual(hole.holeDepth, depth, "the hole doesn't get deeper while it waits either");
        assertAir(helper, center.offset(7, 0, 0), "the edge at the stop");

        helper.assertTrue(hole.setFlag("first"), "setting a new flag returns true");
        helper.assertFalse(hole.setFlag("first"), "setting it again returns false");
        tickUntilStopped(helper, hole, 9);
        helper.assertValueEqual(hole.radius(), 9, "with its flag set the hole carries on to the next stop");

        hole.setFlag("second");
        tickFor(level, hole, 100);
        helper.assertValueEqual(hole.radius(), 9, "a stop needs all of its flags");

        Tag saved = TheHole.CODEC.encodeStart(NbtOps.INSTANCE, hole).getOrThrow();
        TheHole loaded = TheHole.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
        helper.assertValueEqual(List.copyOf(loaded.storyFlags), List.of("first", "second"), "flags after loading");
        helper.assertValueEqual(loaded.stoppedAtRadius, 9, "stop after loading");
        helper.assertValueEqual(loaded.stoppedAtStage, "thehole:test_second", "stage after loading");

        hole.setFlag("third");
        tickFor(level, hole, 20);
        helper.assertTrue(hole.radius() > 9, "with every flag set the hole grows past the last stop");
        helper.assertValueEqual(hole.stoppedAtRadius, -1, "and is no longer stopped");
        helper.assertTrue(hole.clearFlag("third"), "clearing a set flag returns true");
        int radius = hole.radius();
        tickFor(level, hole, 20);
        helper.assertTrue(hole.radius() > radius, "a stage the hole has passed doesn't stop it again when a flag is cleared");
        helper.succeed();
    }

    /**
     * Past the fully dug radius the hole keeps growing on schedule but never loads a chunk: a hole far
     * from anything loaded finishes each expansion with nothing loaded.
     */
    private static void digLoadedOnly(GameTestHelper helper) {
        // A stop that never lifts, so the test has a point to wait for.
        HoleConfig.override = new HoleConfig.Settings(1, 8, List.of(HoleStage.of("test_never", 43, "never")));
        ServerLevel level = helper.getLevel();
        TheHole hole = new TheHole();
        hole.holeGenerated = true;
        hole.holeX = 4_000_000;
        hole.holeY = 64;
        hole.holeZ = 4_000_000;
        hole.holeRadiusX = hole.holeRadiusZ = 40;
        hole.holeDepth = 40;
        hole.lastSeenDay = Long.MAX_VALUE; // never "a new day" during the test
        int chunkX = SectionPos.blockToSectionCoord(hole.holeX);
        int chunkZ = SectionPos.blockToSectionCoord(hole.holeZ);
        helper.assertTrue(level.getChunkSource().getChunkNow(chunkX, chunkZ) == null, "the far-away chunks start unloaded");

        hole.tickCounter = 1;
        tickUntilStopped(helper, hole, 43);
        helper.assertTrue(hole.digLoadedOnly, "past the fully dug radius the hole digs loaded chunks only");
        // Loading happens over later ticks, so look for the hole's requests to load chunks (its tickets).
        TicketStorage tickets = level.getDataStorage().computeIfAbsent(TicketStorage.TYPE);
        for (int cx = chunkX - 3; cx <= chunkX + 3; cx++) {
            for (int cz = chunkZ - 3; cz <= chunkZ + 3; cz++) {
                for (Ticket ticket : tickets.getTickets(ChunkPos.pack(cx, cz))) {
                    helper.assertFalse(ticket.getType() == TheHole.DIG_TICKET.get(), "the hole asked to load chunk " + cx + ", " + cz);
                }
            }
        }
        helper.succeed();
    }

    /**
     * The whole illusion, end to end: a chunk deep inside a huge hole that was never loaded gets dug
     * out to the hole's full size as soon as it loads, by the hole's normal tick.
     */
    private static void chunkLoadCatchUp(GameTestHelper helper) {
        HoleConfig.Settings settings = new HoleConfig.Settings(INTERVAL, 8, List.of(HoleStage.of("test_never", 1000, "never")));
        ServerLevel level = helper.getLevel();
        TheHole hole = new TheHole();
        hole.holeGenerated = true;
        hole.holeX = -3_000_000;
        hole.holeZ = 2_000_000;
        hole.holeY = 3;
        hole.holeRadiusX = hole.holeRadiusZ = 1000;
        hole.holeDepth = 20;
        hole.digLoadedOnly = true;
        hole.lastSeenDay = Long.MAX_VALUE;
        // A chunk 300 blocks from the centre, well inside the hole, that nothing has loaded.
        int chunkX = SectionPos.blockToSectionCoord(hole.holeX + 300);
        int chunkZ = SectionPos.blockToSectionCoord(hole.holeZ);
        helper.assertTrue(level.getChunkSource().getChunkNow(chunkX, chunkZ) == null, "the chunk starts unloaded");
        level.setChunkForced(chunkX, chunkZ, true);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        int x = SectionPos.sectionToBlockCoord(chunkX) + 8;
        int z = SectionPos.sectionToBlockCoord(chunkZ) + 8;
        helper.succeedWhen(() -> {
            HoleConfig.override = settings;
            try {
                hole.tick(level);
            } finally {
                HoleConfig.override = null;
            }
            helper.assertTrue(level.getChunkSource().getChunkNow(chunkX, chunkZ) != null, "waiting for the chunk to load");
            helper.assertFalse(hole.hasCatchUpQueued(), "waiting for the catch-up");
            for (int y = hole.holeY - hole.holeDepth; y <= hole.holeY + 10; y++) {
                pos.set(x, y, z);
                helper.assertTrue(level.getBlockState(pos).isAir(), "dug out at " + pos.toShortString());
            }
            pos.set(x, hole.holeY - hole.holeDepth - 1, z);
            helper.assertFalse(level.getBlockState(pos).isAir(), "solid just below the floor at " + pos.toShortString());
            // The bulk digging keeps the heightmaps and lighting up to date itself; light catches up over a few ticks.
            helper.assertValueEqual(level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z), hole.holeY - hole.holeDepth, "surface height after digging");
            helper.assertValueEqual(level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z), hole.holeY - hole.holeDepth, "motion-blocking height after digging");
            pos.set(x, hole.holeY - hole.holeDepth, z);
            helper.assertValueEqual(level.getBrightness(LightLayer.SKY, pos), 15, "sky light on the floor (waiting for the light engine)");
            level.setChunkForced(chunkX, chunkZ, false);
        });
    }

    /**
     * The flag and status commands work as a player types them, and earning the example advancement
     * sets the "example" flag through its reward function. Uses the world's own hole, and puts its
     * flags back afterwards.
     */
    private static void flagCommands(GameTestHelper helper) {
        HoleConfig.override = new HoleConfig.Settings(INTERVAL, 128, List.of(HoleStage.of("test_stage", 16, "example", "test_flag")));
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        TheHole hole = TheHole.get(server.overworld());
        Set<String> flagsBefore = Set.copyOf(hole.storyFlags);
        ServerPlayer player = (ServerPlayer) helper.makeMockServerPlayer(GameType.CREATIVE);
        List<String> output = new ArrayList<>();
        CommandSource capture = new CommandSource() {
            @Override public void sendSystemMessage(Component message) { output.add(message.getString()); }
            @Override public boolean acceptsSuccess() { return true; }
            @Override public boolean acceptsFailure() { return true; }
            @Override public boolean shouldInformAdmins() { return false; }
        };
        CommandSourceStack source = player.createCommandSourceStack().withSource(capture).withPermission(PermissionSet.ALL_PERMISSIONS);
        Function<String, String> run = command -> {
            output.clear();
            server.getCommands().performPrefixedCommand(source, command);
            return String.join(" | ", output);
        };
        try {
            hole.storyFlags.clear();
            helper.assertValueEqual(run.apply("thehole flag list"), "Story flags set: none", "flag list with none set");
            helper.assertValueEqual(run.apply("thehole flag set test_flag"), "Set story flag test_flag", "flag set");
            helper.assertValueEqual(run.apply("thehole flag set test_flag"), "Story flag test_flag is already set", "flag set twice");
            helper.assertValueEqual(run.apply("thehole flag set Bad"), "Flag names use only a-z, 0-9, _ . and -", "flag set with a bad name");
            helper.assertTrue(hole.storyFlags.contains("test_flag"), "the command set the world's flag");

            // The example advancement's reward runs thehole:flags/example, which sets "example".
            run.apply("thehole advancement trigger example");
            helper.assertTrue(hole.storyFlags.contains("example"), "earning the example advancement sets the example flag");
            helper.assertValueEqual(run.apply("thehole flag list"), "Story flags set: example, test_flag", "flag list");
            helper.assertValueEqual(run.apply("thehole flag clear test_flag"), "Cleared story flag test_flag", "flag clear");
            helper.assertValueEqual(run.apply("thehole flag clear test_flag"), "Story flag test_flag isn't set", "flag clear twice");

            String status = run.apply("thehole status");
            helper.assertTrue(!status.isEmpty() && !status.contains("Unknown"), "status prints something: " + status);
            if (hole.holeGenerated && hole.radius() < 16) {
                helper.assertTrue(status.contains("Next stage: thehole:test_stage at radius 16, where it waits until test_flag is set."),
                    "status names the missing flag: " + status);
            }
            String stages = run.apply("thehole stage list");
            helper.assertTrue(stages.contains("thehole:example: radius 16, needs example ("), "stage list shows the example stage: " + stages);
            helper.assertFalse(stages.contains("missing function"), "stage list finds the example's functions: " + stages);
        } finally {
            hole.storyFlags.clear();
            hole.storyFlags.addAll(flagsBefore);
        }
        helper.succeed();
    }

    /**
     * The rumbles' strength curves have the shape the sounds were made for, players feel them by how
     * close they are to the rim, and both play through to the end with a player at the rim: when the
     * hole opens, and when it carries on after a stop.
     */
    private static void rumbles(GameTestHelper helper) {
        HoleEffects.Kind open = HoleEffects.Kind.OPEN;
        HoleEffects.Kind resume = HoleEffects.Kind.RESUME;
        for (HoleEffects.Kind kind : HoleEffects.Kind.values()) {
            for (float t = 0; t <= kind.durationTicks(); t += 0.5f) {
                float value = kind.envelope(t);
                helper.assertTrue(value >= 0 && value <= 1, kind + " envelope out of range at tick " + t + ": " + value);
            }
            helper.assertTrue(kind.envelope(kind.durationTicks()) < 0.1f, kind + " has died away by its end");
        }
        helper.assertTrue(open.envelope(1) > 0.9f, "the opening hits at once");
        helper.assertTrue(resume.envelope(10) < 0.1f && resume.envelope(36) > 0.99f, "the resume builds to its lurch at 1.8 s");
        helper.assertValueEqual(open.strengthAt(0), 1f, "full strength at the rim");
        helper.assertValueEqual(open.strengthAt(500), 0f, "the opening isn't felt far away");
        helper.assertValueEqual(resume.strengthAt(5000), 0.3f, "the resume is felt faintly everywhere");

        HoleConfig.override = new HoleConfig.Settings(1, 128, List.of(HoleStage.of("test_go", 6, "go")));
        ServerLevel level = helper.getLevel();
        BlockPos center = helper.absolutePos(new BlockPos(12, 10, 12));
        fillArena(level, center, 10);
        ServerPlayer player = (ServerPlayer) helper.makeMockServerPlayer(GameType.SURVIVAL);
        player.setPos(center.getX() + 7.5, center.getY() + 1, center.getZ() + 0.5);
        TheHole hole = new TheHole();
        hole.generateHoleAt(level, center);
        tickFor(level, hole, open.durationTicks() + 5);
        tickUntilStopped(helper, hole, 6);
        hole.setFlag("go");
        tickFor(level, hole, resume.durationTicks() + 5);
        helper.assertTrue(hole.radius() > 6, "the hole carried on");
        helper.succeed();
    }

    /** A chunk inside a hole past the fully dug radius is dug out to the hole's full size when it's caught up. */
    private static void catchUpDigs(GameTestHelper helper) {
        HoleConfig.override = new HoleConfig.Settings(INTERVAL, 8, List.of());
        ServerLevel level = helper.getLevel();
        BlockPos center = helper.absolutePos(new BlockPos(12, 10, 12));
        fillArena(level, center, 12);
        // A hole that grew to radius 10 while this area wasn't loaded: nothing here has been dug yet.
        TheHole hole = new TheHole();
        hole.holeGenerated = true;
        hole.holeX = center.getX();
        hole.holeY = center.getY();
        hole.holeZ = center.getZ();
        hole.holeRadiusX = hole.holeRadiusZ = 10;
        hole.holeDepth = 6;
        hole.digLoadedOnly = true;
        for (int cx = SectionPos.blockToSectionCoord(center.getX() - 10); cx <= SectionPos.blockToSectionCoord(center.getX() + 10); cx++) {
            for (int cz = SectionPos.blockToSectionCoord(center.getZ() - 10); cz <= SectionPos.blockToSectionCoord(center.getZ() + 10); cz++) {
                hole.queueCatchUp(new ChunkPos(cx, cz));
            }
        }
        int ticks = 0;
        while (hole.hasCatchUpQueued()) {
            helper.assertTrue(ticks++ < 1000, "the catch-up should finish");
            hole.catchUpStep(level);
        }
        assertAir(helper, center, "the centre");
        assertAir(helper, center.offset(-10, 0, 0), "the edge");
        assertAir(helper, center.offset(0, -6, 7), "the floor");
        assertBlock(helper, center.offset(-11, 0, 0), Blocks.STONE, "just outside the hole");
        assertBlock(helper, center.offset(0, -7, 0), Blocks.STONE, "just below the floor");
        helper.succeed();
    }

    /** Stone from {@code size} blocks below the centre up to it, and air above, {@code size} blocks out each way. */
    /**
     * A box is trimmed to its blocks, cut into pieces (4 blocks here, to keep the test small) and saved
     * with a layout; placing it rebuilds it exactly, chest contents and all. With skipAir the air isn't
     * saved, so it leaves what's in the world; and saving again under the same name with fewer pieces
     * deletes the leftover ones.
     */
    private static void bigStructurePieces(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        BlockPos base = helper.absolutePos(BlockPos.ZERO);
        BoundingBox input = BoundingBox.fromCorners(base, base.offset(13, 13, 9));
        BoundingBox shape = BoundingBox.fromCorners(base.offset(2, 2, 2), base.offset(11, 10, 7));
        for (BlockPos pos : BlockPos.betweenClosed(base, base.offset(13, 13, 9))) {
            boolean solid = shape.isInside(pos) && Math.floorMod(pos.getX() + pos.getY() + pos.getZ(), 3) == 0;
            level.setBlock(pos, solid ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        level.setBlock(base.offset(2, 2, 2), Blocks.GLASS.defaultBlockState(), Block.UPDATE_CLIENTS);
        level.setBlock(base.offset(11, 10, 7), Blocks.GLASS.defaultBlockState(), Block.UPDATE_CLIENTS);
        BlockPos chestPos = base.offset(6, 6, 4);
        level.setBlock(chestPos, Blocks.CHEST.defaultBlockState(), Block.UPDATE_CLIENTS);
        ((net.minecraft.world.level.block.entity.ChestBlockEntity) level.getBlockEntity(chestPos)).setItem(0, new ItemStack(Items.DIAMOND, 3));

        Identifier name = id("test/big_pieces");
        BigStructures.Saved saved;
        try {
            saved = BigStructures.save(level, name, input, false, 4);
        } catch (java.io.IOException e) {
            throw helper.assertionException(Component.literal("saving failed: " + e));
        }
        helper.assertTrue(saved.box().equals(shape), "trimmed to the blocks: " + saved.box() + ", expected " + shape);
        helper.assertValueEqual(saved.layout().pieces().size(), 3 * 3 * 2, "pieces");
        helper.assertTrue(BigStructures.layout(server, name).orElseThrow().equals(saved.layout()), "the layout reads back the same");
        helper.assertTrue(BigStructures.names(server).anyMatch(name::equals), "the big structure is listed");
        helper.assertTrue(BigStructures.isPiece(id("test/big_pieces/1_2_0")), "pieces are recognised by their names");

        // Rebuild it above, over dirt: the air overwrites the dirt.
        BlockPos copy = new BlockPos(shape.minX(), shape.minY() + 20, shape.minZ());
        fillBox(level, copy, shape, Blocks.DIRT);
        placeNow(helper, level, name, copy);
        assertSameBlocks(helper, level, shape, copy);
        var chest = (net.minecraft.world.level.block.entity.ChestBlockEntity) level.getBlockEntity(copy.offset(chestPos.subtract(new BlockPos(shape.minX(), shape.minY(), shape.minZ()))));
        helper.assertTrue(chest != null && chest.getItem(0).is(Items.DIAMOND) && chest.getItem(0).getCount() == 3, "the chest's contents come too");

        // Without air, the dirt where the air was stays.
        Identifier noAir = id("test/big_pieces_no_air");
        try {
            BigStructures.save(level, noAir, input, true, 4);
        } catch (java.io.IOException e) {
            throw helper.assertionException(Component.literal("saving failed: " + e));
        }
        BlockPos copy2 = copy.above(12);
        fillBox(level, copy2, shape, Blocks.DIRT);
        placeNow(helper, level, noAir, copy2);
        BlockPos shapeMin = new BlockPos(shape.minX(), shape.minY(), shape.minZ());
        for (BlockPos pos : BlockPos.betweenClosed(shapeMin, new BlockPos(shape.maxX(), shape.maxY(), shape.maxZ()))) {
            BlockState original = level.getBlockState(pos);
            BlockPos copied = copy2.offset(pos.subtract(shapeMin));
            assertBlock(helper, copied, original.isAir() ? Blocks.DIRT : original.getBlock(), "the copy without air");
        }

        // Saving again with bigger pieces leaves fewer, and removes the old ones.
        try {
            saved = BigStructures.save(level, name, input, false, 8);
        } catch (java.io.IOException e) {
            throw helper.assertionException(Component.literal("saving failed: " + e));
        }
        helper.assertValueEqual(saved.layout().pieces().size(), 2 * 2 * 1, "pieces after saving again with bigger ones");
        helper.assertTrue(level.getStructureTemplateManager().get(id("test/big_pieces/0_0_1")).isEmpty(), "a leftover piece is deleted");
        helper.assertTrue(level.getStructureTemplateManager().get(id("test/big_pieces/1_1_0")).isPresent(), "a current piece exists");

        // The same through the commands, as a player would type them.
        ServerPlayer player = (ServerPlayer) helper.makeMockServerPlayer(GameType.CREATIVE);
        List<String> output = new ArrayList<>();
        CommandSource capture = new CommandSource() {
            @Override public void sendSystemMessage(Component message) { output.add(message.getString()); }
            @Override public boolean acceptsSuccess() { return true; }
            @Override public boolean acceptsFailure() { return true; }
            @Override public boolean shouldInformAdmins() { return false; }
        };
        CommandSourceStack source = player.createCommandSourceStack().withSource(capture).withPermission(PermissionSet.ALL_PERMISSIONS)
            .withPosition(net.minecraft.world.phys.Vec3.atCenterOf(new BlockPos(shape.minX() + 5, copy2.getY() + 4, shape.minZ() + 3)));
        Function<String, String> run = command -> {
            output.clear();
            server.getCommands().performPrefixedCommand(source, command);
            return String.join(" | ", output);
        };
        String saveText = run.apply("thehole structure save thehole:test/big_cmd " + input.minX() + " " + input.minY() + " " + input.minZ()
            + " " + input.maxX() + " " + input.maxY() + " " + input.maxZ());
        helper.assertTrue(saveText.startsWith("Saved thehole:test/big_cmd: 10 × 9 × 6 blocks from " + shape.minX() + " " + shape.minY() + " " + shape.minZ()),
            "the save command's reply: " + saveText);
        helper.assertTrue(saveText.contains("in 1 piece.") && saveText.contains("copy both into src/main/resources/data/thehole/structure/"),
            "the save command's reply: " + saveText);
        String aroundText = run.apply("thehole structure save thehole:test/big_around around 6 skipAir");
        helper.assertTrue(aroundText.startsWith("Saved thehole:test/big_around: 10 × 9 × 6 blocks from " + copy2.getX() + " " + copy2.getY() + " " + copy2.getZ())
            && aroundText.contains("without air"), "the save-around command's reply: " + aroundText);
        String emptyText = run.apply("thehole structure save thehole:test/empty ~-3 ~30 ~-3 ~3 ~35 ~3");
        helper.assertTrue(emptyText.contains("There are no blocks in that box"), "saving an empty box fails: " + emptyText);

        BlockPos copy3 = copy2.above(12);
        String placeText = run.apply("thehole structure thehole:test/big_cmd " + copy3.getX() + " " + copy3.getY() + " " + copy3.getZ());
        helper.assertTrue(placeText.startsWith("Placing thehole:test/big_cmd at " + copy3.toShortString()), "the place command's reply: " + placeText);
        for (int i = 0; i < 100 && !output.stream().anyMatch(line -> line.startsWith("Finished placing")); i++) {
            BigStructures.tickPlacements();
        }
        helper.assertTrue(output.contains("Finished placing thehole:test/big_cmd (1 piece)"), "the placement reports when it's done: " + output);
        assertSameBlocks(helper, level, shape, copy3);
        helper.succeed();
    }

    /**
     * A 100-block-tall dummy antenna, wider than one piece, is saved with the real 48-block pieces and
     * placed far away in chunks that aren't loaded yet: the placement waits for them and rebuilds it exactly.
     */
    private static void bigStructureFar(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos base = helper.absolutePos(BlockPos.ZERO).offset(3000, 0, 0).atY(10);
        // Load and build the source area here and now.
        for (int cx = (base.getX() - 30) >> 4; cx <= (base.getX() + 30) >> 4; cx++) {
            for (int cz = (base.getZ() - 30) >> 4; cz <= (base.getZ() + 30) >> 4; cz++) {
                level.getChunk(cx, cz);
            }
        }
        for (BlockPos pos : BlockPos.betweenClosed(base.offset(-28, 0, -28), base.offset(28, 105, 28))) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        for (int y = 0; y < 100; y++) {
            for (BlockPos pos : BlockPos.betweenClosed(base.offset(0, y, 0), base.offset(1, y, 1))) {
                level.setBlock(pos.immutable(), Blocks.IRON_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
        // A bowl-shaped dish near the top, 49 blocks across.
        for (int dx = -24; dx <= 24; dx++) {
            for (int dz = -24; dz <= 24; dz++) {
                double r = Math.sqrt(dx * dx + dz * dz);
                if (r > 24) continue;
                int y = 84 + (int) (r * r / 64);
                level.setBlock(base.offset(dx, y, dz), (dx + dz) % 7 == 0 ? Blocks.GLASS.defaultBlockState() : Blocks.SMOOTH_STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
        Identifier name = id("test/big_antenna");
        BigStructures.Saved saved;
        try {
            saved = BigStructures.save(level, name, BoundingBox.fromCorners(base.offset(-30, -2, -30), base.offset(30, 110, 30)), true, BigStructures.PIECE_SIZE);
        } catch (java.io.IOException e) {
            throw helper.assertionException(Component.literal("saving failed: " + e));
        }
        BoundingBox box = saved.box();
        helper.assertValueEqual(box.getYSpan(), 100, "the antenna's height after trimming");
        helper.assertValueEqual(box.getXSpan(), 49, "the antenna's width after trimming");
        helper.assertTrue(saved.layout().pieces().size() > 4, "the antenna takes several pieces: " + saved.layout().pieces().size());

        BlockPos dest = new BlockPos(box.minX() + 4000, box.minY(), box.minZ());
        helper.assertTrue(level.getChunkSource().getChunkNow(dest.getX() >> 4, dest.getZ() >> 4) == null, "the destination starts unloaded");
        BigStructures.Placement placement = BigStructures.place(level, name, saved.layout(), dest, pieces -> {});
        int columns = placement.remaining();
        BigStructures.tickPlacements();
        helper.assertValueEqual(placement.remaining(), columns, "chunk columns left after a tick with the destination unloaded");
        helper.assertFalse(placement.isDone(), "the placement waits for its chunks");
        // The test server ticks far faster than chunks generate, so load them here rather than waiting.
        for (int cx = box.minX() + 4000 >> 4; cx <= box.maxX() + 4000 >> 4; cx++) {
            for (int cz = box.minZ() >> 4; cz <= box.maxZ() >> 4; cz++) {
                level.getChunk(cx, cz);
            }
        }
        helper.succeedWhen(() -> {
            helper.assertTrue(placement.isDone(), "waiting for the placement: " + placement.remaining() + " chunk columns left");
            assertSameBlocks(helper, level, box, dest);
        });
    }

    private static void placeNow(GameTestHelper helper, ServerLevel level, Identifier name, BlockPos pos) {
        BigStructures.Placement placement = BigStructures.place(level, name,
            BigStructures.layout(level.getServer(), name).orElseThrow(), pos, pieces -> {});
        for (int i = 0; !placement.isDone(); i++) {
            helper.assertTrue(i < 1000, "the placement should finish");
            BigStructures.tickPlacements();
        }
    }

    private static void fillBox(ServerLevel level, BlockPos min, BoundingBox like, Block block) {
        for (BlockPos pos : BlockPos.betweenClosed(min, min.offset(like.getXSpan() - 1, like.getYSpan() - 1, like.getZSpan() - 1))) {
            level.setBlock(pos, block.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    private static void assertSameBlocks(GameTestHelper helper, ServerLevel level, BoundingBox original, BlockPos copyMin) {
        BlockPos originalMin = new BlockPos(original.minX(), original.minY(), original.minZ());
        for (BlockPos pos : BlockPos.betweenClosed(originalMin, new BlockPos(original.maxX(), original.maxY(), original.maxZ()))) {
            BlockPos copied = copyMin.offset(pos.subtract(originalMin));
            BlockState expected = level.getBlockState(pos);
            BlockState actual = level.getBlockState(copied);
            if (!expected.equals(actual)) {
                throw helper.assertionException(Component.literal("the copy at " + copied.toShortString() + " is " + actual + "; the original at " + pos.toShortString() + " is " + expected));
            }
        }
    }

    /** With thehole:hole_enabled off, the hole doesn't open at dawn, and an open one stops growing until it's back on. */
    private static void holeGameRule(GameTestHelper helper) {
        HoleConfig.override = new HoleConfig.Settings(1, 128, List.of());
        ServerLevel level = helper.getLevel();
        try {
            CommandSourceStack op = level.getServer().createCommandSourceStack().withLevel(level).withSuppressedOutput();
            try {
                level.getServer().getCommands().getDispatcher().execute("gamerule thehole:hole_enabled false", op);
            } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
                helper.fail("/gamerule thehole:hole_enabled false failed: " + e.getMessage());
            }
            helper.assertFalse(HoleGameRules.holeEnabled(level), "the rule is off after /gamerule");

            TheHole unopened = new TheHole();
            unopened.lastSeenDay = level.getOverworldClockTime() / 24000L - 1; // as if dawn just came
            unopened.tick(level);
            helper.assertFalse(unopened.holeGenerated, "the hole doesn't open at dawn with the rule off");

            TheHole hole = new TheHole();
            BlockPos center = helper.absolutePos(new BlockPos(12, 10, 12));
            fillArena(level, center, 12);
            hole.generateHoleAt(level, center);
            tickFor(level, hole, 300);
            helper.assertValueEqual(hole.radius(), TheHole.INITIAL_RADIUS, "an open hole's radius with the rule off");

            level.getGameRules().set(HoleGameRules.HOLE_ENABLED.get(), true, level.getServer());
            tickFor(level, hole, 300);
            helper.assertTrue(hole.radius() > TheHole.INITIAL_RADIUS, "the hole grows again once the rule is back on");
        } finally {
            level.getGameRules().set(HoleGameRules.HOLE_ENABLED.get(), true, level.getServer());
        }
        helper.succeed();
    }

    /**
     * Built blocks stay while something outside the hole holds them up and collapse once nothing does;
     * everything else in the hole's path, including blocks players placed like dirt, is eaten as usual.
     */
    private static void builtBlocksCollapse(GameTestHelper helper) {
        HoleConfig.override = new HoleConfig.Settings(1, 128, List.of(HoleStage.of("test_wall", 8, "never")));
        ServerLevel level = helper.getLevel();
        TheHole hole = new TheHole();
        BlockPos center = helper.absolutePos(new BlockPos(12, 10, 12));
        fillArena(level, center, 12);
        BlockState planks = Blocks.OAK_PLANKS.defaultBlockState();
        // A ledge reaching into the rock past where the hole will stop.
        List<BlockPos> anchored = new ArrayList<>();
        for (int x = 3; x <= 11; x++) anchored.add(center.offset(x, -2, 0));
        // A ledge that only reaches rock the hole will have eaten by radius 8.
        List<BlockPos> shortLedge = new ArrayList<>();
        for (int z = 2; z <= 7; z++) shortLedge.add(center.offset(0, -1, z));
        // A little platform in the middle, which loses everything around it when the hole opens.
        List<BlockPos> island = List.of(center.offset(-1, -3, -1), center.offset(-1, -3, 0), center.offset(0, -3, -1), center.offset(0, -3, 0));
        BlockPos dirt = center.offset(-2, -1, 2);
        for (BlockPos pos : anchored) level.setBlock(pos, planks, Block.UPDATE_CLIENTS);
        for (BlockPos pos : shortLedge) level.setBlock(pos, planks, Block.UPDATE_CLIENTS);
        for (BlockPos pos : island) level.setBlock(pos, planks, Block.UPDATE_CLIENTS);
        level.setBlock(dirt, Blocks.DIRT.defaultBlockState(), Block.UPDATE_CLIENTS);

        hole.generateHoleAt(level, center);
        for (BlockPos pos : island) assertAir(helper, pos, "the platform with nothing holding it up");
        assertAir(helper, dirt, "dirt a player placed, which the hole eats like terrain");
        assertAir(helper, center.offset(4, -1, 0), "rock above the ledge");
        for (BlockPos pos : anchored) assertBlock(helper, pos, Blocks.OAK_PLANKS, "the anchored ledge at radius 5");
        for (BlockPos pos : shortLedge) assertBlock(helper, pos, Blocks.OAK_PLANKS, "the short ledge, still held at radius 5");

        tickUntilStopped(helper, hole, 8);
        assertAir(helper, center.offset(8, -1, 0), "rock above the ledge at radius 8");
        assertAir(helper, center.offset(8, -3, 0), "rock under the ledge at radius 8");
        for (BlockPos pos : anchored) assertBlock(helper, pos, Blocks.OAK_PLANKS, "the anchored ledge at radius 8");
        for (BlockPos pos : shortLedge) assertAir(helper, pos, "the short ledge, once the rock holding it is gone");

        // The floor doesn't hold builds up: the hole is about to eat it.
        int floorY = hole.holeY - hole.holeDepth - 1;
        assertBlock(helper, new BlockPos(center.getX() - 2, floorY, center.getZ() - 2), Blocks.STONE, "the floor");
        List<BlockPos> pillar = List.of(new BlockPos(center.getX() - 2, floorY + 1, center.getZ() - 2),
            new BlockPos(center.getX() - 2, floorY + 2, center.getZ() - 2));
        for (BlockPos pos : pillar) level.setBlock(pos, planks, Block.UPDATE_CLIENTS);
        helper.assertValueEqual(HoleCollapse.settle(level, hole, pillar), 2, "pillar blocks collapsed");
        for (BlockPos pos : pillar) assertAir(helper, pos, "a pillar standing on the floor");

        // Seen by a player, a collapse falls rather than vanishing.
        List<BlockPos> beam = List.of(center.offset(-3, 2, 3), center.offset(-2, 2, 3));
        for (BlockPos pos : beam) level.setBlock(pos, planks, Block.UPDATE_CLIENTS);
        HoleCollapse.effectsOverride = true;
        try {
            helper.assertValueEqual(HoleCollapse.settle(level, hole, beam), 2, "blocks collapsed");
        } finally {
            HoleCollapse.effectsOverride = null;
        }
        for (BlockPos pos : beam) assertAir(helper, pos, "a floating beam");
        List<net.minecraft.world.entity.item.FallingBlockEntity> falling = level.getEntitiesOfClass(
            net.minecraft.world.entity.item.FallingBlockEntity.class, new net.minecraft.world.phys.AABB(center).inflate(8));
        helper.assertValueEqual(falling.size(), 2, "falling blocks");
        falling.forEach(net.minecraft.world.entity.Entity::discard);

        // With the rule off, the hole eats built blocks like everything else.
        HoleConfig.override = new HoleConfig.Settings(1, 128, List.of(), false);
        hole.sweepCursor = 0;
        for (int i = 0; hole.sweepCursor >= 0 && i < 1000; i++) hole.sweepStep(level);
        for (BlockPos pos : anchored.subList(0, 6)) assertAir(helper, pos, "the ledge inside the hole, with the rule off");
        helper.succeed();
    }

    private static void fillArena(ServerLevel level, BlockPos center, int size) {
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-size, -size, -size), center.offset(size, 0, size))) {
            level.setBlock(pos, Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-size, 1, -size), center.offset(size, 12, size))) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
    }

    private static void tickUntilStopped(GameTestHelper helper, TheHole hole, int radius) {
        int ticks = 0;
        while (hole.stoppedAtRadius != radius) {
            helper.assertTrue(ticks++ < 2000, "the hole should stop at radius " + radius + "; it is at " + hole.radius());
            hole.tick(helper.getLevel());
        }
    }

    private static void tickFor(ServerLevel level, TheHole hole, int ticks) {
        for (int i = 0; i < ticks; i++) {
            hole.tick(level);
        }
    }

    /** Runs an expansion's scan to the end, as the hole's tick would over the next few ticks. Returns the steps taken. */
    private static int runScan(GameTestHelper helper, TheHole hole) {
        int steps = 0;
        while (hole.scanPhase != TheHole.SCAN_NONE) {
            helper.assertTrue(steps < 100_000, "the expansion scan should finish");
            hole.scanStep(helper.getLevel());
            steps++;
        }
        return steps;
    }

    private static void assertAir(GameTestHelper helper, BlockPos absolutePos, String what) {
        assertBlock(helper, absolutePos, Blocks.AIR, what);
    }

    private static void assertBlock(GameTestHelper helper, BlockPos absolutePos, Block expected, String what) {
        Block actual = helper.getLevel().getBlockState(absolutePos).getBlock();
        helper.assertTrue(actual == expected, what + ": expected " + expected + " but found " + actual + " at " + absolutePos.toShortString());
    }
}
