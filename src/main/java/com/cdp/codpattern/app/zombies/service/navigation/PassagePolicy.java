package com.cdp.codpattern.app.zombies.service.navigation;

import net.minecraft.world.phys.Vec3;

/** Geometry and ordering for a shared entrance. Never grants progress or changes a deadline. */
final class PassagePolicy {
    private static final int MERGE_LOOKAHEAD = 3;
    private static final double MAX_PEER_HEIGHT = 4;
    private static final double MAX_PEER_RADIUS = 3;
    static final double REJOIN_RADIUS = 1.5;
    private static final double REJOIN_WIDTH = .75;
    private static final double OPENING_TOLERANCE = .35;
    private static final double OPENING_WIDTH = .18;

    private PassagePolicy() { }

    static boolean nearby(Vec3 feet, Vec3 peer) {
        return feet.distanceToSqr(peer) < MAX_PEER_HEIGHT * MAX_PEER_HEIGHT + MAX_PEER_RADIUS * MAX_PEER_RADIUS;
    }

    // The first edge off a non-centred spawn is frequently a precise
    // correction on level ground. It can be starved by the same stream of
    // passing mobs as a WALK. Only waive all extra spacing on level edges.
    static boolean levelApproach(TraversalEdge edge) {
        return (edge.action() == TraversalEdge.Action.WALK || edge.action() == TraversalEdge.Action.PRECISE_MOVE)
                && Math.abs(edge.to().feet().y - edge.from().feet().y) <= NavigationTuning.EPSILON;
    }

    static boolean preciseExit(TraversalEdge approach, TraversalEdge exit) {
        return exit != null && exit.action() == TraversalEdge.Action.PRECISE_MOVE
                && approach.to().equals(exit.from()) && levelApproach(approach) && levelApproach(exit);
    }

    // The first step of a flight can be as cramped as a turn. This rule
    // controls spacing only. A rising exit still needs its full step proof.
    static boolean mergeExit(TraversalEdge approach, TraversalEdge exit) {
        return preciseExit(approach, exit) || (exit != null && exit.action() == TraversalEdge.Action.STEP
                && approach.to().equals(exit.from()) && levelApproach(approach));
    }

    // Look ahead only as far as a nearby peer could still be clearing the
    // same turn. No world queries or per-tick copies of a route are needed.
    static int firstPassageStep(RouteExecutionState state) {
        if (state.plan == null) return -1;
        var edges = state.plan.edges();
        int end = Math.min(edges.size(), state.edgeIndex + MERGE_LOOKAHEAD + 1);
        for (int i = state.edgeIndex; i < end; i++) {
            TraversalEdge edge = edges.get(i);
            if (needsClearance(edge)) return i;
            if (!levelApproach(edge)) break;
        }
        return -1;
    }

    private static boolean needsClearance(TraversalEdge edge) {
        return edge.action() == TraversalEdge.Action.PRECISE_MOVE || edge.action() == TraversalEdge.Action.STEP;
    }

    /**
     * A push can leave the rear mob several short segments before the turn.
     * Check a few adjacent steps, including the leader's last completed ones.
     * Only a nearby body on the same directed passage may cause a wait.
     */
    static boolean clearingLane(RouteExecutionState rear, int first, Vec3 feet,
                                RouteExecutionState peer, Vec3 other, double combinedRadius) {
        double gap = combinedRadius + 1;
        if (first < 0 || feet.distanceToSqr(other) >= gap * gap) return false;
        var route = rear.plan.edges();
        var ahead = peer.plan.edges();
        int limit = Math.min(route.size(), rear.edgeIndex + MERGE_LOOKAHEAD + 1);
        int previous = Math.max(0, peer.edgeIndex - MERGE_LOOKAHEAD);
        for (int i = first; i < limit; i++) {
            TraversalEdge step = route.get(i);
            if (step.action() == TraversalEdge.Action.NATIVE_INTERACTION || step.action() == TraversalEdge.Action.DROP)
                break;
            if (!needsClearance(step) || feet.distanceToSqr(step.from().feet()) > MAX_PEER_RADIUS * MAX_PEER_RADIUS)
                continue;
            for (int j = peer.edgeIndex; j >= previous; j--) {
                TraversalEdge traversed = ahead.get(j);
                if (traversed.action() == TraversalEdge.Action.DROP || traversed.action() == TraversalEdge.Action.NATIVE_INTERACTION)
                    break;
                if (!sameLane(step, traversed)) continue;
                Vec3 exit = step.to().feet();
                if (j < peer.edgeIndex || other.distanceToSqr(exit) < feet.distanceToSqr(exit)) return true;
            }
        }
        return false;
    }

    // Tangents and midpoints can describe the same opening. Match both points
    // so adjacent lanes and a pair travelling in opposite directions stay separate.
    static boolean sameOpening(TraversalEdge approach, TraversalEdge exit,
                               TraversalEdge peer, TraversalEdge peerExit) {
        return mergeExit(approach, exit) && mergeExit(peer, peerExit) && sameLane(exit, peerExit);
    }

    // Only peers aligning on this floor may still share movement evidence
    // after one of them resumes. A rising step has its own arrival proof.
    static boolean samePreciseOpening(RouteExecutionState rear, RouteExecutionState ahead) {
        TraversalEdge exit = rear.nextEdge(), other = ahead.nextEdge();
        return preciseExit(rear.edge(), exit) && preciseExit(ahead.edge(), other)
                && Math.abs(exit.to().feet().y - other.to().feet().y) <= NavigationTuning.EPSILON
                && sameLane(exit, other);
    }

