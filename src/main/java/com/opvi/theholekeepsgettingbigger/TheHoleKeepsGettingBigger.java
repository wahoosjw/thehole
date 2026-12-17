package com.opvi.theholekeepsgettingbigger;

import com.mojang.logging.LogUtils;
import com.opvi.theholekeepsgettingbigger.content.ModCreativeTabs;
import com.opvi.theholekeepsgettingbigger.content.ModItems;
import com.opvi.theholekeepsgettingbigger.content.ModRecipes;
import com.opvi.theholekeepsgettingbigger.content.ModTriggers;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;


@Mod(TheHoleKeepsGettingBigger.MODID)
public class TheHoleKeepsGettingBigger {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final String MODID = "thehole";

    public TheHoleKeepsGettingBigger(IEventBus modEventBus) {
        // Content registries: see the classes in the content package for how to add to each.
        ModItems.ITEMS.register(modEventBus);
        ModCreativeTabs.TABS.register(modEventBus);
        ModRecipes.TYPES.register(modEventBus);
        ModRecipes.SERIALIZERS.register(modEventBus);
        ModRecipes.BOOK_CATEGORIES.register(modEventBus);
        ModTriggers.TRIGGERS.register(modEventBus);
        TheHole.TICKET_TYPES.register(modEventBus);
        TheHoleGameTests.TEST_FUNCTIONS.register(modEventBus);
        LOGGER.info("The Hole Keeps Getting Bigger mod loaded!");
    }
}
