package com.opvi.theholekeepsgettingbigger;

import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.fml.event.config.ModConfigEvent;
import net.neoforged.neoforge.common.ModConfigSpec;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

/**
 * The hole's settings, in {@code config/thehole-synced.toml} in the game folder, which is created with
 * the defaults below the first time a world loads. A copy in a world's {@code syncedconfig/} folder
 * overrides it for that world. Edits to the file apply while the game is running.
 */
@EventBusSubscriber(modid = TheHoleKeepsGettingBigger.MODID)
public final class HoleConfig {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Pattern FLAG = Pattern.compile("[a-z0-9_.-]+");

    /**
     * The hole stops growing once its radius reaches {@code radius}, and carries on only after every
     * story flag in {@code flags} has been set.
     */
    public record Stop(int radius, List<String> flags) {}

    public record Settings(int expandIntervalTicks, int fullyDugRadius, List<Stop> stops) {
        public static final Settings DEFAULTS = new Settings(200, 128, List.of(new Stop(16, List.of("example"))));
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

    static final ModConfigSpec.ConfigValue<List<? extends String>> STOPS = BUILDER
        .comment(
            "Sizes where the hole stops growing until story flags are set. Each entry is",
            "\"<radius>: <flag>, <flag>, ...\": the hole stops at that radius and carries on once every listed",
            "flag is set. Flags are set with /thehole flag set <flag>, from Java with TheHole#setFlag, or by an",
            "advancement whose reward runs a function containing that command. Flag names use a-z, 0-9, _ . -",
            "For a permanent maximum size, list a flag that nothing sets.")
        .defineListAllowEmpty("stops", Settings.DEFAULTS.stops().stream().map(HoleConfig::format).toList(),
            () -> "32: new_flag", HoleConfig::isValidStop);

    public static final ModConfigSpec SPEC = BUILDER.build();

    /** Settings to use instead of the config file. Only for tests. */
    public static @Nullable Settings override;
    private static volatile @Nullable Settings cached;

    private HoleConfig() {}

    /** The settings in use: the config file's once it has loaded, otherwise the defaults. */
    public static Settings current() {
        if (override != null) return override;
        if (!SPEC.isLoaded()) return Settings.DEFAULTS;
        Settings settings = cached;
        if (settings == null) {
            settings = new Settings(EXPAND_INTERVAL_TICKS.get(), FULLY_DUG_RADIUS.get(), parseStops(STOPS.get()));
            cached = settings;
        }
        return settings;
    }

    @SubscribeEvent
    static void onLoad(ModConfigEvent.Loading event) {
        if (event.getConfig().getSpec() == SPEC) cached = null;
    }

    @SubscribeEvent
    static void onReload(ModConfigEvent.Reloading event) {
        if (event.getConfig().getSpec() == SPEC) cached = null;
    }

    private static boolean isValidStop(Object entry) {
        return entry instanceof String text && parseStop(text) != null;
    }

    /** Parses {@code "16: flag_a, flag_b"}. Returns null if the text isn't a valid stop. */
    public static @Nullable Stop parseStop(String text) {
        int colon = text.indexOf(':');
        if (colon < 0) return null;
        int radius;
        try {
            radius = Integer.parseInt(text.substring(0, colon).trim());
        } catch (NumberFormatException e) {
            return null;
        }
        if (radius < 1) return null;
        List<String> flags = new ArrayList<>();
        for (String flag : text.substring(colon + 1).split(",")) {
            flag = flag.trim();
            if (!FLAG.matcher(flag).matches()) return null;
            flags.add(flag);
        }
        return new Stop(radius, List.copyOf(flags));
    }

    /** Parses a list of stops, skipping (and logging) any that aren't valid, sorted smallest first. */
    public static List<Stop> parseStops(List<? extends String> entries) {
        List<Stop> stops = new ArrayList<>();
        for (String entry : entries) {
            Stop stop = parseStop(entry);
            if (stop == null) {
                LOGGER.warn("Ignoring hole stop \"{}\": expected \"<radius>: <flag>, <flag>, ...\"", entry);
            } else {
                stops.add(stop);
            }
        }
        stops.sort(Comparator.comparingInt(Stop::radius));
        return List.copyOf(stops);
    }

    public static boolean isValidFlag(String flag) {
        return FLAG.matcher(flag).matches();
    }

    static String format(Stop stop) {
        return stop.radius() + ": " + String.join(", ", stop.flags());
    }
}
