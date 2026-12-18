package com.opvi.theholekeepsgettingbigger;

import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.serialization.Codec;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.level.gamerules.GameRule;
import net.minecraft.world.level.gamerules.GameRuleCategory;
import net.minecraft.world.level.gamerules.GameRuleType;
import net.minecraft.world.level.gamerules.GameRuleTypeVisitor;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * The mod's game rules. Unlike the config file, these are saved with each world, and can be set on the
 * Create World screen (More > Game Rules) or with {@code /gamerule}.
 */
public final class HoleGameRules {
    public static final DeferredRegister<GameRule<?>> RULES = DeferredRegister.create(Registries.GAME_RULE, TheHoleKeepsGettingBigger.MODID);

    /**
     * {@code thehole:hole_enabled}: whether the hole opens at dawn and grows in this world. Turn it off in
     * worlds used for building, so the hole never eats what's built there. {@code /makehole} still opens
     * one, which then stays the size it opened at until the rule is turned back on.
     */
    public static final DeferredHolder<GameRule<?>, GameRule<Boolean>> HOLE_ENABLED = RULES.register("hole_enabled",
        () -> new GameRule<>(GameRuleCategory.MISC, GameRuleType.BOOL, BoolArgumentType.bool(), GameRuleTypeVisitor::visitBoolean,
            Codec.BOOL, enabled -> enabled ? 1 : 0, true, FeatureFlagSet.of()));

    public static boolean holeEnabled(ServerLevel level) {
        return level.getGameRules().get(HOLE_ENABLED.get());
    }

    private HoleGameRules() {}
}