    // Look back only along the straight stretch that the peer is still
    // walking. Matching a completed step avoids borrowing traffic from
    // another lane, a different floor or the approach to a crossing.
    static boolean clearedOpening(TraversalEdge exit, RouteExecutionState peer, Vec3 other) {
        if (peer.plan == null || peer.edgeIndex == 0) return false;
        Vec3 at = exit.from().feet(), to = exit.to().feet();
        if (other.distanceToSqr(at) > MAX_PEER_RADIUS * MAX_PEER_RADIUS
                || Math.abs(other.y - at.y) > NavigationTuning.EPSILON
                || !insideExit(other, at, to.x - at.x, to.z - at.z, .45, OPENING_WIDTH)) return false;
        var edges = peer.plan.edges();
        int first = Math.max(0, peer.edgeIndex - MERGE_LOOKAHEAD);
        for (int i = peer.edgeIndex - 1; i >= first; i--) {
            TraversalEdge step = edges.get(i);
            if (!levelApproach(step)) return false;
            if (step.action() == TraversalEdge.Action.PRECISE_MOVE && sameLane(exit, step)) return true;
        }
        return false;
    }

    private static boolean sameLane(TraversalEdge exit, TraversalEdge peerExit) {
        Vec3 a = exit.from().feet(), b = exit.to().feet();
        Vec3 c = peerExit.from().feet(), d = peerExit.to().feet();
        return a.distanceToSqr(c) < OPENING_TOLERANCE * OPENING_TOLERANCE
                && b.distanceToSqr(d) < OPENING_TOLERANCE * OPENING_TOLERANCE
                && (b.x - a.x) * (d.x - c.x) + (b.z - a.z) * (d.z - c.z) > 0;
    }

    // Projecting a pushed mob onto two converging approaches can put each
    // "in front" of the other. Honour the same merge order on both sides:
    // the mob clearing the corner must not brake for the one letting it out.
    static boolean waitForPeer(TraversalEdge approach, TraversalEdge exit, Vec3 feet,
                               TraversalEdge peer, TraversalEdge peerExit, Vec3 other,
                               boolean peerFirstOnTie, boolean following) {
        if (sameOpening(approach, exit, peer, peerExit)) {
            if (feet.distanceToSqr(approach.to().feet()) < 3 && other.distanceToSqr(peer.to().feet()) < 3) {
                // A push through the entrance increases the distance to the old corner.
                // Order by the outgoing endpoint so that body can keep moving.
                double own = feet.distanceToSqr(exit.to().feet());
                double theirs = other.distanceToSqr(peerExit.to().feet());
                return theirs < own || theirs == own && peerFirstOnTie;
            }
        }
        if (following)
            return !clearingEntrance(peer, peerExit, other, approach, exit, feet, !peerFirstOnTie);
        return clearingEntrance(approach, exit, feet, peer, peerExit, other, peerFirstOnTie);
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

    /**
     * A push can carry a follower past the point where several lanes merge.
     * Consider continuing along the outgoing walk only within its local lane.
     * The caller must still prove both the current support and the live sweep.
     */
    static boolean pastMerge(TraversalEdge approach, TraversalEdge exit, Vec3 feet) {
        if (exit == null || exit.action() != TraversalEdge.Action.WALK
                || !approach.to().equals(exit.from()) || !levelApproach(approach)) return false;
        Vec3 from = approach.from().feet(), at = exit.from().feet(), to = exit.to().feet();
        if (Math.abs(feet.y - at.y) > NavigationTuning.EPSILON || Math.abs(to.y - at.y) > NavigationTuning.EPSILON
                || feet.distanceToSqr(at) > REJOIN_RADIUS * REJOIN_RADIUS) return false;
        double dx = to.x - at.x, dz = to.z - at.z;
        if ((at.x - from.x) * dx + (at.z - from.z) * dz < 0) return false;
        return insideExit(feet, at, dx, dz, .2, REJOIN_WIDTH);
    }

    // A body stopped against the near face can already project past the
    // alignment point. Require a push well into the lane before adopting it.
    static boolean pastOpening(TraversalEdge approach, TraversalEdge exit, Vec3 feet) {
        if (!preciseExit(approach, exit)) return false;
        Vec3 at = exit.from().feet(), to = exit.to().feet();
        if (feet.distanceToSqr(at) > REJOIN_RADIUS * REJOIN_RADIUS || Math.abs(feet.y - at.y) > NavigationTuning.EPSILON)
            return false;
        double dx = to.x - at.x, dz = to.z - at.z;
        return dx * dx + dz * dz >= .5 * .5 && insideExit(feet, at, dx, dz, .45, OPENING_WIDTH);
    }

    /** Lateral alignment can trigger a new sweep, never confirm a turn by itself. */
    static boolean linedUp(TraversalEdge exit, Vec3 feet, double width) {
        Vec3 at = exit.from().feet(), to = exit.to().feet();
        double dx = to.x - at.x, dz = to.z - at.z;
        return inLane(feet.x - at.x, feet.z - at.z, dx, dz, width);
    }

    private static boolean inLane(double x, double z, double dx, double dz, double width) {
        double cross = x * dz - z * dx;
        return (dx != 0 || dz != 0) && cross * cross <= width * width * (dx * dx + dz * dz);
    }

    private static boolean insideExit(Vec3 feet, Vec3 at, double dx, double dz, double advance, double width) {
        double x = feet.x - at.x, z = feet.z - at.z;
        double along = x * dx + z * dz;
        double lengthSquared = dx * dx + dz * dz;
        return along > 0 && along * along >= advance * advance * lengthSquared
                && inLane(x, z, dx, dz, width);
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
}
