package com.opvi.theholekeepsgettingbigger;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import java.util.Optional;

import static net.minecraft.commands.Commands.literal;

@EventBusSubscriber(modid = TheHoleKeepsGettingBigger.MODID)
public class TheHoleEvents {
    /** Loaded from {@code data/thehole/structure/structure.nbt}. */
    public static final Identifier HOLE_TEMPLATE = Identifier.fromNamespaceAndPath(TheHoleKeepsGettingBigger.MODID, "structure");

    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level && level.dimension() == Level.OVERWORLD) {
            TheHole.get(level).tick(level);
        }
    }

    /**
     * Places a structure template with its minimum corner at {@code pos}.
     * Returns false if the template doesn't exist.
     */
    public static boolean placeTemplate(ServerLevel level, Identifier id, BlockPos pos) {
        // get() returns empty when the file is missing. getOrCreate() would instead cache and return an empty template.
        Optional<StructureTemplate> template = level.getStructureTemplateManager().get(id);
        if (template.isEmpty()) {
            return false;
        }
        // Vanilla's structure block and /place command pass the same position for both arguments.
        return template.get().placeInWorld(level, pos, pos, new StructurePlaceSettings(), level.getRandom(), Block.UPDATE_CLIENTS);
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();

        dispatcher.register(
            literal("makehole")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    ServerLevel level = ctx.getSource().getLevel();
                    if (level.dimension() != Level.OVERWORLD) {
                        ctx.getSource().sendFailure(Component.literal("The Hole can only open in the Overworld."));
                        return 0;
                    }
                    TheHole hole = TheHole.get(level);
                    if (hole.holeGenerated) {
                        ctx.getSource().sendFailure(Component.literal("The Hole already exists in this world!"));
                        return 0;
                    }
                    BlockPos pos = player.blockPosition();
                    hole.generateHole(level, pos.getX(), pos.getZ());
                    ctx.getSource().sendSuccess(() -> Component.literal("The Hole has opened."), false);
                    return 1;
                })
        );

        dispatcher.register(
            literal("leveluphole")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .executes(ctx -> {
                    // The Hole lives in the Overworld, wherever the command is run from.
                    ServerLevel level = ctx.getSource().getServer().overworld();
                    TheHole hole = TheHole.get(level);
                    if (!hole.holeGenerated) {
                        ctx.getSource().sendFailure(Component.literal("The Hole hasn't opened yet."));
                        return 0;
                    }
                    if (!hole.levelUpHole(level)) {
                        ctx.getSource().sendFailure(Component.literal("No handler exists for level " + (hole.holeLevel + 1) + ". The Hole did not level up."));
                        return 0;
                    }
                    ctx.getSource().sendSuccess(() -> Component.literal("The Hole leveled up to " + hole.holeLevel + "!"), false);
                    return 1;
                })
        );

        dispatcher.register(
            literal("placeholetemplate")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    ServerLevel level = ctx.getSource().getLevel();
                    // 25 blocks in front of the player, at their feet level
                    Vec3 look = player.getLookAngle();
                    BlockPos targetPos = player.blockPosition().offset((int) Math.round(look.x * 25), 0, (int) Math.round(look.z * 25));

                    if (!placeTemplate(level, HOLE_TEMPLATE, targetPos)) {
                        ctx.getSource().sendFailure(Component.literal("Could not find structure " + HOLE_TEMPLATE + " (expected at data/thehole/structure/structure.nbt)"));
                        return 0;
                    }
                    ctx.getSource().sendSuccess(() -> Component.literal("Placed " + HOLE_TEMPLATE + " at " + targetPos.toShortString()), false);
                    return 1;
                })
        );
    }
}
