package com.opvi.theholekeepsgettingbigger;

import com.mojang.logging.LogUtils;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.saveddata.SavedData;
import org.slf4j.Logger;

import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;


public class TheHole extends SavedData {
    private static final Logger LOGGER = LogUtils.getLogger();

    public final Set<BlockPos> blocksToRemove = new LinkedHashSet<>();
    public boolean HoleGenerated = false;
    public int holeX = 0;
    public int holeY = 0;
    public int holeZ = 0;
    public int holeGrowthRate = 1;
    public int holeLevel = 0;
    public int holeDepth = 0;
    public int holeRadiusX = 0;
    public int holeRadiusZ = 0;
    public boolean needsShaftClear = false;
    public int rateX = 1;
    public int rateY = 1;
    public int rateZ = 1;
    public int tickCounter = 0;

    private static final Map<Integer, BiConsumer<ServerLevel, BlockPos>> LEVEL_HANDLERS = new HashMap<>();
    static {
        LEVEL_HANDLERS.put(1, (level, pos) -> {
            for (int y = 0; y < 3; y++) {
                level.setBlock(pos.below(y), Blocks.AIR.defaultBlockState(), 2);
            }
        });

        LEVEL_HANDLERS.put(2, (level, pos) -> {
            for (int x = -2; x <= 2; x++) {
                for (int z = -2; z <= 2; z++) {
                    level.setBlock(pos.offset(x, -5, z), Blocks.OBSIDIAN.defaultBlockState(), 2);
                }
            }
        });
    }

    public boolean levelUpHole(ServerLevel level) {
        this.holeLevel++;
        BiConsumer<ServerLevel, BlockPos> handler = LEVEL_HANDLERS.get(this.holeLevel);
        if (handler != null) {
            handler.accept(level, new BlockPos(this.holeX, this.holeY, this.holeZ));
            LOGGER.info("Hole leveled up to {}", this.holeLevel);
            return true;
        } else {
            LOGGER.info("Hole level {} does not exist.", this.holeLevel);
            this.holeLevel--;
            return false;
        }
    }

    public int findTrueSurfaceY(ServerLevel level, int x, int z) {
        int minY = level.getMinY();
        int maxY = minY + level.getHeight();

        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();

        for (int y = maxY - 1; y >= minY; y--) {
            pos.set(x, y, z);
            Block block = level.getBlockState(pos).getBlock();

            if (block == Blocks.AIR || block == Blocks.WATER) continue;
            String blockStr = block.toString().toLowerCase();
            if (blockStr.contains("leaves") || blockStr.contains("log") ||
                blockStr.contains("kelp") || blockStr.contains("grass") ||
                blockStr.contains("tall_grass") || blockStr.contains("mob") ||
                blockStr.contains("coral") || blockStr.contains("mushroom") ||
                blockStr.contains("bamboo") || blockStr.contains("sugar_cane") ||
                blockStr.contains("seagrass")) continue;

            return y;
        }

        return minY;
    }

