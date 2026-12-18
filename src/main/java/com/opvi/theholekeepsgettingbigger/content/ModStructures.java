package com.opvi.theholekeepsgettingbigger.content;

import com.opvi.theholekeepsgettingbigger.TheHoleKeepsGettingBigger;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;

import java.util.Optional;
import java.util.stream.Stream;

/**
 * Structures come in two parts, both pure data:
 * <ul>
 *   <li><b>Templates</b>: {@code .nbt} files saved with a structure block, in {@code data/thehole/structure/}.
 *       Place one from code with {@link #place}, or in game with {@code /thehole structure <name>}.</li>
 *   <li><b>World generation</b>: JSON in {@code data/thehole/worldgen/} that makes a template spawn naturally.
 *       See {@code example_structure}: {@code worldgen/structure} (what it is), {@code worldgen/template_pool}
 *       (which template), {@code worldgen/structure_set} (how often), and {@code tags/worldgen/biome/has_structure}
 *       (which biomes). Test with {@code /place structure thehole:example_structure} and
 *       {@code /locate structure thehole:example_structure}.</li>
 * </ul>
 */
public final class ModStructures {
    /** The cabin template: {@code data/thehole/structure/structure.nbt}. */
    public static final Identifier CABIN = id("structure");
    /** EXAMPLE: the cabin as a naturally generating structure. */
    public static final ResourceKey<Structure> EXAMPLE_STRUCTURE = ResourceKey.create(Registries.STRUCTURE, id("example_structure"));

    /**
     * Places a template with its minimum corner at {@code pos}. Returns false if the template doesn't exist.
     */
    public static boolean place(ServerLevel level, Identifier template, BlockPos pos) {
        // get() returns empty when the file is missing. getOrCreate() would instead cache and return an empty template.
        Optional<StructureTemplate> loaded = level.getStructureTemplateManager().get(template);
        if (loaded.isEmpty()) {
            return false;
        }
        // Vanilla's structure block and /place command pass the same position for both arguments.
        return loaded.get().placeInWorld(level, pos, pos, new StructurePlaceSettings(), level.getRandom(), Block.UPDATE_CLIENTS);
    }

    /** All of the mod's templates, for command suggestions. */
    public static Stream<Identifier> templates(ServerLevel level) {
        return level.getStructureTemplateManager().listTemplates()
            .filter(id -> id.getNamespace().equals(TheHoleKeepsGettingBigger.MODID));
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath(TheHoleKeepsGettingBigger.MODID, path);
    }

    private ModStructures() {}
}
