package com.opvi.theholekeepsgettingbigger;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;

import java.util.Queue;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Keeps track of which Overworld chunks are loaded, since Minecraft has no public way to list them.
 * The hole uses it once it has grown past its fully dug radius, to dig only chunks that are loaded
 * and to catch up on each chunk as it loads.
 * <p>
 * Chunk load events can fire off the main thread, so both collections are thread-safe.
 */
@EventBusSubscriber(modid = TheHoleKeepsGettingBigger.MODID)
public final class LoadedChunks {
    /** Packed positions ({@link net.minecraft.world.level.ChunkPos#pack()}) of the loaded Overworld chunks. */
    private static final Set<Long> LOADED = ConcurrentHashMap.newKeySet();
    /** Chunks loaded since the hole last looked, oldest first. */
    private static final Queue<Long> NEWLY_LOADED = new ConcurrentLinkedQueue<>();

    private LoadedChunks() {}

    public static boolean isLoaded(long chunkPos) {
        return LOADED.contains(chunkPos);
    }

    /** A copy of the loaded chunk positions. */
    public static long[] snapshot() {
        return LOADED.stream().mapToLong(Long::longValue).toArray();
    }

    /** Returns the next chunk loaded since the last call, or null when there are none. */
    public static Long pollNewlyLoaded() {
        return NEWLY_LOADED.poll();
    }

    @SubscribeEvent
    static void onChunkLoad(ChunkEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level && level.dimension() == Level.OVERWORLD) {
            long pos = event.getChunk().getPos().pack();
            LOADED.add(pos);
            NEWLY_LOADED.add(pos);
        }
    }

    @SubscribeEvent
    static void onChunkUnload(ChunkEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level && level.dimension() == Level.OVERWORLD) {
            LOADED.remove(event.getChunk().getPos().pack());
        }
    }

    @SubscribeEvent
    static void onLevelUnload(LevelEvent.Unload event) {
        if (event.getLevel() instanceof ServerLevel level && level.dimension() == Level.OVERWORLD) {
            LOADED.clear();
            NEWLY_LOADED.clear();
        }
    }
}
