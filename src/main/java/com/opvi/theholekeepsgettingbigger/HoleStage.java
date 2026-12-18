package com.opvi.theholekeepsgettingbigger;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.resources.Identifier;
import net.minecraft.util.ExtraCodecs;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * A size where the hole stops growing until the story moves on, loaded from
 * {@code data/<namespace>/hole_stage/<name>.json}. See {@link HoleStages} and the README for the format.
 *
 * @param id               the file's id, e.g. {@code thehole:example} for {@code data/thehole/hole_stage/example.json}
 * @param radius           the hole stops when it reaches this radius
 * @param requires         story flags that must all be set for the hole to carry on
 * @param hint             shown by {@code /thehole status} while the hole waits here
 * @param onStop           a function run when the hole stops here
 * @param onResume         a function run when the hole carries on from here
 * @param intervalTicks    once past this stage, the time between expansions, instead of the config's
 * @param resumeAfterTicks the hole carries on after waiting this long, even if the flags aren't set.
 *                         With no {@code requires} either, the stage is a timed pause; with neither, the
 *                         hole stops here for good.
 */
public record HoleStage(
    Identifier id,
    int radius,
    List<String> requires,
    Optional<Component> hint,
    Optional<Identifier> onStop,
    Optional<Identifier> onResume,
    Optional<Integer> intervalTicks,
    Optional<Integer> resumeAfterTicks
) {
    private static final Pattern FLAG = Pattern.compile("[a-z0-9_.-]+");
    private static final Identifier UNNAMED = Identifier.fromNamespaceAndPath(TheHoleKeepsGettingBigger.MODID, "unnamed");

    public static final Codec<String> FLAG_CODEC = Codec.STRING.validate(flag -> isValidFlag(flag)
        ? DataResult.success(flag)
        : DataResult.error(() -> "Invalid story flag \"" + flag + "\": flag names use only a-z, 0-9, _ . and -"));

    /** The JSON format. The id isn't in the file: {@link HoleStages} fills it in from the file's path. */
    public static final Codec<HoleStage> CODEC = RecordCodecBuilder.create(instance -> instance.group(
        ExtraCodecs.POSITIVE_INT.fieldOf("radius").forGetter(HoleStage::radius),
        FLAG_CODEC.listOf().optionalFieldOf("requires", List.of()).forGetter(HoleStage::requires),
        ComponentSerialization.CODEC.optionalFieldOf("hint").forGetter(HoleStage::hint),
        Identifier.CODEC.optionalFieldOf("on_stop").forGetter(HoleStage::onStop),
        Identifier.CODEC.optionalFieldOf("on_resume").forGetter(HoleStage::onResume),
        Codec.intRange(1, 72000).optionalFieldOf("interval_ticks").forGetter(HoleStage::intervalTicks),
        ExtraCodecs.POSITIVE_INT.optionalFieldOf("resume_after_ticks").forGetter(HoleStage::resumeAfterTicks)
    ).apply(instance, (radius, requires, hint, onStop, onResume, interval, resumeAfter) ->
        new HoleStage(UNNAMED, radius, requires, hint, onStop, onResume, interval, resumeAfter)));

    public HoleStage {
        requires = List.copyOf(requires);
    }

    /** A stage with only a radius and flags, for tests and code. Its id is {@code thehole:<name>}. */
    public static HoleStage of(String name, int radius, String... requires) {
        return new HoleStage(Identifier.fromNamespaceAndPath(TheHoleKeepsGettingBigger.MODID, name), radius, List.of(requires),
            Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    public HoleStage withId(Identifier newId) {
        return new HoleStage(newId, radius, requires, hint, onStop, onResume, intervalTicks, resumeAfterTicks);
    }

    /** Whether the story has moved on far enough for the hole to carry on: it needs flags, and all of them are set. */
    public boolean flagsSet(Collection<String> storyFlags) {
        return !requires.isEmpty() && storyFlags.containsAll(requires);
    }

    /** The flags in {@link #requires} that aren't set yet. */
    public List<String> missingFlags(Collection<String> storyFlags) {
        return requires.stream().filter(flag -> !storyFlags.contains(flag)).toList();
    }

    public static boolean isValidFlag(String flag) {
        return FLAG.matcher(flag).matches();
    }
}
