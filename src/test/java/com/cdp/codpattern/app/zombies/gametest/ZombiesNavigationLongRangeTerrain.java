package com.cdp.codpattern.app.zombies.gametest;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.phys.Vec3;

/** Widths, actual collision blocks and target positions for long-range room tests. */
final class ZombiesNavigationLongRangeTerrain {
    private ZombiesNavigationLongRangeTerrain() { }

    static final int HALL_LIMIT = 4000;
    static final int TOWER_LIMIT = 8000;
    static final int BOTH_LIMIT = 12000;
    private static final int HEIGHT = 100;
    private static final int DISTANCE = 175;
    private static final int FLOORS = 10;

    enum Course {
        STRAIGHT("straight", DISTANCE, 0, HALL_LIMIT), WEAVE("weave", DISTANCE, 0, HALL_LIMIT),
        GATE("gate", DISTANCE, 0, BOTH_LIMIT),
        UP("up", 0, FLOORS, TOWER_LIMIT), DOWN("down", 0, -FLOORS, TOWER_LIMIT),
        BOTH("both", DISTANCE, FLOORS, BOTH_LIMIT), MOVING("moving", DISTANCE, FLOORS, BOTH_LIMIT),
        REVERSE("reverse", DISTANCE, -FLOORS, BOTH_LIMIT),
        OFFSET("offset", DISTANCE, FLOORS, BOTH_LIMIT, true),
        MUTATION("mutation", DISTANCE, FLOORS, BOTH_LIMIT, true),
        COMPACT_UP("compact-up", DISTANCE, 25, BOTH_LIMIT),
        COMPACT_DOWN("compact-down", DISTANCE, -25, BOTH_LIMIT),
        NARROW_UP("narrow-up", 0, 20, TOWER_LIMIT),
        NARROW_DOWN("narrow-down", 0, -20, TOWER_LIMIT),
        NARROW_CROSS_UP("narrow-cross-up", DISTANCE, 20, BOTH_LIMIT),
        NARROW_CROSS_DOWN("narrow-cross-down", DISTANCE, -20, BOTH_LIMIT),
        TERRACE("terrace", DISTANCE, FLOORS, BOTH_LIMIT),
        TERRACE_DOWN("terrace-down", DISTANCE, -FLOORS, BOTH_LIMIT),
        TERRACE_MIRROR("terrace-mirror", DISTANCE, FLOORS, BOTH_LIMIT),
        TERRACE_WIDE("terrace-wide", DISTANCE, FLOORS, BOTH_LIMIT),
        INTERIOR("interior", 140, FLOORS, BOTH_LIMIT, true, 105),
        INTERIOR_DOWN("interior-down", 140, -FLOORS, BOTH_LIMIT, true, 105),
        INTERIOR_FAR("interior-far", 140, FLOORS, BOTH_LIMIT, false, 105),
        DECOY("decoy", DISTANCE, FLOORS, BOTH_LIMIT),
        BLOCKS("blocks", DISTANCE, FLOORS, BOTH_LIMIT, true),
        BRIDGE_UP("bridge-up", DISTANCE, FLOORS, BOTH_LIMIT),
        BRIDGE_DOWN("bridge-down", DISTANCE, -FLOORS, BOTH_LIMIT),
        BRIDGE_COMPACT_DOWN("bridge-compact-down", DISTANCE, -25, BOTH_LIMIT),
        OUT_UP("out-up", DISTANCE, FLOORS, BOTH_LIMIT, true),
        OUT_DOWN("out-down", DISTANCE, -FLOORS, BOTH_LIMIT, true),
        DIAGONAL("diagonal", 140, FLOORS, BOTH_LIMIT, false, 105),
        ATRIUM("atrium", 140, FLOORS, BOTH_LIMIT, true, 105),
        ATRIUM_DOWN("atrium-down", 140, -FLOORS, BOTH_LIMIT, true, 105),
        DISPLACED("displaced", DISTANCE, FLOORS, BOTH_LIMIT, true),
        SIDE("side", 140, FLOORS, BOTH_LIMIT, true, DISTANCE);

        final String id;
        final int length, depth, floors, rise, limit;
        final BlockPos size, spawn;
        final boolean returnHall;

        Course(String id, int distance, int floors, int limit) {
            this(id, distance, floors, limit, false);
        }

        Course(String id, int distance, int floors, int limit, boolean returnHall) {
            this(id, distance, floors, limit, returnHall, 0);
        }

