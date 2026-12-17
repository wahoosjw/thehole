package com.opvi.theholekeepsgettingbigger.content;

import com.opvi.theholekeepsgettingbigger.TheHoleKeepsGettingBigger;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Sound events. Each one is listed in {@code assets/thehole/sounds.json}, which names its .ogg files
 * (in {@code assets/thehole/sounds/}) and its subtitle. To change how a sound sounds, change the files;
 * to add one, register it here and add it to sounds.json.
 */
public final class ModSounds {
    public static final DeferredRegister<SoundEvent> SOUNDS = DeferredRegister.create(Registries.SOUND_EVENT, TheHoleKeepsGettingBigger.MODID);

    /** The ground giving way when the hole opens. */
    public static final DeferredHolder<SoundEvent, SoundEvent> HOLE_OPEN = register("hole.open");
    /** The hole lurching back into motion when a stop's story flags are set. */
    public static final DeferredHolder<SoundEvent, SoundEvent> HOLE_RESUME = register("hole.resume");

    private static DeferredHolder<SoundEvent, SoundEvent> register(String name) {
        return SOUNDS.register(name, () -> SoundEvent.createVariableRangeEvent(Identifier.fromNamespaceAndPath(TheHoleKeepsGettingBigger.MODID, name)));
    }

    private ModSounds() {}
}