    public void generateHole(ServerLevel level, int x, int y, int z) {
        if (HoleGenerated) {
            LOGGER.info("The hole has already been generated.");
            return;
        }
        this.holeX = x + (int)(Math.random() * 21) - 10;
        this.holeZ = z + (int)(Math.random() * 21) - 10;
        this.holeY = findTrueSurfaceY(level, this.holeX, this.holeZ);
        LOGGER.info("True surface Y: {}", this.holeY);

        int radius = 5;
        LOGGER.info("Generating hole at: {}, {}, {}", this.holeX, this.holeY, this.holeZ);
        int depth = radius;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                double distance = Math.sqrt(dx * dx + dz * dz);
                if (distance <= radius) {
                    for (int dy = 0; dy <= depth; dy++) {
                        BlockPos pos = new BlockPos(this.holeX + dx, this.holeY - dy, this.holeZ + dz);
                        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
                    }
                }
            }
        }
        this.needsShaftClear = true;
        this.expandHole(level);

        int cylinderHeight = 500;
        for (int dy = 1; dy <= cylinderHeight; dy++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.sqrt(dx * dx + dz * dz) <= radius) {
                        BlockPos pos = new BlockPos(this.holeX + dx, this.holeY + dy, this.holeZ + dz);
                        level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
                    }
                }
            }
        }

        runLevelHandler(level, new BlockPos(this.holeX, this.holeY, this.holeZ));
    }

    public void clearShaft(ServerLevel level) {
        int minY = Math.max(level.getMinY(), this.holeY - this.holeDepth);
        int maxY = level.getMaxY() - 1;
        for (int dx = -this.holeRadiusX; dx <= this.holeRadiusX; dx++) {
            for (int dz = -this.holeRadiusZ; dz <= this.holeRadiusZ; dz++) {
                double norm = Math.sqrt(
                    (dx * dx) / (double)(this.holeRadiusX * this.holeRadiusX) +
                    (dz * dz) / (double)(this.holeRadiusZ * this.holeRadiusZ)
                );
                if (norm <= 1.0) {
                    int bx = this.holeX + dx;
                    int bz = this.holeZ + dz;
                    for (int by = minY; by <= maxY; by++) {
                        BlockPos pos = new BlockPos(bx, by, bz);
                        if (!level.getBlockState(pos).isAir()) {
                            level.setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
                        }
                    }
                }
            }
        }
    }

    public boolean expandHole(ServerLevel level) {
        LOGGER.info("Expanding hole...");
        int prevRadiusX = this.holeRadiusX;
        int prevRadiusZ = this.holeRadiusZ;
        int prevDepth   = this.holeDepth;

        this.holeRadiusX += this.rateX;
        this.holeRadiusZ += this.rateZ;
        this.holeDepth   += this.rateY;

        boolean changed = false;

        changed |= addBottomShell(level, prevDepth, this.holeDepth, prevRadiusX, prevRadiusZ);
        changed |= addSideShell(level, prevRadiusX, prevRadiusZ);
        changed |= addUpperShell(level, prevRadiusX, prevRadiusZ);
        this.needsShaftClear = true;
        return changed;
    }

    private boolean addBottomShell(ServerLevel level, int prevDepth, int newDepth, int prevRadiusX, int prevRadiusZ) {
        boolean changed = false;
        int minY = level.getMinY();
        for (int dx = -this.holeRadiusX; dx <= this.holeRadiusX; dx++) {
            for (int dz = -this.holeRadiusZ; dz <= this.holeRadiusZ; dz++) {
                double norm = Math.sqrt(
                    (dx * dx) / (double)(this.holeRadiusX * this.holeRadiusX) +
                    (dz * dz) / (double)(this.holeRadiusZ * this.holeRadiusZ)
                );
                if (norm <= 1.0) {
                    for (int dy = prevDepth + 1; dy <= newDepth; dy++) {
                        int bx = this.holeX + dx;
                        int by = this.holeY - dy;
                        int bz = this.holeZ + dz;
                        if (by >= minY && by < level.getMaxY()) {
                            BlockPos pos = new BlockPos(bx, by, bz);
                            if (!level.getBlockState(pos).isAir() && !this.blocksToRemove.contains(pos)) {
                                this.blocksToRemove.add(pos);
                                changed = true;
                            }
                        }
                    }
                }
            }
        }
        return changed;
    }

    private boolean addSideShell(ServerLevel level, int prevRadiusX, int prevRadiusZ) {
        boolean changed = false;
        int minY = level.getMinY();
        for (int dx = -this.holeRadiusX; dx <= this.holeRadiusX; dx++) {
            for (int dz = -this.holeRadiusZ; dz <= this.holeRadiusZ; dz++) {
                double normPrev = (prevRadiusX == 0 || prevRadiusZ == 0) ? 2.0 : Math.sqrt(
                    (dx * dx) / (double)(prevRadiusX * prevRadiusX) +
                    (dz * dz) / (double)(prevRadiusZ * prevRadiusZ)
                );
                double normNew = Math.sqrt(
                    (dx * dx) / (double)(this.holeRadiusX * this.holeRadiusX) +
                    (dz * dz) / (double)(this.holeRadiusZ * this.holeRadiusZ)
                );
                if (normNew <= 1.0 && normPrev > 1.0) {
                    for (int dy = 0; dy <= this.holeDepth; dy++) {
                        int bx = this.holeX + dx;
                        int by = this.holeY - dy;
                        int bz = this.holeZ + dz;
                        if (by >= minY && by < level.getMaxY()) {
                            BlockPos pos = new BlockPos(bx, by, bz);
                            if (!level.getBlockState(pos).isAir() && !this.blocksToRemove.contains(pos)) {
                                this.blocksToRemove.add(pos);
                                changed = true;
                            }
                        }
                    }
                }
            }
        }
        return changed;
    }

    private boolean addUpperShell(ServerLevel level, int prevRadiusX, int prevRadiusZ) {
        boolean changed = false;
        int minY = level.getMinY();
        int cylinderHeight = 500;
        for (int dy = 1; dy <= cylinderHeight; dy++) {
            for (int dx = -this.holeRadiusX; dx <= this.holeRadiusX; dx++) {
                for (int dz = -this.holeRadiusZ; dz <= this.holeRadiusZ; dz++) {
                    double normPrev = (prevRadiusX == 0 || prevRadiusZ == 0) ? 2.0 : Math.sqrt(
                        (dx * dx) / (double)(prevRadiusX * prevRadiusX) +
                        (dz * dz) / (double)(prevRadiusZ * prevRadiusZ)
                    );
                    double normNew = Math.sqrt(
                        (dx * dx) / (double)(this.holeRadiusX * this.holeRadiusX) +
                        (dz * dz) / (double)(this.holeRadiusZ * this.holeRadiusZ)
                    );
                    if (normNew <= 1.0 && normPrev > 1.0) {
                        int bx = this.holeX + dx;
                        int by = this.holeY + dy;
                        int bz = this.holeZ + dz;
                        if (by >= level.getMaxY() || by < minY) continue;
                        BlockPos pos = new BlockPos(bx, by, bz);
                        if (!level.getBlockState(pos).isAir() && !this.blocksToRemove.contains(pos)) {
                            this.blocksToRemove.add(pos);
                            changed = true;
                        }
                    }
                }
            }
        }
        return changed;
    }

    public static TheHole load(CompoundTag tag) {
        TheHole data = new TheHole();
        data.HoleGenerated = tag.getBoolean("HoleGenerated");
        data.holeX = tag.getInt("holeX");
        data.holeY = tag.getInt("holeY");
        data.holeZ = tag.getInt("holeZ");
        data.holeGrowthRate = tag.getInt("holeGrowthRate");
        data.holeLevel = tag.getInt("holeLevel");
        data.needsShaftClear = tag.getBoolean("needsShaftClear");
        data.tickCounter = tag.getInt("tickCounter");

        data.holeRadiusX = tag.getInt("holeRadiusX");
        data.holeRadiusZ = tag.getInt("holeRadiusZ");
        data.holeDepth = tag.getInt("holeDepth");
        data.rateX = tag.getInt("rateX");
        data.rateY = tag.getInt("rateY");
        data.rateZ = tag.getInt("rateZ");

        data.blocksToRemove.clear();
        if (tag.contains("blocksToRemove", net.minecraft.nbt.Tag.TAG_LIST)) {
            var list = tag.getList("blocksToRemove", net.minecraft.nbt.Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag posTag = list.getCompound(i);
                BlockPos pos = new BlockPos(posTag.getInt("x"), posTag.getInt("y"), posTag.getInt("z"));
                data.blocksToRemove.add(pos);
            }
        }

        return data;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putBoolean("HoleGenerated", HoleGenerated);
        tag.putInt("holeX", holeX);
        tag.putInt("holeY", holeY);
        tag.putInt("holeZ", holeZ);
        tag.putInt("holeGrowthRate", holeGrowthRate);
        tag.putInt("holeLevel", holeLevel);
        tag.putBoolean("needsShaftClear", needsShaftClear);
        tag.putInt("tickCounter", tickCounter);

        tag.putInt("holeRadiusX", holeRadiusX);
        tag.putInt("holeRadiusZ", holeRadiusZ);
        tag.putInt("holeDepth", holeDepth);
        tag.putInt("rateX", rateX);
        tag.putInt("rateY", rateY);
        tag.putInt("rateZ", rateZ);

        var list = new net.minecraft.nbt.ListTag();
        for (BlockPos pos : blocksToRemove) {
            CompoundTag posTag = new CompoundTag();
            posTag.putInt("x", pos.getX());
            posTag.putInt("y", pos.getY());
            posTag.putInt("z", pos.getZ());
            list.add(posTag);
        }
        tag.put("blocksToRemove", list);

        return tag;
    }

    public static TheHole get(ServerLevel level) {
        SavedData.Factory<TheHole> factory = new SavedData.Factory<>(
            TheHole::new,
            (tag, registries) -> TheHole.load(tag)
        );
        return level.getDataStorage().computeIfAbsent(factory, "thehole_data");
    }

    public void runLevelHandler(ServerLevel level, BlockPos center) {
        if (LEVEL_HANDLERS.containsKey(holeLevel)) {
            LEVEL_HANDLERS.get(holeLevel).accept(level, center);
        }
    }
}
