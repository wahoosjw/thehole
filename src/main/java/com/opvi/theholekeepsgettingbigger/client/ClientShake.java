package com.opvi.theholekeepsgettingbigger.client;

import com.opvi.theholekeepsgettingbigger.ClientConfig;
import com.opvi.theholekeepsgettingbigger.HoleEffects;
import com.opvi.theholekeepsgettingbigger.TheHoleKeepsGettingBigger;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ViewportEvent;
import net.neoforged.neoforge.client.network.event.RegisterClientPayloadHandlersEvent;
import org.jspecify.annotations.Nullable;

/**
 * Shakes the camera when the server says the hole is rumbling ({@link HoleEffects.ShakePayload}),
 * following the effect's strength curve so it lines up with the sound and the particles.
 */
@EventBusSubscriber(modid = TheHoleKeepsGettingBigger.MODID, value = Dist.CLIENT)
public final class ClientShake {
    /** The biggest the shake gets, in degrees of camera turn. */
    private static final float MAX_DEGREES = 1.6f;

    private static HoleEffects.@Nullable Kind kind;
    private static float strength;
    private static long startMillis;
    private static float phase;

    @SubscribeEvent
    static void registerHandlers(RegisterClientPayloadHandlersEvent event) {
        event.register(HoleEffects.ShakePayload.TYPE, (payload, context) -> {
            kind = payload.effect();
            strength = payload.strength();
            startMillis = Util.getMillis();
            phase = (float) (Math.random() * 100);
        });
    }

    @SubscribeEvent
    static void shakeCamera(ViewportEvent.ComputeCameraAngles event) {
        HoleEffects.Kind current = kind;
        if (current == null) return;
        float tick = (Util.getMillis() - startMillis) / 50f;
        if (tick > current.durationTicks()) {
            kind = null;
            return;
        }
        float amount = current.envelope(tick) * strength * (float) ClientConfig.screenShake() * MAX_DEGREES;
        if (amount <= 0.01f) return;
        float t = tick + phase;
        event.setYaw(event.getYaw() + amount * 0.6f * wobble(t * 0.9f));
        event.setPitch(event.getPitch() + amount * 0.8f * wobble(t * 1.1f + 17));
        event.setRoll(event.getRoll() + amount * wobble(t * 0.7f + 31));
    }

    /** Irregular shaking between -1 and 1: a few sine waves that don't line up. */
    private static float wobble(float t) {
        return (Mth.sin(t * 2.1f) + 0.6f * Mth.sin(t * 3.7f + 1) + 0.3f * Mth.sin(t * 7.3f + 2)) / 1.9f;
    }

    private ClientShake() {}
}
