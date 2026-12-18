package com.opvi.theholekeepsgettingbigger;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.common.ModConfigSpec;
import org.jspecify.annotations.Nullable;

import java.util.List;

/**
 * The hole's settings, in {@code config/thehole-synced.toml} in the game folder, which is created with
 * the defaults below the first time a world loads. A copy in a world's {@code syncedconfig/} folder
 * overrides it for that world. Edits to the file apply while the game is running.
 */
@EventBusSubscriber(modid = TheHoleKeepsGettingBigger.MODID)
public final class HoleConfig {
    /**
     * The settings the hole runs with.
     *
     * @param stages the stages the hole stops at, smallest first: the loaded {@link HoleStages}, or none
     *               if the config turns them off
     * @param collapseBuilds whether blocks in the {@code thehole:built} tag hang on while something outside
     *                       the hole holds them up, and collapse once nothing does (see {@link HoleCollapse}),
     *                       rather than being eaten like terrain
     */
    public record Settings(int expandIntervalTicks, int fullyDugRadius, List<HoleStage> stages, boolean collapseBuilds) {
        public static final Settings DEFAULTS = new Settings(200, 128, List.of(), true);

        public Settings(int expandIntervalTicks, int fullyDugRadius, List<HoleStage> stages) {
            this(expandIntervalTicks, fullyDugRadius, stages, true);
        }
    }

    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    static final ModConfigSpec.IntValue EXPAND_INTERVAL_TICKS = BUILDER
        .comment("Ticks the hole waits between one expansion finishing and the next one starting (20 ticks = 1 second).")
        .defineInRange("expandIntervalTicks", Settings.DEFAULTS.expandIntervalTicks(), 1, 72000);

    static final ModConfigSpec.IntValue FULLY_DUG_RADIUS = BUILDER
        .comment(
            "Up to this radius the whole hole is dug out, loading any chunks it needs.",
            "Past it the hole keeps growing just the same, but it only digs chunks that are already loaded,",
            "and digs out every other chunk inside the hole the moment it loads. Players see the full-size",
            "hole wherever they go, without the server keeping thousands of chunks loaded.",
            "The whole hole up to this radius stays loaded while it grows: about 200 chunks at 128, 800 at 256.")
        .defineInRange("fullyDugRadius", Settings.DEFAULTS.fullyDugRadius(), 8, 4096);

    static final ModConfigSpec.BooleanValue STAGES_ENABLED = BUILDER
        .comment(
            "Whether the hole stops at its stages until the story moves on. The stages themselves are data",
            "files that ship with the mod (data/<namespace>/hole_stage/*.json). With this off the hole never stops.")
        .define("stagesEnabled", true);

    static final ModConfigSpec.BooleanValue COLLAPSE_BUILDS = BUILDER
        .comment(
            "Whether player builds in the hole's path hang on while they're held up. With this on, blocks in the",
            "thehole:built tag (planks, bricks, glass, ladders...) stay while they connect to solid ground outside",
            "the hole, and collapse into it once they don't. With it off, the hole eats them like everything else.")
        .define("collapseBuilds", true);

    public static final ModConfigSpec SPEC = BUILDER.build();

    /** Settings to use instead of the config file. Only for tests. */
    public static @Nullable Settings override;
    private static volatile @Nullable Settings cached;

    private HoleConfig() {}

    /** The settings in use: the config file's once it has loaded, otherwise the defaults. */
    public static Settings current() {
        if (override != null) return override;
        if (!SPEC.isLoaded()) return new Settings(Settings.DEFAULTS.expandIntervalTicks(), Settings.DEFAULTS.fullyDugRadius(), HoleStages.all(), true);
        Settings settings = cached;
        if (settings == null) {
            settings = new Settings(EXPAND_INTERVAL_TICKS.get(), FULLY_DUG_RADIUS.get(),
                STAGES_ENABLED.get() ? HoleStages.all() : List.of(), COLLAPSE_BUILDS.get());
            cached = settings;
        }
        return settings;
    }

    @SubscribeEvent
    static void onLoad(ModConfigEvent.Loading event) {
        if (event.getConfig().getSpec() == SPEC) invalidate();
    }

    @SubscribeEvent
    static void onReload(ModConfigEvent.Reloading event) {
        if (event.getConfig().getSpec() == SPEC) invalidate();
    }

    /** Forgets the cached settings, so the next {@link #current()} reads them afresh. */
    static void invalidate() {
        cached = null;
    }
}
