package com.cdp.codpattern.app.zombies.service.navigation;

import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.cdp.codpattern.app.zombies.service.navigation.PursuitSearchOrder.horizontal;

/**
 * Recent approaches in this room. Only coordinates and scan flags survive publication,
 * never a mob, a profile, an edge proof, or a route cursor.
 */
final class RouteHints {
    private static final int CAPACITY = 16;
    private static final int MAX_STEPS = 160;
    private static final int JOIN_STEPS = 12;
    private static final int LIFETIME = 600;
    private static final int TICKS_PER_STEP = 16;
    private static final double RADIUS = 12;
    private static final int JOIN_AHEAD = 6;
    private final Hint[] recent = new Hint[CAPACITY];
    private int cursor;

    private record Hint(Vec3 start, Leg leg, Vec3 goal, long expires, boolean descending, double goalRadiusSq) { }

    /**
     * Built one step at a time while refining a route. Ordinary approaches use a
     * single short hint. Long routes occupy several slots in the same bounded ring.
     */
    static final class Trail {
        private static final int LEG_STEPS = 8 * NavigationTuning.TILE_SIZE;
        private final List<Leg> legs = new ArrayList<>();
        private final boolean split;
        private boolean published;

        Trail() { this(0); }
        Trail(int routeLength) { this(routeLength, false); }
        Trail(int routeLength, boolean intermediate) { split = intermediate || routeLength > MAX_STEPS; }

        // Early handoffs can expose only the outward part of a long trip.
        // A full wave can still be approaching the first handoff while its
        // leader climbs and returns. Budget the unrecorded straight-line
        // remainder too, within the existing limit of one complete ring.
        private int lifetimeSteps(Vec3 goal) {
            if (!split || legs.isEmpty()) return 0;
            int fullLegs = legs.size() - 1;
            var last = legs.get(fullLegs).destinations;
            int known = fullLegs * LEG_STEPS + last.size();
            Vec3 end = last.get(last.size() - 1);
            return (int) Math.min(CAPACITY * LEG_STEPS, known + Math.ceil(end.distanceTo(goal)));
        }

        void append(TraversalEdge edge) {
            // A drop or a door is a break in the walk, not in the trail.
            // Mark its entrance for a fresh detailed scan by each follower.
            boolean scan = edge.action() == TraversalEdge.Action.DROP
                    || edge.action() == TraversalEdge.Action.NATIVE_INTERACTION;
            append(edge.from().feet(), edge.to().feet(), scan);
        }

        void append(Vec3 from, Vec3 to) { append(from, to, false); }

        private void append(Vec3 from, Vec3 to, boolean scan) {
            if (published) throw new IllegalStateException("Published route hint");
            if (from.equals(to)) return;
            Leg last = legs.isEmpty() ? null : legs.get(legs.size() - 1);
            if (last == null || last.destinations.size() >= (split ? LEG_STEPS : MAX_STEPS)) {
                if (legs.size() == (split ? CAPACITY : 1)) return;
                last = new Leg(from, split);
                legs.add(last);
            }
            if (scan) last.needsScan.set(last.destinations.size());
            last.index.put(from, last.destinations.size());
            last.destinations.add(to);
        }
    }

    /** No links retaining another slot after eviction. */
    private static final class Leg {
        private final Vec3 first;
        private final boolean split;
        private final Map<Vec3, Integer> index = new HashMap<>();
        private final List<Vec3> destinations = new ArrayList<>();
        private final BitSet needsScan = new BitSet();
        private Vec3 handoff;

        private Leg(Vec3 first, boolean split) { this.first = first; this.split = split; }

        Guide join(Vec3 origin, Vec3 start, Vec3 goal, boolean descending) {
            // Peers can walk past the scout's start during the cold search.
            // Prefer merging ahead of them without suppressing any ordinary exit.
            int nearest = 0;
            double best = start.distanceToSqr(origin);
            boolean onFloor = sameFloor(start, origin);
            for (int i = 0; i < joinLimit(); i++) {
                Vec3 point = destinations.get(i);
                double distance = start.distanceToSqr(point);
                boolean level = sameFloor(start, point);
                // On a split approach, prefer a point on this floor even
                // if the middle of another flight is closer through the slab.
                boolean closer = distance < best;
                if (split && onFloor != level) closer = level;
                if (closer) {
                    best = distance;
                    nearest = i + 1;
                    onFloor = level;
                }
            }
            // On the arrival floor a sideways push can put the mob outside
            // the endpoint radius. Skip a stub when reaching the trail would
            // cost as much as the remaining steps beyond normal look-ahead.
            if (handoff != null && sameFloor(start, handoff)) {
                int lead = destinations.size() - nearest - JOIN_AHEAD;
                if (lead <= 0 || lead * lead <= best) return null;
            }
            int last = destinations.size() - 1;
            int first = nearest == 0 ? 0 : Math.min(nearest + (split ? 0 : 1), last);
            int limit = Math.min(nearest + JOIN_AHEAD, destinations.size());
            int aim = limit;
            if (split && onFloor) {
                aim = nearest;
                while (aim < limit && sameFloor(start, destinations.get(aim))) aim++;
            }
            Vec3 entry = aim == 0 ? origin : destinations.get(aim - 1);
            return new Guide(this, first, entry, horizontal(entry, goal), descending);
        }

        private static boolean sameFloor(Vec3 a, Vec3 b) { return Math.abs(a.y - b.y) <= .5; }

        // A mob nudged off a long leg can resume midway along that leg.
        // Short hints are still relevant only near their first approach.
        private int joinLimit() { return split ? destinations.size() : Math.min(JOIN_STEPS, destinations.size()); }

