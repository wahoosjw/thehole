package com.opvi.theholekeepsgettingbigger.content;

import com.opvi.theholekeepsgettingbigger.TheHoleKeepsGettingBigger;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * All of the mod's items. To add one:
 * <ol>
 *   <li>Register it here (use {@code registerSimpleItem} for a plain item, or {@code registerItem} with your own Item class).</li>
 *   <li>Add {@code assets/thehole/items/<name>.json} and {@code assets/thehole/models/item/<name>.json}
 *       (copy the example_item ones) and the texture {@code assets/thehole/textures/item/<name>.png}.</li>
 *   <li>Add its name to {@code assets/thehole/lang/en_us.json} as {@code "item.thehole.<name>"}.</li>
 * </ol>
 * Every item registered here shows up in The Hole's creative tab and in {@code /thehole item}.
 */
public final class ModItems {
    public static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(TheHoleKeepsGettingBigger.MODID);

    // EXAMPLE: an item with custom behaviour (see ExampleItem). Replace with real items.
    public static final DeferredItem<ExampleItem> EXAMPLE_ITEM = ITEMS.registerItem("example_item", ExampleItem::new, p -> p.stacksTo(16));

    private ModItems() {}
}
