package com.opvi.theholekeepsgettingbigger;

import com.mojang.logging.LogUtils;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import org.slf4j.Logger;


@Mod(TheHoleKeepsGettingBigger.MODID)
public class TheHoleKeepsGettingBigger {
    private static final Logger LOGGER = LogUtils.getLogger();
    public static final String MODID = "thehole";

    public TheHoleKeepsGettingBigger(IEventBus modEventBus) {
        TheHoleGameTests.TEST_FUNCTIONS.register(modEventBus);
        LOGGER.info("The Hole Keeps Getting Bigger mod loaded!");
    }
}
