package com.opvi.theholekeepsgettingbigger;

import com.mojang.logging.LogUtils;
import com.opvi.theholekeepsgettingbigger.content.BigStructures;
import com.opvi.theholekeepsgettingbigger.content.ModBlocks;
import com.opvi.theholekeepsgettingbigger.content.ModCreativeTabs;
import com.opvi.theholekeepsgettingbigger.content.ModItems;
import com.opvi.theholekeepsgettingbigger.content.ModRecipes;
import com.opvi.theholekeepsgettingbigger.content.ModSounds;
import com.opvi.theholekeepsgettingbigger.content.ModTriggers;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import org.slf4j.Logger;


@Mod(TheHoleKeepsGettingBigger.MODID)
public class TheHoleKeepsGettingBigger {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final String MODID = "thehole";

    public TheHoleKeepsGettingBigger(IEventBus modEventBus, ModContainer modContainer) {
        // The hole's settings: config/thehole-synced.toml, or a copy in <world>/syncedconfig/ for one world.
        modContainer.registerConfig(ModConfig.Type.SYNCED, HoleConfig.SPEC);
        // Each player's own settings (screen shake): config/thehole-client.toml.
        modContainer.registerConfig(ModConfig.Type.CLIENT, ClientConfig.SPEC);

        // Content registries: see the classes in the content package for how to add to each.
        // Blocks first: loading ModBlocks also adds each block's item to ModItems.
        ModBlocks.BLOCKS.register(modEventBus);
        ModItems.ITEMS.register(modEventBus);
        ModSounds.SOUNDS.register(modEventBus);
        ModCreativeTabs.TABS.register(modEventBus);
        ModRecipes.TYPES.register(modEventBus);
        ModRecipes.SERIALIZERS.register(modEventBus);
        ModRecipes.BOOK_CATEGORIES.register(modEventBus);
        ModTriggers.TRIGGERS.register(modEventBus);
        TheHole.TICKET_TYPES.register(modEventBus);
        HoleGameRules.RULES.register(modEventBus);
        BigStructures.TICKET_TYPES.register(modEventBus);
        TheHoleGameTests.TEST_FUNCTIONS.register(modEventBus);
        LOGGER.info("The Hole Keeps Getting Bigger mod loaded!");
    }
}
