package com.opvi.theholekeepsgettingbigger;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * What happens to player builds in the hole's path.
 * <p>
 * The hole eats terrain, including terrain-like blocks players placed (dirt, cobblestone...). Blocks in the
 * {@code thehole:built} tag (planks, bricks, glass, ladders...) are never eaten directly. Instead, after each
 * growth step every connected group of them inside the hole is checked: it stays if any block in the group
 * touches solid ground outside the hole's radius (the walls, or the ground around the rim), or an
 * unbreakable block. Otherwise it collapses. The hole's floor doesn't count as support, since the hole is
 * about to eat it. So builds can hang off the walls, but nothing floats and nothing stands on the floor.
 * <p>
 * Near players a collapse is real: full blocks fall as falling blocks and the rest break apart. Far from
 * players the blocks are just removed.
 */
public final class HoleCollapse {
    public static final TagKey<Block> BUILT = TagKey.create(Registries.BLOCK,
        Identifier.fromNamespaceAndPath(TheHoleKeepsGettingBigger.MODID, "built"));

    /** A group bigger than this is assumed to be held up, rather than checking all of it. */
    static final int MAX_GROUP = 4096;
    /** Collapses within this many blocks of a player fall and break visibly. */
    static final double EFFECTS_RANGE = 96;
    /** Falling blocks and break effects per check, so a huge collapse can't flood the server with entities. */
    static final int MAX_FALLING = 256;
    static final int MAX_BREAK_EFFECTS = 512;

    /** Forces collapses to look seen (true) or unseen (false), whoever is nearby. Only for tests. */
    static @org.jspecify.annotations.Nullable Boolean effectsOverride;

    private HoleCollapse() {}

    public static boolean isBuilt(BlockState state) {
        return state.is(BUILT);
    }

    /**
     * Checks the groups of built blocks that the given blocks belong to, and collapses each one that
     * nothing outside the hole holds up. Returns how many blocks collapsed.
     */
    public static int settle(ServerLevel level, TheHole hole, Collection<BlockPos> candidates) {
        Set<BlockPos> seen = new HashSet<>();
        int[] budget = {MAX_FALLING, MAX_BREAK_EFFECTS};
        int collapsed = 0;
        for (BlockPos start : candidates) {
            if (seen.contains(start) || !isLoaded(level, start) || !isBuilt(level.getBlockState(start))) continue;
            List<BlockPos> group = new ArrayList<>();
            boolean held = false;
            ArrayDeque<BlockPos> queue = new ArrayDeque<>();
            queue.add(start);
            seen.add(start);
            while (!queue.isEmpty()) {
                BlockPos pos = queue.poll();
                group.add(pos);
                if (group.size() > MAX_GROUP) {
                    held = true;
                    break;
                }
                for (Direction direction : Direction.values()) {
                    BlockPos next = pos.relative(direction);
                    if (!isLoaded(level, next)) {
                        held = true; // can't see what's there: assume it holds
                        continue;
                    }
                    BlockState state = level.getBlockState(next);
                    if (isBuilt(state)) {
                        if (seen.add(next)) queue.add(next);
                    } else if (!held && holdsUp(level, hole, next, state)) {
                        held = true;
                    }
                }
            }
            seen.addAll(queue);
            if (!held) {
                collapse(level, group, budget);
                collapsed += group.size();
            }
        }
        return collapsed;
    }

    /** Whether a non-built block can hold a build up: solid ground outside the hole, or anything unbreakable. */
    static boolean holdsUp(ServerLevel level, TheHole hole, BlockPos pos, BlockState state) {
        if (state.isAir() || state.getCollisionShape(level, pos).isEmpty()) return false; // air, water, grass, torches...
        if (state.getDestroySpeed(level, pos) < 0) return true; // bedrock, and later the antenna
        return !hole.isInsideOutline(pos.getX(), pos.getZ());
    }

    private static void collapse(ServerLevel level, List<BlockPos> group, int[] budget) {
        BlockPos first = group.get(0);
        boolean seen = effectsOverride != null ? effectsOverride
            : level.hasNearbyAlivePlayer(first.getX() + 0.5, first.getY() + 0.5, first.getZ() + 0.5, EFFECTS_RANGE);
        // Bottom first, so each block has air under it by the time it falls.
        group.sort(Comparator.comparingInt(BlockPos::getY));
        for (BlockPos pos : group) {
            BlockState state = level.getBlockState(pos);
            if (!isBuilt(state)) continue; // went with something else already, like the other half of a door
            if (!seen) {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            } else if (budget[0] > 0 && !state.hasBlockEntity() && state.isCollisionShapeFullBlock(level, pos)
                    && level.getBlockState(pos.below()).getCollisionShape(level, pos.below()).isEmpty()) {
                FallingBlockEntity falling = FallingBlockEntity.fall(level, pos, state);
                falling.dropItem = false; // lands as rubble if it can, and leaves nothing behind if it can't
                budget[0]--;
            } else if (budget[1] > 0) {
                level.destroyBlock(pos, false);
                budget[1]--;
            } else {
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_ALL);
            }
        }
    }

    private static boolean isLoaded(ServerLevel level, BlockPos pos) {
        return level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) != null;
    }
}
