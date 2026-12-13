package com.cdp.codpattern.app.zombies.service.navigation;

import net.minecraft.world.phys.Vec3;

import static com.cdp.codpattern.app.zombies.service.navigation.NavigationTuning.TILE_SIZE;

/**
 * Queue order and optional single-step probes for long pursuits.
 * Only proved edges enter the queue. Nothing here is a reachability or collision test.
 */
final class PursuitSearchOrder {
    private static final double DIRECTION_WEIGHT = 1.25;
    private static final int PROBE_DISTANCE = 4 * TILE_SIZE;
    static final int MAX_FOCUSED_ENTRIES = 1024;
    private static final double SAME_LEVEL = .5;
    // Switchback flights may be offset by a full landing and a few steps.
    private static final int LANDING_RADIUS = 2 * TILE_SIZE;
    // Local exits, the perimeter or sparse corridors, then the remaining floor.
    private static final int BANDS_PER_LEVEL = 3;
    private static final int FINAL_RADIUS_SQUARED = 3 * 3;

    enum Mode {
        LOCAL, ASCENT, DESCENT, MULTI_LEVEL, HORIZONTAL;

        boolean coarseFirst() { return this == ASCENT || this == MULTI_LEVEL; }
        boolean longRange() { return this == MULTI_LEVEL || this == HORIZONTAL; }
        boolean surveysStairs() { return this == MULTI_LEVEL || this == DESCENT; }
    }

    static boolean spansFloors(double rise) { return Math.abs(rise) >= 2 * TILE_SIZE; }

    static Mode mode(Vec3 start, Vec3 target) {
        double rise = target.y - start.y;
        if (spansFloors(rise)) return Mode.MULTI_LEVEL;
        if (rise > 3) return Mode.ASCENT;
        // The last flight still needs coordination. Keep the ordinary
        // detailed search here, including possible drop exits.
        if (rise < -3) return Mode.DESCENT;
        if (horizontal(start, target) >= 3 * TILE_SIZE) return Mode.HORIZONTAL;
        return Mode.LOCAL;
    }

    /** Keep a fractional lane across successive cells in a short, level corridor.
     * Each step is a suggestion and has to clear the ordinary connection proof. */
    static Vec3 alongCorridor(Vec3 feet, Vec3 target, boolean guided) {
        if (Math.abs(feet.y - target.y) > NavigationTuning.EPSILON) return null;
        boolean centredX = feet.x == Math.floor(feet.x) + .5;
        boolean centredZ = feet.z == Math.floor(feet.z) + .5;
        // At a junction, let the detailed search find the guide's entrance.
        // Inside an offset lane, slight lateral differences can prevent an
        // exact match with every recorded step. Try this mob's own line.
        if (guided && centredX && centredZ) return null;
        double dx = target.x - feet.x, dz = target.z - feet.z;
        if (Math.abs(dx) > 1.5 && Math.abs(dz) <= .5 && centredX)
            return feet.add(Math.signum(dx), 0, 0);
        if (Math.abs(dz) > 1.5 && Math.abs(dx) <= .5 && centredZ)
            return feet.add(0, 0, Math.signum(dz));
        return null;
    }

    static double horizontal(Vec3 from, Vec3 to) {
        return Math.hypot(from.x - to.x, from.z - to.z);
    }

    /**
     * Prioritize promising exits during a cold pursuit across a large height gap.
     * A junction can only enter the queue via a real connection. A missed probe
     * adds no new nodes or world reads of its own and never prunes the frontier.
     */
    static boolean probeAscent(Vec3 start, Vec3 goal, Vec3 at, double distance, TraversalEdge incoming) {
        if (goal.y - start.y < TILE_SIZE || at.y > goal.y + .5) return false;
        if (at.y >= goal.y - .5) return true;
        if (incoming != null && incoming.action() == TraversalEdge.Action.STEP && at.y > incoming.from().feet().y)
            return true;
        if (distance > PROBE_DISTANCE || at.y < start.y - .5) return false;
        if (onAxis(at, start) || onAxis(at, goal)) return true;
        // Join a target axis diagonally instead of imposing a right-angle detour.
        return Math.abs(Math.abs(at.x - start.x) - Math.abs(at.z - start.z)) < .5
                && (between(at.x, start.x, goal.x) || between(at.z, start.z, goal.z));
    }

    private static boolean between(double value, double a, double b) {
        return value > Math.min(a, b) && value < Math.max(a, b);
    }

    private static boolean onAxis(Vec3 at, Vec3 point) {
        return Math.abs(at.x - point.x) < .5 || Math.abs(at.z - point.z) < .5;
    }

    private final Vec3 start, target;
    private final boolean nearProjection;
    private final Mode mode;
    private final double directBudget;
    private final AxisLimit west = new AxisLimit(), east = new AxisLimit(), north = new AxisLimit(), south = new AxisLimit();
    private Vec3 opening, landing, entrance;
    private double entranceBudget;
    private int focusedEntries;

