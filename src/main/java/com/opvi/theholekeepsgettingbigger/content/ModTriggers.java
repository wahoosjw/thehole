package com.opvi.theholekeepsgettingbigger.content;

import com.opvi.theholekeepsgettingbigger.TheHoleKeepsGettingBigger;
import net.minecraft.advancements.triggers.CriterionTrigger;
import net.minecraft.core.registries.Registries;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Custom advancement triggers. Advancements themselves are JSON files in {@code data/thehole/advancement/}.
 * They can use any vanilla trigger, or the triggers registered here.
 */
public final class ModTriggers {
    public static final DeferredRegister<CriterionTrigger<?>> TRIGGERS = DeferredRegister.create(Registries.TRIGGER_TYPE, TheHoleKeepsGettingBigger.MODID);

    public static final DeferredHolder<CriterionTrigger<?>, HoleEventTrigger> HOLE_EVENT = TRIGGERS.register("hole_event", HoleEventTrigger::new);

    private ModTriggers() {}
}
