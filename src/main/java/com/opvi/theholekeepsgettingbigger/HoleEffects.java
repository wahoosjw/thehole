package com.opvi.theholekeepsgettingbigger;

import com.opvi.theholekeepsgettingbigger.content.ModSounds;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.SectionPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import org.jspecify.annotations.Nullable;

/**
 * The rumbles the hole makes at big moments: a sound, a camera shake (see {@code client/ClientShake}),
 * and dust and crumbling rock along the rim near each player, all following the same strength curve.
 * Start one with {@link TheHole#startEffect}, or try them with {@code /thehole effect open|resume}.
 * <p>
 * Players feel an effect more the closer they are to the hole's rim, wherever that is: a huge hole's
 * centre can be thousands of blocks away while its edge is right under your feet.
 */
@EventBusSubscriber(modid = TheHoleKeepsGettingBigger.MODID)
public final class HoleEffects {
    /** Particles only spawn along the part of the rim within this many blocks of a player. */
    private static final int PARTICLE_RANGE = 48;

    public enum Kind {
        /** The ground gives way: everything at once, then a long collapse. */
        OPEN(ModSounds.HOLE_OPEN, 80, 96, 0f) {
            @Override
            public float envelope(float tick) {
                return tick < 1 ? tick : (float) Math.exp(-tick / 22.0);
            }
        },
        /**
         * The hole lurches back into motion after a stop: a groan that builds for nearly two seconds,
         * a heavy lurch, then settling. Felt everywhere in the Overworld, at least faintly: it's a story beat.
         */
        RESUME(ModSounds.HOLE_RESUME, 100, 160, 0.3f) {
            @Override
            public float envelope(float tick) {
                if (tick < LURCH_TICK) {
                    float build = tick / LURCH_TICK;
                    return 0.35f * build * build;
                }
                return (float) Math.exp(-(tick - LURCH_TICK) / 24.0);
            }
        };

        /** When the lurch lands in the resume sound (1.8 s), so the shake and the dust hit with it. */
        static final float LURCH_TICK = 36;

        private final Holder<SoundEvent> sound;
        private final int durationTicks;
        private final int reach;
        private final float minStrength;

        Kind(Holder<SoundEvent> sound, int durationTicks, int reach, float minStrength) {
            this.sound = sound;
            this.durationTicks = durationTicks;
            this.reach = reach;
            this.minStrength = minStrength;
        }

        /** How strong the effect is {@code tick} ticks after it starts, from 0 to 1. Shared by the particles and the shake. */
        public abstract float envelope(float tick);

        public int durationTicks() {
            return durationTicks;
        }

        /** How strongly a player this many blocks from the rim feels it, from 0 to 1. */
        public float strengthAt(double blocksFromRim) {
            return Math.max(minStrength, (float) Math.max(0, 1 - blocksFromRim / reach));
        }
    }

    /** Tells a client to shake its camera. */
    public record ShakePayload(int kind, float strength) implements CustomPacketPayload {
        public static final Type<ShakePayload> TYPE = new Type<>(Identifier.fromNamespaceAndPath(TheHoleKeepsGettingBigger.MODID, "shake"));
        public static final StreamCodec<ByteBuf, ShakePayload> STREAM_CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, ShakePayload::kind, ByteBufCodecs.FLOAT, ShakePayload::strength, ShakePayload::new);

        public Kind effect() {
            return Kind.values()[Mth.clamp(kind, 0, Kind.values().length - 1)];
        }