        double approachDistance(Vec3 start) {
            double best = Double.POSITIVE_INFINITY;
            for (int i = 0; i < joinLimit(); i++) {
                Vec3 step = destinations.get(i);
                if (sameFloor(start, step)) best = Math.min(best, start.distanceToSqr(step));
            }
            return best;
        }
    }

    void remember(Vec3 start, Trail trail, Vec3 goal, long tick) {
        if (trail == null) return;
        trail.published = true;
        // A crowded stairwell can put the tail several legs behind the leader.
        // Keep the sections together for the expected trip, never extending
        // expiry on use. This clock only controls selection of coordinates.
        long expires = tick + LIFETIME + TICKS_PER_STEP * trail.lifetimeSteps(goal);
        boolean descending = goal.y < start.y;
        // Short approaches converge on a single opening. A different nearby
        // destination can be behind its other wall.
        double radiusSq = PursuitSearchOrder.mode(start, goal) == PursuitSearchOrder.Mode.LOCAL ? 1 : RADIUS * RADIUS;
        for (int i = 0; i < trail.legs.size(); i++) {
            Leg leg = trail.legs.get(i);
            // The final recorded section can itself be an intermediate
            // landing. Do not search from there to the player in this leg.
            Vec3 end = leg.destinations.get(leg.destinations.size() - 1);
            if (leg.split && !end.equals(goal)) leg.handoff = end;
            Vec3 legStart = i == 0 ? start : leg.first;
            recent[cursor] = new Hint(legStart, leg, goal, expires, descending, radiusSq);
            cursor = (cursor + 1) % CAPACITY;
        }
    }

    // Check scheduling proximity in 3D. A jump on the approach stairs must
    // not start a second cold frontier merely by crossing a floor tolerance.
    static boolean nearby(Vec3 a, Vec3 b) { return a.distanceToSqr(b) <= RADIUS * RADIUS; }

    Guide find(Vec3 start, Vec3 goal, long tick) {
        Guide best = null;
        double bestScore = Double.POSITIVE_INFINITY;
        // At a shared endpoint the following leg wins an exact tie. Newest
        // first also handles a publication that wraps around the ring.
        for (int age = 1; age <= CAPACITY; age++) {
            Hint hint = recent[(cursor + CAPACITY - age) % CAPACITY];
            if (hint == null || tick > hint.expires || Math.abs(goal.y - hint.goal.y) > .5) continue;
            // Don't steer a crowd back to the endpoint it is leaving. Within
            // the normal look-ahead, join the next leg or start a fresh search.
            Vec3 end = hint.leg.handoff;
            if (end != null && (start.distanceToSqr(end) <= JOIN_AHEAD * JOIN_AHEAD
                    || Math.abs(end.y - goal.y) > Math.abs(start.y - goal.y) + .5)) continue;
            double goalDrift = goal.distanceToSqr(hint.goal);
            if (goalDrift > hint.goalRadiusSq) continue;
            double originDrift = start.distanceToSqr(hint.start);
            if (Math.abs(start.y - hint.start.y) > 3) originDrift = Double.POSITIVE_INFINITY;
            if (hint.leg.split || originDrift > RADIUS * RADIUS)
                originDrift = Math.min(originDrift, hint.leg.approachDistance(start));
            if (originDrift > RADIUS * RADIUS) continue;
            double score = originDrift + goalDrift;
            if (score < bestScore) {
                Guide candidate = hint.leg.join(hint.start, start, goal, hint.descending);
                if (candidate == null) continue;
                bestScore = score;
                best = candidate;
            }
        }
        return best;
    }

    // One profile failing a step is not a room-wide terrain change.
    // Retire only sections containing that directed transition. A real
    // invalidation of the map still clears all hints.
    void forget(TraversalEdge edge) {
        for (int i = 0; i < recent.length; i++) {
            Hint hint = recent[i];
            if (hint == null) continue;
            Integer step = hint.leg.index.get(edge.from().feet());
            if (step != null && hint.leg.destinations.get(step).equals(edge.to().feet()))
                recent[i] = null;
        }
    }

    void clear() {
        java.util.Arrays.fill(recent, null);
        cursor = 0;
    }

    record Guide(Leg leg, int first, Vec3 entry, double remaining, boolean descending) {
        boolean segmented() { return leg.split; }
        boolean handoff(Vec3 feet) { return feet.equals(leg.handoff); }

        private boolean forward(double dy) {
            return descending ? dy <= NavigationTuning.EPSILON : dy >= -NavigationTuning.EPSILON;
        }

        boolean contains(Vec3 feet) {
            // A diagonal stair may require the ordinary neighbour scan rather
            // than a short connection. It remains a useful point to expand first.
            return leg.index.getOrDefault(feet, -1) >= first;
        }

        boolean prefers(Vec3 feet, TraversalEdge incoming) {
            if (!contains(feet)) return false;
            // Do not reverse height merely to join a trail. A proved step
            // following the trail itself can cross either side of a ridge.
            if (incoming == null || forward(feet.y - incoming.from().feet().y)) return true;
            int previous = leg.index.getOrDefault(incoming.from().feet(), -1);
            return previous >= first && feet.equals(leg.destinations.get(previous));
        }

        Vec3 next(Vec3 feet) {
            int index = leg.index.getOrDefault(feet, -1);
            if (index < first || leg.needsScan.get(index)) return null;
            Vec3 step = leg.destinations.get(index);
            // Step order is authoritative here. The full approach may climb
            // even though this particular step leads down from a low obstacle.
            return feet.distanceToSqr(step) <= 1.5 * 1.5 ? step : null;
        }

        double estimate(Vec3 feet, Vec3 goal) {
            return forward(entry.y - feet.y)
                    ? 2 * horizontal(feet, entry) + remaining : horizontal(feet, goal);
        }
    }
}
