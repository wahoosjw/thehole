package com.opvi.theholekeepsgettingbigger.content;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.advancements.triggers.SimpleCriterionTrigger;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.loot.predicates.LootItemCondition;

import java.util.Optional;

/**
 * An advancement trigger the mod fires from code: {@code "trigger": "thehole:hole_event"}.
 * Each call names an event, and an advancement can require a specific one:
 * <pre>
 * "criteria": { "saw_it": { "trigger": "thehole:hole_event", "conditions": { "event": "example" } } }
 * </pre>
 * Fire it with {@code ModTriggers.HOLE_EVENT.get().trigger(player, "example")}, or {@code /thehole advancement trigger example}.
 */
public class HoleEventTrigger extends SimpleCriterionTrigger<HoleEventTrigger.TriggerInstance> {
    @Override
    public Codec<TriggerInstance> codec() {
        return TriggerInstance.CODEC;
    }

    public void trigger(ServerPlayer player, String event) {
        this.trigger(player, instance -> instance.matches(event));
    }

    /** One criterion's conditions. {@code event} is optional: without it, any event matches. */
    public record TriggerInstance(Optional<Holder<LootItemCondition>> player, Optional<String> event) implements SimpleCriterionTrigger.SimpleInstance {
        public static final Codec<TriggerInstance> CODEC = RecordCodecBuilder.create(i -> i.group(
                LootItemCondition.CODEC.optionalFieldOf("player").forGetter(TriggerInstance::player),
                Codec.STRING.optionalFieldOf("event").forGetter(TriggerInstance::event)
            ).apply(i, TriggerInstance::new));

        public boolean matches(String firedEvent) {
            return event.isEmpty() || event.get().equals(firedEvent);
        }
    }
}
