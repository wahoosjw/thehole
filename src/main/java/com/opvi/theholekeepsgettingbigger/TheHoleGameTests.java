package com.opvi.theholekeepsgettingbigger;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.FunctionGameTestInstance;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.gametest.framework.TestData;
import net.minecraft.gametest.framework.TestEnvironmentDefinition;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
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

    @SubscribeEvent
    public static void registerTests(RegisterGameTestsEvent event) {
        Holder<TestEnvironmentDefinition<?>> environment = event.registerEnvironment(id("default"));
        event.registerTest(id("structure_places"), new FunctionGameTestInstance(STRUCTURE_PLACES.key(), testData(environment)));
        event.registerTest(id("hole_opens_and_grows"), new FunctionGameTestInstance(HOLE_OPENS_AND_GROWS.key(), testData(environment)));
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
        StructureTemplate template = level.getStructureTemplateManager().get(TheHoleEvents.HOLE_TEMPLATE).orElse(null);
        helper.assertTrue(template != null, TheHoleEvents.HOLE_TEMPLATE + " was not found");
        helper.assertValueEqual(template.getSize(), new Vec3i(9, 12, 13), "template size");

        BlockPos origin = helper.absolutePos(new BlockPos(2, 1, 2));
        BlockPos corner = origin.offset(8, 11, 12);
        for (BlockPos pos : BlockPos.betweenClosed(origin, corner)) {
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        }
        helper.assertTrue(TheHoleEvents.placeTemplate(level, TheHoleEvents.HOLE_TEMPLATE, origin), "placeTemplate returned false");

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
        helper.assertFalse(hole.blocksToRemove.isEmpty(), "expansion should queue blocks");
        helper.assertFalse(hole.blocksToRemove.contains(bedrock), "bedrock should never be queued");

        // The saved form loads back to the same hole.
        Tag saved = TheHole.CODEC.encodeStart(NbtOps.INSTANCE, hole).getOrThrow();
        TheHole loaded = TheHole.CODEC.parse(NbtOps.INSTANCE, saved).getOrThrow();
        helper.assertValueEqual(loaded.holeRadiusX, hole.holeRadiusX, "loaded radius");
        helper.assertValueEqual(loaded.center(), hole.center(), "loaded centre");
        helper.assertValueEqual(loaded.blocksPerTick, hole.blocksPerTick, "loaded blocksPerTick");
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

    private static void assertAir(GameTestHelper helper, BlockPos absolutePos, String what) {
        assertBlock(helper, absolutePos, Blocks.AIR, what);
    }

    private static void assertBlock(GameTestHelper helper, BlockPos absolutePos, Block expected, String what) {
        Block actual = helper.getLevel().getBlockState(absolutePos).getBlock();
        helper.assertTrue(actual == expected, what + ": expected " + expected + " but found " + actual + " at " + absolutePos.toShortString());
    }
}
