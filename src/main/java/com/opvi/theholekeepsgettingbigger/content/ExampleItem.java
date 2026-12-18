package com.opvi.theholekeepsgettingbigger.content;

import com.opvi.theholekeepsgettingbigger.TheHole;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.Level;

/**
 * EXAMPLE: right-click to see how far away The Hole is. Shows how to give an item its own behaviour
 * by overriding methods from {@link Item}.
 */
public class ExampleItem extends Item {
    public ExampleItem(Properties properties) {
        super(properties);
    }

    @Override
    public InteractionResult use(Level level, Player player, InteractionHand hand) {
        // use() runs on both the client and the server; game logic belongs on the server.
        if (level instanceof ServerLevel serverLevel) {
            TheHole hole = TheHole.get(serverLevel.getServer().overworld());
            Component message;
            if (!hole.holeGenerated) {
                message = Component.literal("The Hole hasn't opened yet.");
            } else if (level.dimension() != Level.OVERWORLD) {
                message = Component.literal("The Hole is in the Overworld.");
            } else {
                int distance = (int) Math.sqrt(player.blockPosition().distSqr(hole.center()));
                message = Component.literal("The Hole is " + distance + " blocks away (radius " + hole.holeRadiusX + ").");
            }
            player.sendOverlayMessage(message);
            player.getCooldowns().addCooldown(player.getItemInHand(hand), 20);
        }
        return InteractionResult.SUCCESS;
    }
}
