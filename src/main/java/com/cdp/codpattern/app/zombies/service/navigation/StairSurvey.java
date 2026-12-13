package com.cdp.codpattern.app.zombies.service.navigation;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.Vec3;

import java.util.Iterator;

/**
 * A cheap bearing for a cold multilevel pursuit. Look for the foot of three
 * consecutive stairs at this height, starting in the nearest loaded sections.
 * A suggested position can be blocked, stale or entirely decorative. It never
 * becomes a graph node, edge, negative result or movement command here.
 */
final class StairSurvey {
    // These bounds apply only to optional hints, never to graph reachability.
    private static final int CHUNK_RADIUS = 12;
    static final int MAX_WORK = 512;
    private static final int RUN = 3;
    private static final int CELLS_PER_LAYER = 16 * 16;
    private final Vec3 origin;
    private final int rise, y, sourceX, sourceZ;
    private final Iterator<BlockPos.MutableBlockPos> chunks;
    private int chunkX, chunkZ, cell = CELLS_PER_LAYER;
    private int remaining = MAX_WORK;
    private Vec3 best;

    StairSurvey(Vec3 start, Vec3 goal) {
        origin = start;
        rise = goal.y > start.y ? 1 : -1;
        y = Mth.floor(start.y) + (rise < 0 ? -1 : 0);
        sourceX = Mth.floor(start.x) >> 4;
        sourceZ = Mth.floor(start.z) >> 4;
        // For a final flight, look only in the starting chunk and its eight
        // neighbours. Short ledges without nearby stairs keep their normal search.
        int radius = PursuitSearchOrder.spansFloors(goal.y - start.y) ? CHUNK_RADIUS : 1;
        chunks = BlockPos.spiralAround(new BlockPos(sourceX, 0, sourceZ), radius,
                Direction.EAST, Direction.SOUTH).iterator();
    }

    boolean done() { return remaining <= 0; }
    Vec3 entrance() { return best; }

    // One charged unit checks one palette or reads up to eight block states.
    // Never retain a chunk or section between slices.
    int advance(NavigationContext room) {
        remaining--;
        if (cell == CELLS_PER_LAYER) {
            nextSection(room);
            return 0;
        }
        LevelChunk chunk = room.level().getChunkSource().getChunkNow(chunkX, chunkZ);
        if (chunk == null) { cell = CELLS_PER_LAYER; return 0; }
        var section = chunk.getSection(room.level().getSectionIndex(y));
        int reads = 0;
        while (cell < CELLS_PER_LAYER && reads <= TraversalValidator.BLOCK_BATCH - RUN) {
            int x = (chunkX << 4) + (cell & 15);
            int z = (chunkZ << 4) + (cell >> 4);
            cell++;
            if (!room.bounds().contains(x + .5, y + .5, z + .5)) continue;
            BlockState state = section.getBlockState(x & 15, y & 15, z & 15);
            reads++;
            if (!stair(state)) continue;
            Direction facing = state.getValue(StairBlock.FACING);
            int dx = rise * facing.getStepX(), dz = rise * facing.getStepZ();
            Vec3 entry = new Vec3(x + .5 - dx, origin.y, z + .5 - dz);
            if (!room.contains(entry) || best != null && entry.distanceToSqr(origin) >= best.distanceToSqr(origin)) continue;
            int i = 1;
            for (; i < RUN; i++) {
                int nx = x + i * dx, ny = y + i * rise, nz = z + i * dz;
                if (room.level().isOutsideBuildHeight(ny) || !room.bounds().contains(nx + .5, ny + .5, nz + .5)) break;
                LevelChunk column = room.level().getChunkSource().getChunkNow(nx >> 4, nz >> 4);
                if (column == null) break;
                BlockState next = column.getSection(room.level().getSectionIndex(ny)).getBlockState(nx & 15, ny & 15, nz & 15);
                reads++;
                if (!stair(next) || next.getValue(StairBlock.FACING) != facing) break;
            }
            if (i == RUN) best = entry;
        }
        return reads;
    }

    private void nextSection(NavigationContext room) {
        if (room.level().isOutsideBuildHeight(y)) { remaining = 0; return; }
        var bounds = room.bounds();
        for (int skipped = 0; skipped < TraversalValidator.BLOCK_BATCH; skipped++) {
            if (!chunks.hasNext()) { remaining = 0; return; }
            BlockPos pos = chunks.next();
            chunkX = pos.getX();
            chunkZ = pos.getZ();
            int ring = Math.max(Math.abs(chunkX - sourceX), Math.abs(chunkZ - sourceZ));
            double nearest = (ring - 1) * 16 - 1;
            if (best != null && nearest > 0 && best.distanceToSqr(origin) <= nearest * nearest) {
                remaining = 0;
                return;
            }
            int x = chunkX << 4, z = chunkZ << 4;
            if (x >= bounds.maxX || x + 16 <= bounds.minX || z >= bounds.maxZ || z + 16 <= bounds.minZ) continue;
            LevelChunk chunk = room.level().getChunkSource().getChunkNow(chunkX, chunkZ);
            if (chunk != null && chunk.getSection(room.level().getSectionIndex(y)).maybeHas(StairSurvey::stair))
                cell = 0;
            return;
        }
    }

    private static boolean stair(BlockState state) {
        return state.getBlock() instanceof StairBlock && state.getValue(StairBlock.HALF) == Half.BOTTOM;
    }
}
