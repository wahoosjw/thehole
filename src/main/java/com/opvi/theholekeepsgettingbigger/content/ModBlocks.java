package com.opvi.theholekeepsgettingbigger.content;

import com.opvi.theholekeepsgettingbigger.TheHoleKeepsGettingBigger;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * All of the mod's blocks. To add one (the README has the full list of files, with examples):
 * <ol>
 *   <li>Register it here, and register its item next to it with {@code ModItems.ITEMS.registerSimpleBlockItem}
 *       so it can be held, placed and shown in the creative tab.</li>
 *   <li>Add the blockstate, block model, item model and texture under {@code assets/thehole/}
 *       (copy the example_ore ones), and its name to the language file as {@code "block.thehole.<name>"}.</li>
 *   <li>Add a loot table at {@code data/thehole/loot_table/blocks/<name>.json}, or it drops nothing.</li>
 *   <li>Add it to the tool tags in {@code data/minecraft/tags/block/} so the right tool mines it quickly
 *       ({@code mineable/pickaxe}) and, if it needs one, the right tier ({@code needs_stone_tool}).</li>
 * </ol>
 * Use {@code /thehole block <id>} or {@code /setblock} to place one.
 */
public final class ModBlocks {
    public static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(TheHoleKeepsGettingBigger.MODID);

    // EXAMPLE: an ore that generates underground in the Overworld (see the README's "Ores" section).
    // Needs a stone pickaxe or better to drop anything. Replace with real blocks.
    public static final DeferredBlock<Block> EXAMPLE_ORE = BLOCKS.registerSimpleBlock("example_ore", properties -> properties
        .mapColor(MapColor.STONE)
        .strength(3.0F, 3.0F)
        .requiresCorrectToolForDrops()
        .sound(SoundType.STONE));
    public static final DeferredItem<BlockItem> EXAMPLE_ORE_ITEM = ModItems.ITEMS.registerSimpleBlockItem(EXAMPLE_ORE);

    private ModBlocks() {}
}
