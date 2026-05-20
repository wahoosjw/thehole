package com.opvi.theholekeepsgettingbigger;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.logging.LogUtils;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import org.slf4j.Logger;

import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;

import java.util.Iterator;

import static net.minecraft.commands.Commands.literal;

@EventBusSubscriber(modid = TheHoleKeepsGettingBigger.MODID)
public class TheHoleEvents {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static int HOLE_EXPAND_INTERVAL_TICKS = 200;

    @SubscribeEvent
    public static void onWorldTick(LevelTickEvent.Post event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        if (!level.dimension().equals(Level.OVERWORLD)) return;
        TheHole myHole = TheHole.get(level);

        int ticksLeft = HOLE_EXPAND_INTERVAL_TICKS - myHole.tickCounter;
        int blocksInQueue = myHole.blocksToRemove.size();
        int blocksPerTick = 1;
        if (ticksLeft > 0) {
            blocksPerTick = Math.max(1, blocksInQueue / ticksLeft);
        }
        for (int i = 0; i < blocksPerTick && !myHole.blocksToRemove.isEmpty(); i++) {
            Iterator<BlockPos> iter = myHole.blocksToRemove.iterator();
            BlockPos pos = iter.next();
            iter.remove();
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
        }

        if (myHole.blocksToRemove.isEmpty() && myHole.HoleGenerated && myHole.needsShaftClear) {
            LOGGER.info("Clearing shaft...");
            myHole.clearShaft(level);
            myHole.needsShaftClear = false;
            myHole.setDirty();
            myHole.tickCounter = 0;
        }

        if (myHole.blocksToRemove.isEmpty() && myHole.HoleGenerated && !myHole.needsShaftClear) {
            myHole.tickCounter++;
            if (myHole.tickCounter >= HOLE_EXPAND_INTERVAL_TICKS) {
                myHole.expandHole(level);
                myHole.setDirty();
                myHole.needsShaftClear = true;
                myHole.tickCounter = 0;
            }
        }

        long time = level.getDayTime();
        if (time % 24000L == 0 && !myHole.HoleGenerated) {
            LOGGER.info("Generating The Hole...");
            BlockPos origin = level.players().isEmpty()
                ? level.getSharedSpawnPos()
                : level.players().get(0).blockPosition();
            myHole.generateHole(level, origin.getX(), origin.getY(), origin.getZ());
            myHole.HoleGenerated = true;
            myHole.setDirty();
        }
    }

    @SubscribeEvent
    public static void onRegisterCommands(RegisterCommandsEvent event) {
        CommandDispatcher<CommandSourceStack> dispatcher = event.getDispatcher();

        dispatcher.register(
            literal("makehole")
                .requires(cs -> cs.hasPermission(2))
                .executes(ctx -> {
                    ServerLevel level = ctx.getSource().getLevel();
                    TheHole myHole = TheHole.get(level);
                    if (myHole.HoleGenerated) {
                        ctx.getSource().sendFailure(Component.literal("The Hole already exists in this world!"));
                        return 0;
                    }
                    BlockPos pos = ctx.getSource().getPlayerOrException().blockPosition();
                    myHole.generateHole(level, pos.getX(), pos.getY(), pos.getZ());
                    myHole.HoleGenerated = true;
                    myHole.setDirty();
                    ctx.getSource().sendSuccess(() -> Component.literal("The Hole has opened."), false);
                    return 1;
                })
        );

        dispatcher.register(
            literal("leveluphole")
                .requires(cs -> cs.hasPermission(2))
                .executes(ctx -> {
                    ServerLevel level = ctx.getSource().getLevel();
                    TheHole myHole = TheHole.get(level);
                    boolean success = myHole.levelUpHole(level);
                    if (success) {
                        myHole.setDirty();
                        ctx.getSource().sendSuccess(() -> Component.literal("The Hole leveled up to " + myHole.holeLevel + "!"), false);
                        return 1;
                    } else {
                        ctx.getSource().sendFailure(Component.literal("No handler exists for level " + (myHole.holeLevel + 1) + ". The Hole did not level up."));
                        return 0;
                    }
                })
        );

        dispatcher.register(
            literal("placeholetemplate")
                .requires(cs -> cs.hasPermission(2))
                .executes(ctx -> {
                    ServerLevel level = ctx.getSource().getLevel();
                    BlockPos playerPos = ctx.getSource().getPlayerOrException().blockPosition();
                    var look = ctx.getSource().getPlayerOrException().getLookAngle();
                    int dx = (int) Math.round(look.x * 25);
                    int dz = (int) Math.round(look.z * 25);
                    BlockPos targetPos = playerPos.offset(dx, 0, dz);

                    var structureManager = level.getStructureManager();
                    var id = ResourceLocation.fromNamespaceAndPath("thehole", "structure");
                    var templateOpt = structureManager.get(id);
                    if (templateOpt.isEmpty()) {
                        ctx.getSource().sendFailure(Component.literal("Could not find structure.nbt!"));
                        return 0;
                    }
                    templateOpt.get().placeInWorld(
                        level,
                        targetPos,
                        BlockPos.ZERO,
                        new net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings(),
                        level.random,
                        2
                    );
                    ctx.getSource().sendSuccess(() -> Component.literal("Placed structure.nbt at " + targetPos), false);
                    return 1;
                })
        );
    }
}
