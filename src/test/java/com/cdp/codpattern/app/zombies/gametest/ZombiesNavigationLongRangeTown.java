package com.cdp.codpattern.app.zombies.gametest;

import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.phys.Vec3;

import java.util.Map;

import static com.cdp.codpattern.app.zombies.gametest.ZombiesNavigationLongRangeTerrain.Course;
import static com.cdp.codpattern.app.zombies.gametest.ZombiesNavigationShapeChecks.*;

/** Optional real blocks on six of the long routes. Keep the same tower, spawns and deadlines. */
enum ZombiesNavigationLongRangeTown {
    QUARTER, HALVES, TABLE;

    private static final int START = 84, END = 92;
    private static final double MIDPOINT = (START + END + 1) / 2.0;

    static ZombiesNavigationLongRangeTown install(GameTestHelper helper, Course course, int count) {
        if (!Boolean.getBoolean("codpattern.zombies.navigationYuushya")) return null;
        var lane = switch (course) {
            case STRAIGHT, NARROW_CROSS_UP -> QUARTER;
            case BOTH, NARROW_CROSS_DOWN -> HALVES;
            case REVERSE -> count == 1 ? TABLE : null;
            case MOVING -> count == 8 ? TABLE : null;
            default -> null;
        };
        if (lane != null) lane.build(helper);
        return lane;
    }

    private void build(GameTestHelper helper) {
        helper.assertTrue(version().equals(System.getProperty("codpattern.zombies.navigationYuushyaVersion")),
                "unexpected Yuushya version in long-range trial");
        var cube = block("white_worn_concrete");
        var south = side(this != HALVES, "south");
        var north = side(false, "north");
        var folded = table("south", "1");
        // The ridge spans the full hall. In both directions, following the route
        // requires at least one step opposite to the overall change in height.
        for (int z = 1; z < 20; z++) {
            for (int x = 47; x <= 53; x++) helper.setBlock(new BlockPos(x, 1, z), switch (x) {
                case 47, 53 -> quarters("bottom", "none");
                case 48, 52 -> block("slab_white_concrete", "type", "bottom");
                case 49, 51 -> quarters("bottom", "both");
                default -> cube;
            });
            for (int x = START; x <= END; x++) {
                helper.setBlock(new BlockPos(x, 0, z), cube);
                for (int y = 1; y <= 4; y++) {
                    var at = new BlockPos(x, y, z);
                    if (z == 10 && this == TABLE) {
                        if (y == 1) helper.setBlock(at, folded);
                    } else helper.setBlock(at, z == 10 ? south : z == 9 && this == HALVES ? north : cube);
                }
            }
        }
    }

    final class Crossing {
        private long crossed = -1;
        private double passZ, passY;
        private int jumps;
        private boolean airborne;

        void observe(GameTestHelper helper, Mob mob, Vec3 relative, long tick) {
            if (relative.x < START || relative.x >= END + 1) return;
            if (!airborne && !mob.onGround() && mob.getDeltaMovement().y > 0) jumps++;
            airborne = !mob.onGround();
            if (crossed >= 0 || Math.abs(relative.x - MIDPOINT) > .75) return;
            helper.assertTrue(!helper.getLevel().getBlockCollisions(mob, mob.getBoundingBox().deflate(1.0E-7))
                    .iterator().hasNext(), "body clipped the Yuushya passage");
            crossed = tick;
            passZ = relative.z;
            passY = relative.y;
        }

        void check(GameTestHelper helper, long tick) {
            helper.assertTrue(crossed >= 0 && crossed < tick, "missed Yuushya passage before arrival");
        }

        void report(Map<String, Object> result) {
            result.put("townGate", ZombiesNavigationLongRangeTown.this.name());
            result.put("crossing", crossed);
            result.put("passZ", passZ);
            result.put("passY", passY);
            result.put("airLifts", jumps);
        }
    }
}