        Course(String id, int distance, int floors, int limit, boolean returnHall, int depth) {
            this.depth = depth;
            this.returnHall = returnHall;
            this.id = "range-" + id;
            this.length = distance;
            this.floors = floors;
            this.rise = floors == 0 ? 0 : HEIGHT / Math.abs(floors);
            if (floors != 0 && Math.abs(floors) * rise != HEIGHT)
                throw new IllegalArgumentException("uneven staircase: " + id);
            this.limit = limit;
            size = new BlockPos(distance + 24, floors == 0 ? 7 : 6 + HEIGHT, depth + 21);
            int farX = returnHall ? 4 : 4 + distance;
            spawn = new BlockPos(floors < 0 ? farX : 4, 1 - Math.min(0, floors) * rise, 10);
        }

        // The side entrance is halfway along the far wall, perpendicular to
        // the line between spawn and target. Both floors require a detour.
        int stairZ() { return this == SIDE ? depth / 2 : depth; }

        int width() {
            return switch (this) {
                case NARROW_UP, NARROW_DOWN, NARROW_CROSS_UP, NARROW_CROSS_DOWN -> 1;
                default -> 3;
            };
        }

        boolean opening(int step, int z, int lane) {
            return step >= rise - 4 && step < rise && z >= lane && z < lane + width();
        }

        boolean bridge() { return this == BRIDGE_UP || this == BRIDGE_DOWN || this == BRIDGE_COMPACT_DOWN; }
        int deckFloor() { return Math.abs(floors) / 2; }
        int flightsBeforeBridge() { return floors < 0 ? -floors - deckFloor() : deckFloor(); }

        Vec3 target() {
            int x = this == DISPLACED ? 24 : floors < 0 || returnHall ? 0 : length;
            int z = this == SIDE || !returnHall ? depth : 0;
            return new Vec3(4.5 + x, 1 + Math.max(0, floors) * rise, 10.5 + z);
        }
    }

    static void build(GameTestHelper helper, Course course) {
        if (course.bridge()) { skybridge(helper, course); return; }
        switch (course) {
            case INTERIOR, INTERIOR_DOWN, INTERIOR_FAR -> { interior(helper, course); return; }
            case TERRACE, TERRACE_DOWN -> { terraces(helper, course, 4, 14, 7); return; }
            case TERRACE_MIRROR -> { terraces(helper, course, 14, 4, 7); return; }
            case TERRACE_WIDE -> { terraces(helper, course, 2, 16, 6); return; }
        }
        if (course.length > 0) hall(helper, course, 0);
        if (course.returnHall) hall(helper, course, HEIGHT);
        if (course == Course.DECOY) sealedStairs(helper);
        if (course.floors != 0)
            tower(helper, course, course.length, course.stairZ(), 0, Math.abs(course.floors), course.returnHall);
    }

    /** The only stairwell is an island in an open floor. Both its doors face west. */
    private static void interior(GameTestHelper helper, Course course) {
        int left = 64, back = 40;
        int maxX = course.size.getX() - 1, maxZ = course.size.getZ() - 1;
        for (int y = 0; y <= HEIGHT; y += HEIGHT) {
            for (int x = 0; x <= maxX; x++) for (int z = 0; z <= maxZ; z++) {
                if (x >= left && x < left + 24 && z >= back && z < back + 21) continue;
                stone(helper, x, z, y, y);
                stone(helper, x, z, y + 5, y + 5);
                if (x == 0 || x == maxX || z == 0 || z == maxZ) stone(helper, x, z, y + 1, y + 4);
            }
        }
        tower(helper, course, left, back, 0, FLOORS, true);
    }

