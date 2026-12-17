package com.opvi.theholekeepsgettingbigger.client;

import com.opvi.theholekeepsgettingbigger.TheHoleKeepsGettingBigger;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.gui.ConfigurationScreen;
import net.neoforged.neoforge.client.gui.IConfigScreenFactory;

/** The client-only side of the mod. Code here never loads on a dedicated server. */
@Mod(value = TheHoleKeepsGettingBigger.MODID, dist = Dist.CLIENT)
public class TheHoleClient {
    public TheHoleClient(ModContainer container) {
        // A Config button in the mod list, for screen shake and (in single player) the hole's settings.
        container.registerExtensionPoint(IConfigScreenFactory.class, ConfigurationScreen::new);
    }
}
