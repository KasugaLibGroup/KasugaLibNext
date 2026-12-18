package cn.kycraft.lattice.rendering.output.mc.stream;

import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongSet;
import it.unimi.dsi.fastutil.longs.LongSets;
import cn.kycraft.lattice.rendering.output.mc.CameraRenderFilter;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

/** Tree topology from the unfiltered camera chunks, maintained on the client thread. */
final class CameraTreeFilter {
    private static final Direction[] DIRECTIONS = Direction.values();
    private final Long2ObjectMap<ChunkTrees> chunks = new Long2ObjectOpenHashMap<>();
    private LongSet hiddenLogs = LongSets.EMPTY_SET;
    private CameraRenderFilter.BlockRule rule = CameraTreeFilter::showLeaves;
    private boolean dirty;

    void put(LevelChunk chunk) {
        ChunkTrees topology = scan(chunk);
        long key = chunk.getPos().toLong();
        if (topology.logs().isEmpty() && topology.leafRoots().isEmpty()) {
            remove(key);
        } else if (!topology.equals(chunks.put(key, topology))) {
            dirty = true;
        }
    }

    void remove(long chunk) {
        dirty |= chunks.remove(chunk) != null;
    }

    CameraRenderFilter.BlockRule rule(ClientLevel level) {
        if (!dirty) return rule;

        Long2ObjectMap<Block> logs = new Long2ObjectOpenHashMap<>();
        LongSet leafRoots = new LongOpenHashSet();
        for (ChunkTrees chunk : chunks.values()) {
            logs.putAll(chunk.logs());
            leafRoots.addAll(chunk.leafRoots());
        }
        LongSet connected = connectedLogs(logs, leafRoots);
        LongSet changedSections = new LongOpenHashSet();
        for (long pos : hiddenLogs) {
            if (!connected.contains(pos)) changedSections.add(SectionPos.blockToSection(pos));
        }
        for (long pos : connected) {
            if (!hiddenLogs.contains(pos)) changedSections.add(SectionPos.blockToSection(pos));
        }
        for (long packed : changedSections) {
            SectionPos section = SectionPos.of(packed);
            level.setSectionDirtyWithNeighbors(section.x(), section.y(), section.z());
        }

        // The set is never mutated once a terrain job can see it.
        rule = (x, y, z, state) -> showLeaves(x, y, z, state)
                && (!state.is(BlockTags.LOGS) || !connected.contains(BlockPos.asLong(x, y, z)));
        hiddenLogs = connected;
        dirty = false;
        return rule;
    }

    private static ChunkTrees scan(LevelChunk chunk) {
        Long2ObjectMap<Block> logs = new Long2ObjectOpenHashMap<>();
        LongSet leafRoots = new LongOpenHashSet();
        LevelChunkSection[] sections = chunk.getSections();
        for (int index = 0; index < sections.length; index++) {
            LevelChunkSection section = sections[index];
            if (!section.maybeHas(state -> state.is(BlockTags.LOGS) || isLeafRoot(state))) continue;
            int minY = SectionPos.sectionToBlockCoord(chunk.getSectionYFromSectionIndex(index));
            for (int y = 0; y < 16; y++) {
                for (int z = 0; z < 16; z++) {
                    for (int x = 0; x < 16; x++) {
                        BlockState state = section.getBlockState(x, y, z);
                        if (state.is(BlockTags.LOGS)) {
                            logs.put(BlockPos.asLong(chunk.getPos().getMinBlockX() + x, minY + y,
                                    chunk.getPos().getMinBlockZ() + z), state.getBlock());
                        } else if (isLeafRoot(state)) {
                            leafRoots.add(BlockPos.asLong(chunk.getPos().getMinBlockX() + x, minY + y,
                                    chunk.getPos().getMinBlockZ() + z));
                        }
                    }
                }
            }
        }
        return new ChunkTrees(logs, leafRoots);
    }

    static LongSet connectedLogs(Long2ObjectMap<Block> logs, LongSet leafRoots) {
        LongSet connected = new LongOpenHashSet();
        LongArrayFIFOQueue pending = new LongArrayFIFOQueue();
        for (long leaf : leafRoots) {
            for (Direction direction : DIRECTIONS) {
                long neighbor = BlockPos.offset(leaf, direction);
                if (logs.containsKey(neighbor) && connected.add(neighbor)) pending.enqueue(neighbor);
            }
        }
        while (!pending.isEmpty()) {
            long pos = pending.dequeueLong();
            Block block = logs.get(pos);
            // A branch can step up and sideways in one block, including across a section boundary.
            for (int y = -1; y <= 1; y++) {
                for (int z = -1; z <= 1; z++) {
                    for (int x = -1; x <= 1; x++) {
                        long neighbor = BlockPos.offset(pos, x, y, z);
                        if (logs.get(neighbor) == block && connected.add(neighbor)) pending.enqueue(neighbor);
                    }
                }
            }
        }
        return connected;
    }

    private static boolean isLeafRoot(BlockState state) {
        return isNaturalLeaf(state) && state.getValue(LeavesBlock.DISTANCE) == 1;
    }

    static boolean isNaturalLeaf(BlockState state) {
        return state.is(BlockTags.LEAVES)
                && state.hasProperty(LeavesBlock.DISTANCE)
                && state.hasProperty(LeavesBlock.PERSISTENT)
                && !state.getValue(LeavesBlock.PERSISTENT)
                && state.getValue(LeavesBlock.DISTANCE) < LeavesBlock.DECAY_DISTANCE;
    }

    private static boolean showLeaves(int x, int y, int z, BlockState state) {
        return !isNaturalLeaf(state);
    }

    private record ChunkTrees(Long2ObjectMap<Block> logs, LongSet leafRoots) {}
}
