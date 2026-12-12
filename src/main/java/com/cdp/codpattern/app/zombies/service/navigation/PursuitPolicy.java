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
    private static final double MAX_PEER_HEIGHT = 4;
    private static final double MAX_PEER_RADIUS = 3;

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

    static boolean nearby(Vec3 feet, Vec3 peer) {
        return feet.distanceToSqr(peer) < MAX_PEER_HEIGHT * MAX_PEER_HEIGHT + MAX_PEER_RADIUS * MAX_PEER_RADIUS;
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

    // The first edge off a non-centred spawn is frequently a precise
    // correction on level ground. It can be starved by the same stream of
    // passing mobs as a WALK. Only waive all extra spacing on level edges.
    static boolean levelApproach(TraversalEdge edge) {
        return (edge.action() == TraversalEdge.Action.WALK || edge.action() == TraversalEdge.Action.PRECISE_MOVE)
                && Math.abs(edge.to().feet().y - edge.from().feet().y) <= NavigationTuning.EPSILON;
    }

    /**
     * A narrow entrance can be approached from opposite sides. The shared
     * outgoing step distinguishes a merge from unrelated crossing traffic.
     * Let a peer clear the entrance first. Among arrivals at the same point,
     * physical proximity and then entity id give a strict local order.
     */
    static boolean clearingEntrance(TraversalEdge approach, TraversalEdge exit, Vec3 feet,
                                    TraversalEdge peer, TraversalEdge peerExit, Vec3 other,
                                    boolean peerFirstOnTie) {
        if (exit == null) return false;
        Vec3 corner = approach.to().feet(), onward = exit.to().feet();
        double distance = feet.distanceToSqr(corner);
        double occupied = other.distanceToSqr(corner);
        if (distance > 1.75 * 1.75 || occupied >= 1 || Math.abs(other.y - corner.y) > .5) return false;
        Vec3 start = peer.from().feet(), end = peer.to().feet();
        if (start.equals(corner) && end.equals(onward)) {
            // Hold the last stair before a sharp turn until the landing is
            // clear. Once in the straight lane, ordinary following and its
            // bounded merge priority already handle a leader in front.
            Vec3 from = approach.from().feet();
            double dx = corner.x - from.x, dz = corner.z - from.z;
            double ex = onward.x - corner.x, ez = onward.z - corner.z;
            return dx * ex + dz * ez <= Math.abs(dx * ez - dz * ex);
        }
        if (peerExit == null || !end.equals(corner) || !peerExit.to().feet().equals(onward)
                || !levelApproach(peer) || start.equals(approach.from().feet())) return false;
        return occupied < distance || occupied == distance && peerFirstOnTie;
    }

    /** Leave braking room on the same directed passage, especially at the lip of a stair. */
    static boolean followingTooClosely(Vec3 feet, TraversalEdge edge, Vec3 peer, TraversalEdge ahead,
                                       double combinedRadius, boolean merging) {
        double x = peer.x - feet.x, z = peer.z - feet.z;
        // A vanilla jump temporarily adds up to 1.25 blocks to the step separation.
        if (Math.abs(feet.y - peer.y) > MAX_PEER_HEIGHT || x * x + z * z >= MAX_PEER_RADIUS * MAX_PEER_RADIUS)
            return false;
        boolean stairs = edge.action() == TraversalEdge.Action.STEP || ahead.action() == TraversalEdge.Action.STEP;
        // At the foot of a flight, a long-waiting follower can get cut
        // off by successive arrivals from another lane. Keep body clearance
        // here, and restore the full gap as soon as the leader rises or falls.
        boolean atMerge = merging && Math.abs(feet.y - peer.y) <= NavigationTuning.EPSILON;
        double gap = atMerge ? combinedRadius : combinedRadius + (stairs ? 1 : .7);
        if (x * x + z * z >= gap * gap) return false;
        Vec3 start = edge.from().feet(), end = edge.to().feet();
        double dx = end.x - start.x, dz = end.z - start.z;
        if (x * dx + z * dz <= 0) return false;
        Vec3 otherStart = ahead.from().feet(), otherEnd = ahead.to().feet();
        if (Math.abs(end.y - otherEnd.y) > (stairs ? 3 : .5)) return false;
        if (dx * (otherEnd.x - otherStart.x) + dz * (otherEnd.z - otherStart.z) <= 0) return false;
        double cross = x * dz - z * dx;
        double width = combinedRadius + .15;
        return cross * cross < width * width * (dx * dx + dz * dz);
    }

    private static double horizontalDistanceSquared(Vec3 a, Vec3 b) {
        double dx = a.x - b.x, dz = a.z - b.z;
        return dx * dx + dz * dz;
    }
}
