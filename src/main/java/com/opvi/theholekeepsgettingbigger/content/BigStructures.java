package com.opvi.theholekeepsgettingbigger.content;

import com.google.gson.JsonParser;
import com.mojang.logging.LogUtils;
import com.mojang.serialization.Codec;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.opvi.theholekeepsgettingbigger.TheHoleKeepsGettingBigger;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.core.Vec3i;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.structure.BoundingBox;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructurePlaceSettings;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredRegister;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.IntConsumer;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * Structures too big for a structure block, which saves at most 48 blocks along each side.
 * <p>
 * {@link #save} cuts a box of any size into pieces of up to {@link #PIECE_SIZE} blocks, saved as ordinary
 * templates named {@code <name>/<x>_<y>_<z>}, plus a layout file {@code <name>.json} that says where each
 * piece goes. Both land in the world's {@code generated/<namespace>/structure/} folder, next to what
 * structure blocks save; copy them into {@code data/<namespace>/structure/} to ship them with the mod.
 * {@link #place} puts the pieces back together a chunk column at a time over the next ticks, so a huge
 * structure doesn't freeze the server, and waits for any chunk that isn't loaded yet.
 */
@EventBusSubscriber(modid = TheHoleKeepsGettingBigger.MODID)
public final class BigStructures {
    private static final Logger LOGGER = LogUtils.getLogger();

    /** The biggest piece: the same limit as a structure block, so any piece can be loaded and edited with one. */
    public static final int PIECE_SIZE = 48;
    /** The biggest box {@link #save} takes along each side. */
    public static final int MAX_SAVE_SIZE = 1024;
    /** Time each tick may spend placing, beyond the first chunk column. */
    private static final long PLACE_NANOS_PER_TICK = 10_000_000L;
    private static final Pattern PIECE_NAME = Pattern.compile(".*/\\d+_\\d+_\\d+");
    private static final FileToIdConverter LAYOUT_FILES = new FileToIdConverter("structure", ".json");

    public static final DeferredRegister<TicketType> TICKET_TYPES = DeferredRegister.create(Registries.TICKET_TYPE, TheHoleKeepsGettingBigger.MODID);
    /** Keeps the chunks a placement is waiting for loading until it gets to them. */
    public static final DeferredHolder<TicketType, TicketType> PLACE_TICKET =
        TICKET_TYPES.register("place_structure", () -> new TicketType(1200L, TicketType.FLAG_LOADING));

    /** One saved piece: its template and where its minimum corner goes, relative to the structure's. */
    public record Piece(Identifier template, BlockPos offset) {
        static final Codec<Piece> CODEC = RecordCodecBuilder.create(i -> i.group(
            Identifier.CODEC.fieldOf("template").forGetter(Piece::template),
            BlockPos.CODEC.fieldOf("offset").forGetter(Piece::offset)
        ).apply(i, Piece::new));
    }

    /** A saved big structure: its whole size and its pieces. */
    public record Layout(Vec3i size, List<Piece> pieces) {
        static final Codec<Layout> CODEC = RecordCodecBuilder.create(i -> i.group(
            Vec3i.CODEC.fieldOf("size").forGetter(Layout::size),
            Piece.CODEC.listOf().fieldOf("pieces").forGetter(Layout::pieces)
        ).apply(i, Layout::new));
    }

    /** What {@link #save} did: the box it saved after trimming, the layout, and where the layout file went. */
    public record Saved(BoundingBox box, Layout layout, Path file) {}

    private BigStructures() {}

    // ---- Saving ----

    /**
     * Saves everything in {@code box} as a big structure called {@code name}, trimmed first to the
     * smallest box that holds every block in it. With {@code skipAir}, air isn't saved, so placing the
     * structure leaves whatever is already in the world where the air was; otherwise air overwrites it,
     * as it does for a structure block. Structure void blocks are never saved, so they always leave the
     * world as it is. Every chunk in the box must be loaded.
     *
     * @throws IllegalArgumentException if the box is too big, isn't loaded, or holds no blocks
     */
    public static Saved save(ServerLevel level, Identifier name, BoundingBox box, boolean skipAir, int pieceSize) throws IOException {
        if (box.getXSpan() > MAX_SAVE_SIZE || box.getYSpan() > MAX_SAVE_SIZE || box.getZSpan() > MAX_SAVE_SIZE) {
            throw new IllegalArgumentException("That box is " + spanText(box) + "; the most is " + MAX_SAVE_SIZE + " along each side.");
        }
        box = clampToWorld(level, box);
        BoundingBox trimmed = trim(level, box);
        if (trimmed == null) throw new IllegalArgumentException("There are no blocks in that box.");

        StructureTemplateManager manager = level.getStructureTemplateManager();
        List<Block> ignored = skipAir
            ? List.of(Blocks.STRUCTURE_VOID, Blocks.AIR, Blocks.CAVE_AIR, Blocks.VOID_AIR)
            : List.of(Blocks.STRUCTURE_VOID);
        List<Piece> pieces = new ArrayList<>();
        Set<Identifier> saved = new HashSet<>();
        for (int px = 0; px * pieceSize < trimmed.getXSpan(); px++) {
            for (int py = 0; py * pieceSize < trimmed.getYSpan(); py++) {
                for (int pz = 0; pz * pieceSize < trimmed.getZSpan(); pz++) {
                    BlockPos offset = new BlockPos(px * pieceSize, py * pieceSize, pz * pieceSize);
                    BlockPos min = new BlockPos(trimmed.minX(), trimmed.minY(), trimmed.minZ()).offset(offset);
                    Vec3i size = new Vec3i(
                        Math.min(pieceSize, trimmed.getXSpan() - offset.getX()),
                        Math.min(pieceSize, trimmed.getYSpan() - offset.getY()),
                        Math.min(pieceSize, trimmed.getZSpan() - offset.getZ()));
                    // A piece with nothing in it only matters if its air should overwrite the world.
                    if (skipAir && trim(level, BoundingBox.fromCorners(min, min.offset(size).offset(-1, -1, -1))) == null) continue;
                    Identifier id = name.withSuffix("/" + px + "_" + py + "_" + pz);
                    StructureTemplate template = manager.getOrCreate(id);
                    template.fillFromWorld(level, min, size, false, ignored);
                    template.setAuthor("thehole");
                    if (!manager.save(id)) throw new IOException("Couldn't save the piece " + id);
                    pieces.add(new Piece(id, offset));
                    saved.add(id);
                }
            }
        }
        removeStalePieces(level.getServer(), manager, name, saved);

        Layout layout = new Layout(new Vec3i(trimmed.getXSpan(), trimmed.getYSpan(), trimmed.getZSpan()), pieces);
        Path file = generatedLayoutFile(level.getServer(), name);
        Files.createDirectories(file.getParent());
        Files.writeString(file, Layout.CODEC.encodeStart(JsonOps.INSTANCE, layout).getOrThrow().toString() + "\n");
        return new Saved(trimmed, layout, file);
    }

    /** The smallest box inside {@code box} that holds every block in it that isn't air or structure void, or null if there are none. */
    static @Nullable BoundingBox trim(ServerLevel level, BoundingBox box) {
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (int cx = SectionPos.blockToSectionCoord(box.minX()); cx <= SectionPos.blockToSectionCoord(box.maxX()); cx++) {
            for (int cz = SectionPos.blockToSectionCoord(box.minZ()); cz <= SectionPos.blockToSectionCoord(box.maxZ()); cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) {
                    throw new IllegalArgumentException("Part of that box (chunk " + cx + ", " + cz + ") isn't loaded. Go closer, or save it in parts.");
                }
                for (int sy = SectionPos.blockToSectionCoord(box.minY()); sy <= SectionPos.blockToSectionCoord(box.maxY()); sy++) {
                    LevelChunkSection section = chunk.getSection(level.getSectionIndexFromSectionY(sy));
                    if (section.hasOnlyAir()) continue;
                    int x0 = Math.max(box.minX(), cx << 4), x1 = Math.min(box.maxX(), (cx << 4) + 15);
                    int y0 = Math.max(box.minY(), sy << 4), y1 = Math.min(box.maxY(), (sy << 4) + 15);
                    int z0 = Math.max(box.minZ(), cz << 4), z1 = Math.min(box.maxZ(), (cz << 4) + 15);
                    for (int x = x0; x <= x1; x++) {
                        for (int y = y0; y <= y1; y++) {
                            for (int z = z0; z <= z1; z++) {
                                BlockState state = section.getBlockState(x & 15, y & 15, z & 15);
                                if (state.isAir() || state.is(Blocks.STRUCTURE_VOID)) continue;
                                minX = Math.min(minX, x); minY = Math.min(minY, y); minZ = Math.min(minZ, z);
                                maxX = Math.max(maxX, x); maxY = Math.max(maxY, y); maxZ = Math.max(maxZ, z);
                            }
                        }
                    }
                }
            }
        }
        return minX == Integer.MAX_VALUE ? null : new BoundingBox(minX, minY, minZ, maxX, maxY, maxZ);
    }

    private static BoundingBox clampToWorld(ServerLevel level, BoundingBox box) {
        return new BoundingBox(box.minX(), Math.max(box.minY(), level.getMinY()), box.minZ(),
            box.maxX(), Math.min(box.maxY(), level.getMaxY()), box.maxZ());
    }

    /** Deletes pieces left over from an earlier, bigger save under the same name, so the folder only holds this one. */
    private static void removeStalePieces(MinecraftServer server, StructureTemplateManager manager, Identifier name, Set<Identifier> keep) throws IOException {
        Path folder = generatedDir(server).resolve(name.getNamespace()).resolve("structure").resolve(name.getPath());
        if (!Files.isDirectory(folder)) return;
        try (Stream<Path> files = Files.list(folder)) {
            for (Path file : files.toList()) {
                String fileName = file.getFileName().toString();
                if (!fileName.matches("\\d+_\\d+_\\d+\\.nbt")) continue;
                Identifier id = name.withSuffix("/" + fileName.substring(0, fileName.length() - 4));
                if (keep.contains(id)) continue;
                Files.delete(file);
                manager.remove(id);
            }
        }
    }

    private static Path generatedDir(MinecraftServer server) {
        return server.getWorldPath(LevelResource.GENERATED_DIR).normalize();
    }

    private static Path generatedLayoutFile(MinecraftServer server, Identifier name) {
        return server.getStructureTemplateManager().worldTemplates().createAndValidatePathToStructure(name, LAYOUT_FILES);
    }

    private static String spanText(BoundingBox box) {
        return box.getXSpan() + " × " + box.getYSpan() + " × " + box.getZSpan();
    }

    // ---- Loading ----

    /**
     * The layout of the big structure called {@code name}: the world's saved copy if there is one, as for
     * templates, otherwise the one shipped in a mod or data pack. Empty if neither exists.
     */
    public static Optional<Layout> layout(MinecraftServer server, Identifier name) {
        try {
            Path file = generatedLayoutFile(server, name);
            if (Files.isRegularFile(file)) {
                try (Reader reader = Files.newBufferedReader(file)) {
                    return Optional.of(parse(reader, name));
                }
            }
            var resource = server.getResourceManager().getResource(LAYOUT_FILES.idToFile(name));
            if (resource.isPresent()) {
                try (Reader reader = resource.get().openAsReader()) {
                    return Optional.of(parse(reader, name));
                }
            }
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("Couldn't read the layout of big structure {}", name, e);
        }
        return Optional.empty();
    }

    private static Layout parse(Reader reader, Identifier name) {
        return Layout.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseReader(reader))
            .getOrThrow(error -> new IllegalStateException("Bad layout for " + name + ": " + error));
    }

    /** The big structures that can be placed, for command suggestions. */
    public static Stream<Identifier> names(MinecraftServer server) {
        Stream<Identifier> shipped = LAYOUT_FILES.listMatchingResources(server.getResourceManager()).keySet().stream()
            .map(LAYOUT_FILES::fileToId);
        Path generated = generatedDir(server);
        List<Identifier> saved = new ArrayList<>();
        if (Files.isDirectory(generated)) {
            try (Stream<Path> files = Files.walk(generated, 16)) {
                files.filter(f -> f.toString().endsWith(".json")).forEach(f -> {
                    Path relative = generated.relativize(f);
                    if (relative.getNameCount() < 3 || !relative.getName(1).toString().equals("structure")) return;
                    String path = relative.subpath(2, relative.getNameCount()).toString().replace('\\', '/');
                    Identifier id = Identifier.tryBuild(relative.getName(0).toString(), path.substring(0, path.length() - 5));
                    if (id != null) saved.add(id);
                });
            } catch (IOException e) {
                LOGGER.warn("Couldn't list saved big structures", e);
            }
        }
        return Stream.concat(shipped, saved.stream()).distinct();
    }

    /** Whether a template is one piece of a big structure, so suggestions can leave it out. */
    public static boolean isPiece(Identifier template) {
        return PIECE_NAME.matcher(template.getPath()).matches();
    }

    // ---- Placing ----

    /** A big structure being placed over the coming ticks. */
    public static final class Placement {
        private final ServerLevel level;
        private final Identifier name;
        private final Deque<Task> tasks = new ArrayDeque<>();
        private final IntConsumer onDone;
        private int pieces;
        private int waiting;
        private boolean done;

        private Placement(ServerLevel level, Identifier name, IntConsumer onDone) {
            this.level = level;
            this.name = name;
            this.onDone = onDone;
        }

        public boolean isDone() {
            return done;
        }

        /** The chunk columns still to place. */
        public int remaining() {
            return tasks.size();
        }
    }

    /** One piece's share of one chunk column. */
    private record Task(StructureTemplate template, BlockPos pos, BoundingBox clip, ChunkPos chunk) {}

    private static final List<Placement> PLACEMENTS = new ArrayList<>();

    /**
     * Starts placing a big structure with its minimum corner at {@code origin}. It's placed one chunk
     * column of one piece at a time, about {@link #PLACE_NANOS_PER_TICK} worth each tick, waiting for chunks
     * that aren't loaded. {@code onDone} gets how many pieces it placed. Placements in progress are lost if
     * the server stops.
     *
     * @throws IllegalArgumentException if a piece's template is missing
     */
    public static Placement place(ServerLevel level, Identifier name, Layout layout, BlockPos origin, IntConsumer onDone) {
        Placement placement = new Placement(level, name, onDone);
        placement.pieces = layout.pieces().size();
        for (Piece piece : layout.pieces()) {
            StructureTemplate template = level.getStructureTemplateManager().get(piece.template())
                .orElseThrow(() -> new IllegalArgumentException("The piece " + piece.template() + " of " + name + " is missing"));
            BlockPos pos = origin.offset(piece.offset());
            Vec3i size = template.getSize();
            if (size.getX() < 1 || size.getY() < 1 || size.getZ() < 1) continue;
            BoundingBox box = BoundingBox.fromCorners(pos, pos.offset(size).offset(-1, -1, -1));
            for (int cx = SectionPos.blockToSectionCoord(box.minX()); cx <= SectionPos.blockToSectionCoord(box.maxX()); cx++) {
                for (int cz = SectionPos.blockToSectionCoord(box.minZ()); cz <= SectionPos.blockToSectionCoord(box.maxZ()); cz++) {
                    BoundingBox clip = new BoundingBox(
                        Math.max(box.minX(), cx << 4), box.minY(), Math.max(box.minZ(), cz << 4),
                        Math.min(box.maxX(), (cx << 4) + 15), box.maxY(), Math.min(box.maxZ(), (cz << 4) + 15));
                    placement.tasks.add(new Task(template, pos, clip, new ChunkPos(cx, cz)));
                }
            }
        }
        PLACEMENTS.add(placement);
        return placement;
    }

    /** Does one tick's share of every placement in progress. */
    public static void tickPlacements() {
        PLACEMENTS.removeIf(placement -> {
            step(placement);
            return placement.done;
        });
    }

    private static void step(Placement placement) {
        long deadline = System.nanoTime() + PLACE_NANOS_PER_TICK;
        boolean placedOne = false;
        while (!placement.tasks.isEmpty() && (!placedOne || System.nanoTime() < deadline)) {
            Task task = placement.tasks.peekFirst();
            if (placement.level.getChunkSource().getChunkNow(task.chunk().x(), task.chunk().z()) == null) {
                // Ask for it and come back to it once the others have had a turn.
                placement.level.getChunkSource().addTicketWithRadius(PLACE_TICKET.get(), task.chunk(), 0);
                placement.tasks.addLast(placement.tasks.pollFirst());
                if (++placement.waiting >= placement.tasks.size()) {
                    placement.waiting = 0;
                    return; // everything left is waiting for a chunk
                }
                continue;
            }
            placement.tasks.pollFirst();
            placement.waiting = 0;
            StructurePlaceSettings settings = new StructurePlaceSettings().setBoundingBox(task.clip());
            task.template().placeInWorld(placement.level, task.pos(), task.pos(), settings, placement.level.getRandom(), Block.UPDATE_CLIENTS);
            placedOne = true;
        }
        if (placement.tasks.isEmpty()) {
            placement.done = true;
            LOGGER.info("Placed big structure {} ({} pieces)", placement.name, placement.pieces);
            placement.onDone.accept(placement.pieces);
        }
    }

    @SubscribeEvent
    static void onServerTick(ServerTickEvent.Post event) {
        tickPlacements();
    }

    @SubscribeEvent
    static void onServerStopping(ServerStoppingEvent event) {
        if (!PLACEMENTS.isEmpty()) {
            LOGGER.warn("The server stopped with {} big structure(s) part-way placed; place them again to finish", PLACEMENTS.size());
        }
        PLACEMENTS.clear();
    }
}
