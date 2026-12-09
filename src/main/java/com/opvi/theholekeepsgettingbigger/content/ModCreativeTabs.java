package com.opvi.theholekeepsgettingbigger.content;

import com.opvi.theholekeepsgettingbigger.TheHoleKeepsGettingBigger;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.CreativeModeTab;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;

/** The Hole's creative tab. It lists every item in {@link ModItems} automatically. */
public final class ModCreativeTabs {
    public static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, TheHoleKeepsGettingBigger.MODID);

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> THE_HOLE = TABS.register("the_hole", () -> CreativeModeTab.builder()
        .title(Component.translatable("itemGroup.thehole"))
        .icon(() -> ModItems.EXAMPLE_ITEM.get().getDefaultInstance())
        .displayItems((parameters, output) -> ModItems.ITEMS.getEntries().forEach(item -> output.accept(item.get())))
        .build());

    private ModCreativeTabs() {}
}