    /** A nearby staircase behind solid walls must not replace the distant walkable route. */
    private static void sealedStairs(GameTestHelper helper) {
        for (int x = 30; x <= 35; x++) for (int z = 5; z <= 11; z++) stone(helper, x, z, 1, 4);
        for (int i = 0; i < 3; i++)
            helper.setBlock(new BlockPos(31 + i, 1 + i, 8),
                    Blocks.STONE_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.EAST));
    }

    static void closeGate(GameTestHelper helper, int gate) {
        for (int z = 1; z <= 15; z++) stone(helper, gate, z, 1, 4);
    }

    private static void hall(GameTestHelper helper, Course course, int y) {
        int end = course.floors != 0 ? course.length - 1 : course.size.getX() - 1;
        for (int x = 0; x <= end; x++) for (int z = 0; z < course.size.getZ(); z++) {
            stone(helper, x, z, y, y);
            stone(helper, x, z, y + 5, y + 5);
            if (x == 0 || z == 0 || z == course.size.getZ() - 1 || x == course.size.getX() - 1
                    || course == Course.GATE && z == 15 && x >= 7 && x <= 143
                    || (course == Course.WEAVE || course == Course.OFFSET) && ((x == 35 || x == 115) && z < 16
                    || (x == 75 || x == 155) && z > 4)) stone(helper, x, z, y + 1, y + 4);
        }
        // Seal the side of the wider atrium that does not lead into the tower.
        if (course.depth > 0) {
            for (int z = 0; z < course.size.getZ(); z++) {
                if (z < course.stairZ() || z > course.stairZ() + 20) stone(helper, course.length, z, y, y + 5);
            }
        }
    }

    /** The only passage between towers is halfway up, rounded down to a complete floor. */
    private static void skybridge(GameTestHelper helper, Course course) {
        int floor = course.deckFloor();
        tower(helper, course, 0, 0, 0, floor, false);
        tower(helper, course, DISTANCE, 0, floor, Math.abs(course.floors), false);
        int deck = floor * course.rise;
        for (int x = 24; x < DISTANCE; x++) for (int z = 0; z <= 20; z++) {
            stone(helper, x, z, deck, deck);
            stone(helper, x, z, deck + 5, deck + 5);
            if (z == 0 || z == 20) stone(helper, x, z, deck + 1, deck + 4);
        }
    }

    /** Parallel flights run in opposite directions. A full floor separates all but the stairwells. */
    private static void tower(GameTestHelper helper, Course course, int offset, int depth,
                              int first, int last, boolean returnHall) {
        int base = first * course.rise;
        int roof = last * course.rise + 5;
        int west = 7, eastEnd = west + course.rise - 1;
        for (int x = 0; x <= 23; x++) for (int z = 0; z <= 20; z++) {
            if (x == 0 || x == 23 || z == 0 || z == 20) {
                boolean doorway = z >= 7 && z <= 13;
                boolean entry = doorway && offset > 0 && x == 0;
                boolean exit = (entry && returnHall) || (doorway && last < Math.abs(course.floors) && x == 23);
                stone(helper, offset + x, depth + z, base, base);
                stone(helper, offset + x, depth + z, base + (entry ? 5 : 1), exit ? roof - 5 : roof);
                if (exit) stone(helper, offset + x, depth + z, roof, roof);
                continue;
            }
            stone(helper, offset + x, depth + z, roof, roof);
            for (int floor = first; floor <= last; floor++) {
                int lane = (floor & 1) == 1 ? 6 : 12;
                int step = (floor & 1) == 1 ? x - west : eastEnd - x;
                if (floor > first && course.opening(step, z, lane)) continue;
                stone(helper, offset + x, depth + z, floor * course.rise, floor * course.rise);
            }
        }
        for (int floor = first; floor < last; floor++) {
            boolean east = (floor & 1) == 0;
            flight(helper, course, floor, offset + (east ? west : eastEnd), depth + (east ? 6 : 12), east);
        }
    }

    private static void flight(GameTestHelper helper, Course course, int floor, int first, int lane, boolean east) {
        int bottom = floor * course.rise;
        var stair = Blocks.STONE_STAIRS.defaultBlockState()
                .setValue(StairBlock.FACING, east ? Direction.EAST : Direction.WEST);
        for (int i = 0; i < course.rise; i++) {
            int x = first + (east ? i : -i);
            stone(helper, x, lane - 1, bottom + 1, bottom + course.rise + 3);
            stone(helper, x, lane + course.width(), bottom + 1, bottom + course.rise + 3);
            for (int z = lane; z < lane + course.width(); z++) {
                stone(helper, x, z, bottom + 1, bottom + i);
                helper.setBlock(new BlockPos(x, bottom + i + 1, z), course == Course.BLOCKS ? Blocks.STONE.defaultBlockState() : stair);
            }
        }
    }

    /** The stairwell shifts seventeen blocks east on each successive floor. */
    private static void terraces(GameTestHelper helper, Course course, int low, int high, int first) {
        int roof = HEIGHT + 5;
        for (int x = 0; x <= DISTANCE + 23; x++) for (int z = 0; z <= 20; z++) {
            if (x == 0 || x == DISTANCE + 23 || z == 0 || z == 20) {
                stone(helper, x, z, 0, roof);
                continue;
            }
            stone(helper, x, z, roof, roof);
            for (int floor = 0; floor <= FLOORS; floor++) {
                int lane = (floor & 1) == 1 ? low : high;
                int step = x - first - 17 * (floor - 1);
                if (floor > 0 && course.opening(step, z, lane)) continue;
                stone(helper, x, z, floor * course.rise, floor * course.rise);
            }
        }
        for (int floor = 0; floor < FLOORS; floor++) {
            flight(helper, course, floor, first + 17 * floor, (floor & 1) == 0 ? low : high, true);
        }
    }

    private static void stone(GameTestHelper helper, int x, int z, int low, int high) {
        for (int y = low; y <= high; y++) helper.setBlock(new BlockPos(x, y, z), Blocks.STONE);
    }
}
