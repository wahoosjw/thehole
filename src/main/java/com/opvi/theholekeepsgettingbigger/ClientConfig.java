package com.opvi.theholekeepsgettingbigger;

import net.neoforged.neoforge.common.ModConfigSpec;

/**
 * Settings each player chooses for themselves, in {@code config/thehole-client.toml}, also editable
 * from the mod list's Config button.
 */
public final class ClientConfig {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();

    public static final ModConfigSpec.DoubleValue SCREEN_SHAKE = BUILDER
        .comment("How strongly the camera shakes when the hole rumbles: 1 is full strength, 0 turns it off.")
        .defineInRange("screenShake", 1.0, 0.0, 1.0);

    public static final ModConfigSpec SPEC = BUILDER.build();

    public static double screenShake() {
        return SPEC.isLoaded() ? SCREEN_SHAKE.get() : 1.0;
    }

    private ClientConfig() {}
}