    // A visible run of stairs need not lead to the player. Bound the influence
    // of the hint, then resume ordinary exploration with the same frontier.
    void suggestEntrance(Vec3 hint) {
        entrance = hint;
        if (hint != null) entranceBudget = horizontal(start, hint) + TILE_SIZE;
    }

    PursuitSearchOrder(Vec3 start, Vec3 target) {
        this.start = start;
        this.target = target;
        mode = mode(start, target);
        nearProjection = horizontal(start, target) <= 4 * TILE_SIZE;
        // Ordinary walls should still get a close-fitting detour. Prefer the
        // sparse grid only after a tile of extra travel or a long crossing.
        directBudget = Math.min(start.distanceTo(target) + TILE_SIZE, 8 * TILE_SIZE);
    }

    // A half-step at the lip of a stair leaves little room for the next mob.
    // Try centre-to-centre steps here first. The regular deferred scan keeps
    // narrow exits and drops available if the suggested descent is blocked.
    boolean prefersStairCentres(Vec3 feet) {
        if (mode != Mode.DESCENT || entrance == null || feet.y <= target.y + SAME_LEVEL) return false;
        return feet.y < start.y - SAME_LEVEL || horizontal(feet, entrance) <= 3;
    }

    // Called once per enqueue. Only proved positions update the four limits.
    // Store the result on the queue entry so later discoveries cannot change
    // the ordering of elements already in the tree.
    int enqueueBand(Vec3 feet) {
        if (mode == Mode.DESCENT) {
            // An earlier detailed scan may already have cached a fractional
            // exit. Let the walk to the lip compete with that half step until
            // the mob can make a full block of progress towards the goal.
            if (entrance != null && ++focusedEntries > MAX_FOCUSED_ENTRIES) entrance = null;
            return (int) Math.ceil(Math.abs(feet.y - target.y) - Math.abs(start.y - target.y));
        }
        if (mode == Mode.HORIZONTAL) {
            boolean corridor = onCorridor(start, feet);
            return corridor || nearDirectLine(feet) || feet.distanceToSqr(target) < FINAL_RADIUS_SQUARED ? 0 : 1;
        }
        int level = (int) Math.round(2 * Math.abs(feet.y - target.y));
        int base = BANDS_PER_LEVEL * level;
        if (Math.abs(feet.y - start.y) >= SAME_LEVEL) {
            // Only the most advanced landing needs a separate origin. Search
            // locally for the return flight, then use sparse corridors across
            // long intermediate floors instead of filling the entire deck.
            if (Math.abs(feet.y - target.y) < SAME_LEVEL) return base;
            if (landing == null || Math.abs(feet.y - target.y) < Math.abs(landing.y - target.y))
                landing = feet;
            if (!onLanding(feet) || horizontal(landing, feet) <= LANDING_RADIUS) return base;
            return base + (onCorridor(landing, feet) ? 1 : 2);
        }
        if (entrance != null) {
            if (++focusedEntries > MAX_FOCUSED_ENTRIES) entrance = null;
            else if (horizontal(start, feet) + horizontal(feet, entrance) <= entranceBudget) return base;
        }
        // A pursuit can restart on any landing, including after a handoff.
        // Give the first flight the same local search as each later one.
        if (horizontal(start, feet) <= LANDING_RADIUS) return base;
        // On the first floor the stairs can be along a side wall, nowhere
        // near the target projection. Try the rim of the explored area before
        // filling its interior. Observe both axes even when the first is at its limit.
        double dx = feet.x - start.x, dz = feet.z - start.z;
        boolean alongX = (dx < 0 ? west : east).visit(Math.abs(dx), feet);
        boolean alongZ = (dz < 0 ? north : south).visit(Math.abs(dz), feet);
        if (nearOpening(feet)) return base;
        // A single long cardinal run can push both limits past a diagonal
        // exit. Keep those four bearings available in open halls as well.
        boolean diagonal = nearProjection && Math.abs(Math.abs(dx) - Math.abs(dz)) < .5;
        return base + (alongX || alongZ || diagonal ? 1 : 2);
    }

    // After many nodes at the same limit, a step beyond it may be a side
    // entrance. Look around that landing before continuing along the wall.
    private final class AxisLimit {
        private double extent = TILE_SIZE;
        private int visits;

        boolean visit(double distance, Vec3 feet) {
            if (distance < extent) return false;
            if (distance > extent) {
                if (visits >= 2 * TILE_SIZE) opening = feet;
                extent = distance;
                visits = 0;
            }
            visits++;
            return true;
        }
    }

    private boolean nearOpening(Vec3 feet) {
        return opening != null && feet.distanceToSqr(opening) <= TILE_SIZE * TILE_SIZE;
    }

    private boolean nearDirectLine(Vec3 feet) {
        return feet.distanceTo(start) + feet.distanceTo(target) <= directBudget;
    }