        @Override
        public Type<ShakePayload> type() {
            return TYPE;
        }
    }

    @SubscribeEvent
    static void registerPayloads(RegisterPayloadHandlersEvent event) {
        // The client side handles it in client/ClientShake.
        event.registrar("1").playToClient(ShakePayload.TYPE, ShakePayload.STREAM_CODEC);
    }

    /** Plays the sound and starts the shake for every player in range. The particles follow in {@link #step}. */
    static void start(ServerLevel level, TheHole hole, Kind kind) {
        long seed = level.getRandom().nextLong();
        for (ServerPlayer player : level.players()) {
            if (player.connection == null) continue; // fake players some mods (and tests) use
            double fromRim = blocksFromRim(hole, player.getX(), player.getZ());
            float strength = kind.strengthAt(fromRim);
            if (strength <= 0) continue;

            // Play it a few blocks from the player, towards the rim, so it comes from the hole's
            // direction and is loud however big the hole is.
            double dx = player.getX() - (hole.holeX + 0.5);
            double dz = player.getZ() - (hole.holeZ + 0.5);
            double fromCentre = Math.max(1e-3, Math.hypot(dx, dz));
            double towardsRim = (fromCentre > hole.radius() ? -1 : 1) * Math.min(fromRim, 6);
            double x = player.getX() + dx / fromCentre * towardsRim;
            double z = player.getZ() + dz / fromCentre * towardsRim;
            player.connection.send(new ClientboundSoundPacket(kind.sound, SoundSource.BLOCKS, x, player.getEyeY(), z,
                0.4f + 0.6f * strength, 0.95f + 0.1f * level.getRandom().nextFloat(), seed));

            if (player.connection.hasChannel(ShakePayload.TYPE)) {
                PacketDistributor.sendToPlayer(player, new ShakePayload(kind.ordinal(), strength));
            }
            if (kind == Kind.OPEN && fromRim <= PARTICLE_RANGE) {
                openingBurst(level, hole, player);
            }
        }
    }

    /** The moment the ground gives way: debris thrown up out of the pit and dust billowing from it. */
    private static void openingBurst(ServerLevel level, TheHole hole, ServerPlayer player) {
        RandomSource random = level.getRandom();
        for (int i = 0; i < 24; i++) {
            rimBurst(level, hole, Kind.OPEN, player, random, 1f);
        }
        BlockState ground = rimBlock(level, hole, player);
        double spread = Math.max(1, hole.radius() * 0.5);
        if (ground != null) {
            level.sendParticles(player, new BlockParticleOption(ParticleTypes.BLOCK, ground), true, false,
                hole.holeX + 0.5, hole.holeY + 0.5, hole.holeZ + 0.5, 80, spread, 0.5, spread, 0.4);
        }
        level.sendParticles(player, ParticleTypes.CAMPFIRE_COSY_SMOKE, true, false,
            hole.holeX + 0.5, hole.holeY - 1, hole.holeZ + 0.5, 10, spread, 0.5, spread, 0.02);
        level.sendParticles(player, ParticleTypes.DUST_PLUME, true, false,
            hole.holeX + 0.5, hole.holeY + 0.5, hole.holeZ + 0.5, 30, spread, 0.3, spread, 0.05);
    }

    /** The solid ground on the rim nearest the player (not grass or leaf litter on top), or null if that part of the rim isn't loaded. */
    private static @Nullable BlockState rimBlock(ServerLevel level, TheHole hole, ServerPlayer player) {
        double angle = Math.atan2(player.getZ() - hole.holeZ, player.getX() - hole.holeX);
        int x = hole.holeX + (int) Math.round(Math.cos(angle) * (hole.holeRadiusX + 1));
        int z = hole.holeZ + (int) Math.round(Math.sin(angle) * (hole.holeRadiusZ + 1));
        LevelChunk chunk = level.getChunkSource().getChunkNow(SectionPos.blockToSectionCoord(x), SectionPos.blockToSectionCoord(z));
        if (chunk == null) return null;
        BlockState state = chunk.getBlockState(new BlockPos(x, chunk.getHeight(Heightmap.Types.OCEAN_FLOOR, x & 15, z & 15), z));
        return state.isAir() ? null : state;
    }

    /** Spawns this tick's particles. Returns false once the effect is over. */
    static boolean step(ServerLevel level, TheHole hole, Kind kind, int tick) {
        if (tick >= kind.durationTicks()) return false;
        if (tick % 2 != 0) return true;
        float intensity = kind.envelope(tick);
        if (intensity < 0.05f) return true;
        RandomSource random = level.getRandom();
        for (ServerPlayer player : level.players()) {
            if (player.connection == null || blocksFromRim(hole, player.getX(), player.getZ()) > PARTICLE_RANGE) continue;
            // A heavy burst as the resume's lurch lands, then steady crumbling that fades with the rumble.
            boolean lurch = kind == Kind.RESUME && tick == (int) Kind.LURCH_TICK;
            int bursts = Mth.ceil((lurch ? 40 : 12) * intensity);
            for (int i = 0; i < bursts; i++) {
                rimBurst(level, hole, kind, player, random, intensity);
            }
        }
        return true;
    }

    /** Crumbling rock and falling dust at a random point on the rim near the player. */
    private static void rimBurst(ServerLevel level, TheHole hole, Kind kind, ServerPlayer player, RandomSource random, float intensity) {
        double playerAngle = Math.atan2(player.getZ() - hole.holeZ, player.getX() - hole.holeX);
        double spread = Math.min(Math.PI, (double) PARTICLE_RANGE / Math.max(1, hole.radius()));
        double angle = playerAngle + (random.nextDouble() * 2 - 1) * spread;
        double cos = Math.cos(angle);
        double sin = Math.sin(angle);
        int x = hole.holeX + (int) Math.round(cos * (hole.holeRadiusX + 1));
        int z = hole.holeZ + (int) Math.round(sin * (hole.holeRadiusZ + 1));
        LevelChunk chunk = level.getChunkSource().getChunkNow(SectionPos.blockToSectionCoord(x), SectionPos.blockToSectionCoord(z));
        if (chunk == null) return;
        // The top solid block: crumbs of dirt and stone, not of the grass or leaf litter lying on it.
        int top = chunk.getHeight(Heightmap.Types.OCEAN_FLOOR, x & 15, z & 15);
        BlockState rim = chunk.getBlockState(new BlockPos(x, top, z));
        if (rim.isAir()) return;

        // Bits of the rim breaking off, and dust pouring down the wall below it.
        level.sendParticles(player, new BlockParticleOption(ParticleTypes.BLOCK, rim), true, false,
            x + 0.5, top + 1.0, z + 0.5, Mth.ceil(10 * intensity), 0.6, 0.2, 0.6, 0.2);
        level.sendParticles(player, new BlockParticleOption(ParticleTypes.FALLING_DUST, rim), true, false,
            x + 0.5 - cos * 1.2, top - random.nextInt(6), z + 0.5 - sin * 1.2, 3, 0.5, 1.5, 0.5, 0.0);
        if (random.nextFloat() < 0.3f * intensity) {
            level.sendParticles(player, ParticleTypes.DUST_PLUME, true, false, x + 0.5, top + 1.2, z + 0.5, 2, 0.8, 0.3, 0.8, 0.02);
        }
        // When it opens, a column of dust rises out of the pit.
        if (kind == Kind.OPEN && random.nextFloat() < 0.4f * intensity) {
            level.sendParticles(player, ParticleTypes.CAMPFIRE_COSY_SMOKE, true, false,
                x + 0.5 - cos * 3, top - 2, z + 0.5 - sin * 3, 1, 1.0, 0.5, 1.0, 0.01);
        }
    }

    /** How far (x, z) is from the hole's rim, inside or outside it. */
    static double blocksFromRim(TheHole hole, double x, double z) {
        return Math.abs(Math.hypot(x - (hole.holeX + 0.5), z - (hole.holeZ + 0.5)) - hole.radius());
    }

    private HoleEffects() {}
}
