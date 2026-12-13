package com.cdp.codpattern.app.zombies.service.navigation;

import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/** Per-mob pursuit decisions. Never grants route, combat, or recycling credit. */
final class PursuitPolicy {
    // An unboosted jump peaks at ~1.252 blocks. This is an intent tolerance,
    // independent of the stricter standing-surface and collision proofs.
    private static final double JUMP_HEIGHT = 1.30;
    private static final double NEAR_DRIFT = 2;
    private static final double LOCAL_RADIUS = 12;
    private static final double MAX_CONTINUOUS_DRIFT = 32;
    private static final double MAX_FLOOR_DRIFT = 4 * MAX_CONTINUOUS_DRIFT;
    private static final double MAX_SAMPLE_STEP = 3;
    private static final double DIFFERENT_FLOOR = 3;
    private static final double FINAL_APPROACH = 8;
    private static final int PARTIAL_PATH_TICKS = 80;
    private static final int ENDPOINT_STALL_TICKS = 20;
    private static final int LONG_APPROACH_STEPS = 3 * NavigationTuning.TILE_SIZE;

    static boolean longApproach(int steps) { return steps >= LONG_APPROACH_STEPS; }
    static boolean continuousSample(Vec3 previous, Vec3 player) {
        return horizontalDistanceSquared(previous, player) <= MAX_SAMPLE_STEP * MAX_SAMPLE_STEP;
    }
    // A native route may recover while a large search is still queued.
    // Compare both positions to the same supported goal. Walking towards
    // its shadow while stuck on the wrong floor must not restart planning.
    static boolean passedSearch(Vec3 start, Vec3 goal, Vec3 feet) {
        double remaining = Math.abs(feet.y - goal.y);
        if (Math.abs(start.y - goal.y) - remaining >= NavigationTuning.TILE_SIZE) return true;
        return remaining <= DIFFERENT_FLOOR
                && start.distanceTo(goal) - feet.distanceTo(goal) >= 2 * NavigationTuning.TILE_SIZE;
    }

    private UUID following;
    private double originY;
    private long since, lastCloser;
    private Vec3 anchor, closest, lastPlayer;
    private boolean differentFloor, nearApproach, atEndpoint, crossingLanding;

    /**
     * The goal of a long detour is a supported point on the destination floor.
     * Retain its prefix across tile boundaries, but refresh the last few steps
     * against the live player. Compare with the plan, never the preceding tick.
     */
    static boolean keepApproach(Vec3 mob, Vec3 goal, Vec3 previous, Vec3 player, boolean nearTail) {
        if (Math.abs(player.y - goal.y) > JUMP_HEIGHT) return false;
        double drift = horizontalDistanceSquared(player, goal);
        if (drift < NEAR_DRIFT * NEAR_DRIFT) return true;
        // A running player may cross a large hall while the mob is still
        // looking for a way off a distant floor. Reduce the permitted drift
        // as the mob reaches that floor. Discontinuous samples still reset.
        double allowance = Math.max(MAX_CONTINUOUS_DRIFT, Math.min(MAX_FLOOR_DRIFT, Math.abs(mob.y - goal.y)));
        if (nearTail || drift > allowance * allowance) return false;
        // A runner can cross many cells during one cold search. Use the last
        // observation only to distinguish a discontinuity from continuous travel.
        if (drift > LOCAL_RADIUS * LOCAL_RADIUS && !continuousSample(previous, player)) return false;
        return Math.abs(mob.y - player.y) > DIFFERENT_FLOOR
                || Math.min(mob.distanceToSqr(player), mob.distanceToSqr(goal)) > FINAL_APPROACH * FINAL_APPROACH;
    }

    /**
     * Partial paths may circle under a moving player or repeatedly back away
     * from a wall. On one floor only take over near the best approach to a
     * stationary target. Long detours and reachable native paths keep control.
     */
    void observeNative(long now, UUID targetId, Vec3 mob, Vec3 player, boolean nativeCanReach) {
        double distance = horizontalDistanceSquared(mob, player);
        boolean vertical = Math.abs(player.y - mob.y) > DIFFERENT_FLOOR;
        boolean same = targetId.equals(following) && vertical == differentFloor;
        boolean local = distance <= LOCAL_RADIUS * LOCAL_RADIUS;
        // A distant incomplete path can run past the only nearby staircase.
        // Reuse the vertical stall clock even while closing the horizontal gap.
        boolean multiLevel = PursuitSearchOrder.spansFloors(player.y - mob.y);
        boolean continuous = same && continuousSample(lastPlayer, player);
        // A runner can repeatedly leave the local radius just before the stall
        // clock expires. Preserve observation out to twice that radius, but only
        // take MOVE when the mob is underneath the player again.
        boolean trackingRunner = vertical && continuous && distance <= 4 * LOCAL_RADIUS * LOCAL_RADIUS
                && horizontalDistanceSquared(player, anchor) > 1;
        if (nativeCanReach || !local && !trackingRunner && !multiLevel || !vertical && distance <= 4 * 4) {
            reset();
            return;
        }
        boolean changedLevel = Math.abs(mob.y - originY) > JUMP_HEIGHT;
        if (!continuous || changedLevel
                || !vertical && horizontalDistanceSquared(player, anchor) > 1) {
            // A turning flight can have a long, level landing. Only recent
            // physical progress towards the target floor earns this extra turn.
            crossingLanding = continuous && changedLevel && multiLevel && !local
                    && (mob.y - originY) * (player.y - mob.y) > 0;
            following = targetId;
            originY = mob.y;
            differentFloor = vertical;
            anchor = player;
            closest = mob;
            since = lastCloser = now;
        }
        // Ignore the last few centimetres of friction after native movement stops.
        if (!vertical && horizontalDistanceSquared(mob, closest) >= .1 * .1
                && horizontalDistanceSquared(mob, anchor) < horizontalDistanceSquared(closest, anchor)) {
            closest = mob;
            lastCloser = now;
        }
        lastPlayer = player;
        double fromBest = mob.distanceToSqr(closest);
        if (local || !multiLevel) crossingLanding = false;
        nearApproach = vertical ? local || multiLevel : fromBest <= 3 * 3;
        atEndpoint = fromBest <= .5 * .5 && horizontalDistanceSquared(anchor, player) <= .25 * .25;
    }

    boolean needsDetour(long now, UUID targetId) {
        if (!targetId.equals(following) || !nearApproach) return false;
        if (differentFloor) return now - since >= (crossingLanding ? 2 : 1) * PARTIAL_PATH_TICKS;
        // A stopped partial path at a fixed obstruction is conclusive sooner
        // than one which may still be moving around it.
        return now - lastCloser >= ENDPOINT_STALL_TICKS
                && (atEndpoint || now - since >= PARTIAL_PATH_TICKS);
    }

    void reset() {
        following = null;
    }

    private static double horizontalDistanceSquared(Vec3 a, Vec3 b) {
        double dx = a.x - b.x, dz = a.z - b.z;
        return dx * dx + dz * dz;
    }
}