    private static boolean onGrid(double delta) {
        return Math.round(Math.abs(delta)) % TILE_SIZE == 0;
    }

    private static boolean onCorridor(Vec3 origin, Vec3 feet) {
        return onGrid(feet.x - origin.x) || onGrid(feet.z - origin.z);
    }

    private boolean onLanding(Vec3 feet) {
        return landing != null && Math.abs(landing.y - feet.y) < SAME_LEVEL;
    }

    // Only a proved walk off the flight can start a new leg. Moving
    // towards the horizontal projection of the player earns no height gain.
    double landingGain(TraversalEdge incoming) {
        if (mode != Mode.MULTI_LEVEL || incoming == null || incoming.action() != TraversalEdge.Action.WALK) return 0;
        return Math.abs(start.y - target.y) - Math.abs(incoming.to().feet().y - target.y);
    }

    double score(Vec3 feet, double cost, int band) {
        if (mode == Mode.DESCENT)
            return cost + DIRECTION_WEIGHT * feet.distanceTo(band == 0 && entrance != null ? entrance : target);
        if (mode == Mode.HORIZONTAL) return cost + (nearDirectLine(feet) ? 1 : DIRECTION_WEIGHT) * feet.distanceTo(target);
        if (entrance != null && Math.abs(start.y - feet.y) < SAME_LEVEL)
            return cost + DIRECTION_WEIGHT * horizontal(feet, entrance);
        if (band % BANDS_PER_LEVEL != 0) {
            // With no useful player bearing, reward straight outward travel.
            // Measuring the two axes separately pulls an entire wave into a
            // side wall. The perimeter band already covers tangential exits.
            boolean intermediate = onLanding(feet);
            Vec3 origin = intermediate ? landing : start;
            boolean outward = intermediate ? horizontal(origin, target) <= 4 * TILE_SIZE : nearProjection;
            return outward ? cost - DIRECTION_WEIGHT * horizontal(origin, feet)
                    : cost + DIRECTION_WEIGHT * horizontal(feet, target);
        }
        // On a landing the next flight can be behind the mob or to either side.
        if (Math.abs(feet.y - target.y) < SAME_LEVEL) return cost + DIRECTION_WEIGHT * horizontal(feet, target);
        // Try the eight straight bearings first without changing the recorded cost.
        Vec3 origin = onLanding(feet) ? landing : start;
        double dx = Math.abs(feet.x - origin.x), dz = Math.abs(feet.z - origin.z);
        return onAxis(feet, origin) || Math.abs(dx - dz) < .5 ? cost - TILE_SIZE : cost;
    }

    /**
     * Try the next step of a flight or straight hall before opening a full scan.
     * Probe at most one adjacent position. Open normal exits at tile intervals,
     * at the end of a run and near the target. A rejected probe falls back at once.
     */
    Vec3 continuation(TraversalEdge incoming) {
        // A short descent must keep its side exits at each step.
        if (!mode.longRange() || incoming == null) return null;
        Vec3 at = incoming.to().feet();
        if (at.distanceToSqr(target) < FINAL_RADIUS_SQUARED
                || entrance != null && at.distanceToSqr(entrance) < FINAL_RADIUS_SQUARED) return null;
        Vec3 step = at.subtract(incoming.from().feet());
        if (incoming.action() == TraversalEdge.Action.STEP && step.lengthSqr() <= 2 + NavigationTuning.EPSILON
                && step.y * (target.y - at.y) > 0) return at.add(step);
        if (incoming.action() != TraversalEdge.Action.WALK) return null;
        // Diagonal runs across a broad floor can be long too.
        double lengthSquared = step.lengthSqr();
        if (lengthSquared != 1 && (mode == Mode.HORIZONTAL || lengthSquared != 2)) return null;
        // Keep all exits around the starting point. The first flight can be just
        // behind the mob, on the other side of a short railing.
        boolean intermediate = onLanding(at);
        Vec3 origin = intermediate ? landing : start;
        int radius = mode == Mode.HORIZONTAL ? TILE_SIZE : LANDING_RADIUS;
        if (at.distanceToSqr(origin) <= radius * radius || nearOpening(at)) return null;
        double axis = step.x != 0 ? at.x - origin.x : at.z - origin.z;
        if (onGrid(axis)) return null;
        if (mode == Mode.HORIZONTAL) return nearDirectLine(at) ? null : at.add(step);
        boolean onDestinationFloor = Math.abs(at.y - target.y) <= SAME_LEVEL;
        if (!onDestinationFloor && (Math.abs(at.y - origin.y) > SAME_LEVEL
                || Math.round(Math.abs(axis)) % (TILE_SIZE / 2) == 0)) return null;
        Vec3 next = at.add(step);
        return onDestinationFloor && next.distanceToSqr(target) > at.distanceToSqr(target) ? null : next;
    }
}
