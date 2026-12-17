package com.opvi.theholekeepsgettingbigger;

import com.opvi.theholekeepsgettingbigger.content.ModItems;
import com.opvi.theholekeepsgettingbigger.content.ModRecipes;
import com.opvi.theholekeepsgettingbigger.content.ModStructures;
import com.opvi.theholekeepsgettingbigger.content.ModTriggers;
import com.opvi.theholekeepsgettingbigger.content.TransformRecipe;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.FunctionGameTestInstance;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeManager;
import net.minecraft.world.item.crafting.SingleRecipeInput;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.List;
import java.util.Optional;
import java.util.function.Consumer;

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
        TEST_FUNCTIONS.register("hole_opens_and_grows", () -> TheHoleGameTests::holeOpensAndGrows);
    private static final DeferredHolder<Consumer<GameTestHelper>, Consumer<GameTestHelper>> SHAFT_SWEEP_CLEARS =
        TEST_FUNCTIONS.register("shaft_sweep_clears", () -> TheHoleGameTests::shaftSweepClears);
    private static final DeferredHolder<Consumer<GameTestHelper>, Consumer<GameTestHelper>> HOLE_TICK_CYCLE =
        TEST_FUNCTIONS.register("hole_tick_cycle", () -> TheHoleGameTests::holeTickCycle);
    private static final DeferredHolder<Consumer<GameTestHelper>, Consumer<GameTestHelper>> CONTENT_LOADS =
        TEST_FUNCTIONS.register("content_loads", () -> TheHoleGameTests::contentLoads);
    private static final DeferredHolder<Consumer<GameTestHelper>, Consumer<GameTestHelper>> HOLE_EVENT_TRIGGER =
        TEST_FUNCTIONS.register("hole_event_trigger", () -> TheHoleGameTests::holeEventTrigger);

    @SubscribeEvent
    public static void registerTests(RegisterGameTestsEvent event) {
        Holder<TestEnvironmentDefinition<?>> environment = event.registerEnvironment(id("default"));
        event.registerTest(id("structure_places"), new FunctionGameTestInstance(STRUCTURE_PLACES.key(), testData(environment)));
        event.registerTest(id("hole_opens_and_grows"), new FunctionGameTestInstance(HOLE_OPENS_AND_GROWS.key(), testData(environment)));
        event.registerTest(id("shaft_sweep_clears"), new FunctionGameTestInstance(SHAFT_SWEEP_CLEARS.key(), testData(environment)));
        event.registerTest(id("hole_tick_cycle"), new FunctionGameTestInstance(HOLE_TICK_CYCLE.key(), testData(environment)));
        event.registerTest(id("content_loads"), new FunctionGameTestInstance(CONTENT_LOADS.key(), testData(environment)));
        event.registerTest(id("hole_event_trigger"), new FunctionGameTestInstance(HOLE_EVENT_TRIGGER.key(), testData(environment)));
    }

    private static TestData<Holder<TestEnvironmentDefinition<?>>> testData(Holder<TestEnvironmentDefinition<?>> environment) {
        // An empty arena with plenty of padding: each test builds what it needs.
        return new TestData<>(environment, Level.OVERWORLD, Identifier.withDefaultNamespace("empty"),
            100, 0, true, Rotation.NONE, false, 1, 1, false, 24);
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
        helper.assertTrue(ticks <= TheHole.EXPAND_INTERVAL_TICKS, "queue should drain within one interval, took " + ticks + " ticks");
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
            helper.assertTrue(ticks++ < 5 * TheHole.EXPAND_INTERVAL_TICKS, "two expansions should finish within "
                + 5 * TheHole.EXPAND_INTERVAL_TICKS + " ticks; radius is " + hole.holeRadiusX);
            boolean scanning = hole.scanPhase != TheHole.SCAN_NONE;
            int queued = hole.blocksToRemove.size();
            hole.tick(level);
            helper.assertFalse(scanning && hole.blocksToRemove.size() < queued, "blocks were removed while the scan was still running");
        }
        helper.assertTrue(ticks > 2 * TheHole.EXPAND_INTERVAL_TICKS, "each expansion should wait its interval, but two took " + ticks + " ticks");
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
