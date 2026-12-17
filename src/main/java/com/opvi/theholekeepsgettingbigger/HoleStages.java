package com.opvi.theholekeepsgettingbigger;

import com.mojang.logging.LogUtils;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.AddServerReloadListenersEvent;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import org.slf4j.Logger;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Loads the hole's stages from {@code data/<namespace>/hole_stage/*.json} in the mod and in any
 * datapacks, when a world loads and again on {@code /reload}.
 */
@EventBusSubscriber(modid = TheHoleKeepsGettingBigger.MODID)
public final class HoleStages extends SimpleJsonResourceReloadListener<HoleStage> {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Identifier LISTENER_ID = Identifier.fromNamespaceAndPath(TheHoleKeepsGettingBigger.MODID, "hole_stages");

    private static volatile List<HoleStage> loaded = List.of();

    private HoleStages() {
        super(HoleStage.CODEC, FileToIdConverter.json("hole_stage"));
    }

    /** Every stage, smallest radius first (then by id). Empty until a world has loaded. */
    public static List<HoleStage> all() {
        return loaded;
    }

    @Override
    protected void apply(Map<Identifier, HoleStage> stages, ResourceManager manager, ProfilerFiller profiler) {
        List<HoleStage> list = new ArrayList<>();
        stages.forEach((id, stage) -> list.add(stage.withId(id)));
        list.sort(Comparator.comparingInt(HoleStage::radius).thenComparing(stage -> stage.id().toString()));
        loaded = List.copyOf(list);
        HoleConfig.invalidate();
        LOGGER.info("Loaded {} hole stage(s)", list.size());
    }

    /** The functions a stage names that don't exist. Functions load alongside stages, so this is checked once both have. */
    public static List<Identifier> missingFunctions(MinecraftServer server, HoleStage stage) {
        List<Identifier> missing = new ArrayList<>();
        for (Optional<Identifier> function : List.of(stage.onStop(), stage.onResume())) {
            function.filter(id -> server.getFunctions().get(id).isEmpty()).ifPresent(missing::add);
        }
        return missing;
    }

    private static void warnAboutMissingFunctions(MinecraftServer server) {
        for (HoleStage stage : loaded) {
            for (Identifier function : missingFunctions(server, stage)) {
                LOGGER.warn("Hole stage {} names function {}, which doesn't exist", stage.id(), function);
            }
        }
    }

    @SubscribeEvent
    static void onAddReloadListeners(AddServerReloadListenersEvent event) {
        event.addListener(LISTENER_ID, new HoleStages());
    }

    @SubscribeEvent
    static void onServerStarted(ServerStartedEvent event) {
        warnAboutMissingFunctions(event.getServer());
    }

    /** Fires after {@code /reload} (with no player) as well as when a player joins. */
    @SubscribeEvent
    static void onDatapackSync(OnDatapackSyncEvent event) {
        if (event.getPlayer() == null) warnAboutMissingFunctions(event.getPlayerList().getServer());
    }
}
