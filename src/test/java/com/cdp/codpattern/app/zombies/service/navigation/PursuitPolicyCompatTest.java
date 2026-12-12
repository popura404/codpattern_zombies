package com.cdp.codpattern.app.zombies.service.navigation;

import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Deterministic decision boundaries without vanilla tick scheduling. */
public final class PursuitPolicyCompatTest {
    private static int checks;

    public static void main(String[] args) {
        nativePathOwnership();
        nativeMovementCanPassAnUnfinishedSearch();
        sustainedPartialPathsAcrossSeveralFloors();
        longDetourOrderUsesNearbyExitsAndConfirmedSteps();
        checkRemoteSideOpening();
        crossingALongIntermediateLanding();
        aStairBearingHasABoundedInfluence();
        stoppedEndpointAndMovingDetour();
        aRunnerCanLeaveAndReenterTheLocalRadius();
        supportedGoal();
        meleeCorridor();
        queueTimeouts();
        ascentOrdering();
        joinOnThisFloorBeforeChangingHeight();
        specialExitsRequireIndividualScans();
        aFinalFlightCanOpenOntoALongHall();
        skipSpentHandoffsWhenJoiningFromTheSide();
        stairSpacing();
        convergingAtOneEntrance();
        passageQueueCannotInventMovement();
        System.out.println("PursuitPolicyCompatTest: " + checks + " checks passed");
    }

    private static void stoppedEndpointAndMovingDetour() {
        PursuitPolicy policy = new PursuitPolicy();
        UUID player = UUID.randomUUID();
        Vec3 goal = new Vec3(9, 0, 0);
        for (int tick = 0; tick <= 10; tick++)
            policy.observeNative(tick, player, new Vec3(tick * .2, 0, 0), goal, false);
        for (int tick = 11; tick <= 30; tick++)
            policy.observeNative(tick, player, new Vec3(2 + (tick - 10) * .002, 0, 0), goal, false);
        check(!policy.needsDetour(29, player), "give a stopped partial path time to resume");
        check(policy.needsDetour(30, player), "friction cannot hide the end of a blocked corridor");
        policy.observeNative(31, player, new Vec3(2, 0, 1), goal, false);
        check(!policy.needsDetour(31, player), "a moving detour still has the longer window");
        policy.observeNative(32, player, new Vec3(2, 0, 0), goal, true);
        check(!policy.needsDetour(200, player), "an open door returns control to a reachable path");
        for (int tick = 0; tick <= 25; tick++)
            policy.observeNative(201 + tick, player, Vec3.ZERO, goal.add(0, 0, tick * .03), false);
        check(!policy.needsDetour(226, player), "a moving player does not trigger the early endpoint check");
    }

    private static void aRunnerCanLeaveAndReenterTheLocalRadius() {
        PursuitPolicy policy = new PursuitPolicy();
        UUID player = UUID.randomUUID();
        for (int tick = 0; tick <= 100; tick++)
            policy.observeNative(tick, player, Vec3.ZERO, new Vec3(tick * .18, 12, 0), false);
        check(!policy.needsDetour(100, player), "far pursuit keeps native control");
        for (int tick = 101; tick <= 140; tick++)
            policy.observeNative(tick, player, Vec3.ZERO, new Vec3((200 - tick) * .18, 12, 0), false);
        check(policy.needsDetour(140, player), "a moving player crossing the radius cannot hide a stationary floor");
        policy.observeNative(141, player, Vec3.ZERO, new Vec3(-3, 12, 0), false);
        check(!policy.needsDetour(141, player), "a sudden relocation begins a new observation");
        policy.observeNative(221, player, Vec3.ZERO, new Vec3(-3, 12, 0), false);
        check(policy.needsDetour(221, player), "the new location can independently establish a stall");
        policy.observeNative(222, player, new Vec3(11, 0, 0), new Vec3(-3, 12, 0), false);
        policy.observeNative(223, player, Vec3.ZERO, new Vec3(-3, 12, 0), false);
        check(!policy.needsDetour(223, player), "detouring away from a stationary player still resets the clock");
    }

    private static void nativeMovementCanPassAnUnfinishedSearch() {
        Vec3 start = new Vec3(-175, 0, 0);
        for (int sign : new int[]{ -1, 1 }) {
            Vec3 high = new Vec3(0, sign * 100, 0);
            check(!PursuitPolicy.passedSearch(start, high, Vec3.ZERO),
                    "a partial path to the wrong floor must not abandon the search");
            check(!PursuitPolicy.passedSearch(start, high, start.add(0, sign * 7, 0))
                            && PursuitPolicy.passedSearch(start, high, start.add(0, sign * 8, 0)),
                    "native stairs must pass a full tile of height");
            check(!PursuitPolicy.passedSearch(start, high, start.add(0, -sign * 9, 0)),
                    "going away from the target floor is not a shortcut");
        }
        check(PursuitPolicy.passedSearch(start, Vec3.ZERO, start.add(16, 0, 0))
                        && !PursuitPolicy.passedSearch(start, Vec3.ZERO, start.add(15, 0, 0))
                        && !PursuitPolicy.passedSearch(start, Vec3.ZERO, start.add(0, 0, 40)),
                "release a passed flat approach only after a substantial net gain");
    }

    private static void nativePathOwnership() {
        PursuitPolicy policy = new PursuitPolicy();
        UUID player = UUID.randomUUID(), other = UUID.randomUUID();
        Vec3 upper = new Vec3(4, 10, 0);
        for (int tick = 0; tick <= 80; tick++) {
            Vec3 mob = new Vec3(5 * Math.sin(.04 * tick), 0, 0);
            policy.observeNative(tick, player, mob, upper, false);
        }
        check(!policy.needsDetour(79, player), "allow an ordinary partial path time to advance");
        check(policy.needsDetour(80, player), "horizontal activity below the player cannot hide a failed climb");
        check(!policy.needsDetour(80, other), "different targets never share the stale-path clock");
        policy.observeNative(81, player, new Vec3(1, 2, 0), upper, false);
        check(!policy.needsDetour(81, player), "real vertical progress restarts the observation");
        policy.observeNative(82, player, Vec3.ZERO, upper, true);
        check(!policy.needsDetour(200, player), "a reachable native path takes precedence");
        policy.observeNative(201, player, Vec3.ZERO, upper, false);
        policy.observeNative(230, player, new Vec3(30, 0, 0), upper, false);
        check(!policy.needsDetour(300, player), "walking away to a remote staircase is legitimate");
        policy.observeNative(301, player, Vec3.ZERO, upper, false);
        policy.observeNative(302, other, Vec3.ZERO, upper, false);
        check(!policy.needsDetour(381, other), "a new player starts a fresh observation");
        policy.reset();
        check(!policy.needsDetour(500, other), "special actions clear the observation");

        Vec3 acrossWall = new Vec3(12, 0, 0);
        for (int tick = 0; tick <= 80; tick++)
            policy.observeNative(tick, player, new Vec3(tick * .06, 0, 0), acrossWall, false);
        check(!policy.needsDetour(80, player), "a partial path that is still closing the gap stays native");
        policy.observeNative(101, player, new Vec3(4, 0, .5), acrossWall, false);
        check(policy.needsDetour(101, player), "repeated retreat at a wall needs a detour");
        policy.observeNative(102, player, new Vec3(4, 0, 5), acrossWall, false);
        check(!policy.needsDetour(102, player), "leaving the local endpoint to go around the wall is valid");
        policy.observeNative(103, player, new Vec3(4, 0, 0), acrossWall.add(0, 0, 2), false);
        check(!policy.needsDetour(103, player), "a moving player invalidates same-floor endpoint evidence");
    }

    private static void sustainedPartialPathsAcrossSeveralFloors() {
        for (int sign : new int[]{1, -1}) {
            var policy = new PursuitPolicy();
            var player = UUID.randomUUID();
            var goal = new Vec3(175, sign * 100, 0);
            for (int tick = 0; tick <= 80; tick++) {
                Vec3 feet = new Vec3(tick * .1, 0, 0);
                policy.observeNative(tick, player, feet, goal, false);
            }
            check(!policy.needsDetour(79, player) && policy.needsDetour(80, player),
                    "a long partial path on the wrong level should check for nearby stairs");
            policy.observeNative(81, player, new Vec3(8, 2 * sign, 0), goal, false);
            check(!policy.needsDetour(81, player), "an actual change in height restarts observation");
            policy.observeNative(181, player, new Vec3(18, 2 * sign, 0), goal, false);
            check(!policy.needsDetour(181, player) && policy.needsDetour(241, player),
                    "let a working native flight turn on a landing, with a finite stall deadline");
            policy.observeNative(242, player, new Vec3(18, 0, 0), goal, false);
            check(policy.needsDetour(322, player), "walking back down the wrong way earns no extra time");
            policy.observeNative(323, player, new Vec3(18, 0, 0), goal, true);
            check(!policy.needsDetour(550, player), "a reachable native path stays native at any distance");
        }
    }

    private static void longDetourOrderUsesNearbyExitsAndConfirmedSteps() {
        Vec3 start = new Vec3(-200, -30, -16);
        check(PursuitSearchOrder.mode(start, start.add(175, 0, 0)) == PursuitSearchOrder.Mode.HORIZONTAL,
                "same-floor detours can share an approach without deferring precise neighbours");
        check(PursuitSearchOrder.mode(start, start.add(7, 1, 0)) == PursuitSearchOrder.Mode.LOCAL,
                "a short walk remains a local search");
        var lastFlight = PursuitSearchOrder.mode(start, start.add(22, -10, 9));
        check(lastFlight == PursuitSearchOrder.Mode.DESCENT && !lastFlight.coarseFirst(),
                "the last descent can share hints while retaining its detailed drop scan");
        check(PursuitSearchOrder.mode(start, start.add(10, -3, 0)) == PursuitSearchOrder.Mode.LOCAL,
                "nearby steps still use ordinary local routing");
        check(PursuitSearchOrder.mode(start, start.add(4, 14, 0)) == PursuitSearchOrder.Mode.ASCENT,
                "shorter ascents keep their own approach order");
        for (int sign : new int[]{1, -1}) {
            Vec3 target = start.add(0, sign * 100, 0);
            var order = new PursuitSearchOrder(start, target);
            Vec3 remote = start.add(175, 0, 0);
            check(order.enqueueBand(start.add(3, 0, 0)) < order.enqueueBand(remote),
                    "do not run past an entrance next to the start");
            check(order.enqueueBand(remote.add(0, sign, 0)) < order.enqueueBand(start),
                    "a real change of level outranks filling the starting floor");
            // One long run in each direction has already established the rim.
            // Avoid losing a direct diagonal through the middle of that area.
            for (int sx : new int[]{-1, 1}) for (int sz : new int[]{-1, 1}) {
                order.enqueueBand(start.add(sx * 120, 0, 0));
                order.enqueueBand(start.add(0, 0, sz * 120));
                int ray = order.enqueueBand(start.add(sx * 70, 0, sz * 70));
                int inner = order.enqueueBand(start.add(sx * 70, 0, sz * 74));
                check(ray < inner, "all four diagonal bearings stay ahead of filling an open room");
            }
            Vec3 landing = remote.add(0, sign * 10, 0);
            check(order.score(landing, 200, order.enqueueBand(landing))
                            < order.score(landing.add(-50, 0, 0), 250, order.enqueueBand(landing)),
                    "the next flight may lie near the landing, away from the player");
            var stairs = new PursuitSearchOrder(Vec3.ZERO, new Vec3(0, sign * 100, 0));
            check(new Vec3(2, sign * 2, 0).equals(stairs.continuation(step(0, 0, 1, sign))),
                    "only a possible next step is proposed for fresh validation");
            check(stairs.continuation(step(0, 0, 1, -sign)) == null,
                    "do not extrapolate a step away from the intended level");
        }
        var order = new PursuitSearchOrder(Vec3.ZERO, new Vec3(175, 0, 0));
        var wall = new PursuitSearchOrder(Vec3.ZERO, new Vec3(0, 0, 48));
        Vec3 detour = new Vec3(3, 0, 17);
        check(wall.enqueueBand(detour) == wall.enqueueBand(new Vec3(8, 0, 17))
                        && wall.score(detour, 20, wall.enqueueBand(detour)) == 20 + detour.distanceTo(new Vec3(0, 0, 48)),
                "a short detour around an ordinary wall keeps full local priority");
        check(wall.enqueueBand(new Vec3(3, 0, -20)) > wall.enqueueBand(new Vec3(0, 0, -20)),
                "try distant passage junctions before filling a dead end");
        for (int x : new int[]{4, 10, 16, -16, 174}) {
            var edge = step(x - 1, 0, x, 0);
            var walk = new TraversalEdge(edge.from(), edge.to(), TraversalEdge.Action.WALK,
                    edge.controlPoints(), edge.cost(), edge.dependencies());
            check((order.continuation(walk) != null) == (x == 10),
                    "nearby, tile junction and terminal exits stay open on both sides of zero");
        }
    }

    private static void checkRemoteSideOpening() {
        // A player on another floor can be on the far side of a broad atrium.
        // A wall and its side entrance are inferred solely from proved positions.
        for (int sign : new int[]{-1, 1}) {
            var order = new PursuitSearchOrder(Vec3.ZERO, new Vec3(0, sign * 100, 175));
            int near = order.enqueueBand(new Vec3(0, 0, 4));
            for (int i = 0; i < 32; i++) order.enqueueBand(new Vec3(sign * 80, 0, i));
            int rim = order.enqueueBand(new Vec3(sign * 80, 0, 17));
            int inside = order.enqueueBand(new Vec3(sign * 60, 0, 17));
            check(near < rim && rim < inside, "prefer the outer edge to filling the entire floor");
            check(order.enqueueBand(new Vec3(sign * 81, 0, 16)) == near
                            && order.enqueueBand(new Vec3(sign * 84, 0, 18)) == near,
                    "check the room behind a side opening before running past its first step");
            check(order.enqueueBand(new Vec3(sign * 84, sign, 18)) < near,
                    "height progress continues to outrank any flat exit");
        }
    }

    private static void aStairBearingHasABoundedInfluence() {
        var order = new PursuitSearchOrder(Vec3.ZERO, new Vec3(0, 100, 0));
        var toward = new Vec3(58, 0, 6);
        order.suggestEntrance(new Vec3(80, 0, 12));
        int local = order.enqueueBand(Vec3.ZERO);
        check(order.enqueueBand(toward) == local, "try exits along the stair bearing first");
        for (int i = 2; i < PursuitSearchOrder.MAX_FOCUSED_ENTRIES; i++) order.enqueueBand(toward);
        check(order.enqueueBand(toward) > local, "a sealed stair must give way to ordinary exploration");
    }

    private static void crossingALongIntermediateLanding() {
        for (int sign : new int[]{1, -1}) {
            var order = new PursuitSearchOrder(Vec3.ZERO, new Vec3(175, sign * 100, 0));
            int y = sign * 50;
            var start = new Vec3(20, y, 0);
            int local = order.enqueueBand(start);
            int corridor = order.enqueueBand(start.add(35, 0, 0));
            int side = order.enqueueBand(start.add(35, 0, 3));
            check(local < corridor && corridor < side,
                    "a long bridge has a local search and its own sparse grid");
            check(order.enqueueBand(start.add(7, 0, -10)) == local,
                    "try the offset return flight before running along a distant corridor");
            var restarted = new PursuitSearchOrder(start, new Vec3(175, sign * 100, 0));
            check(restarted.enqueueBand(start.add(7, 0, -10)) < restarted.enqueueBand(start.add(35, 0, 0)),
                    "a fresh search on a landing must still try the nearby return flight");
            var first = step(10, 0, 11, 0);
            var fromScratch = new PursuitSearchOrder(Vec3.ZERO, new Vec3(175, sign * 100, 0));
            check(fromScratch.continuation(new TraversalEdge(first.from(), first.to(), TraversalEdge.Action.WALK,
                            first.controlPoints(), first.cost(), first.dependencies())) == null,
                    "a straight run must not hide the side exits on the starting landing");
            var segment = step(37, y, 38, y);
            var walk = new TraversalEdge(segment.from(), segment.to(), TraversalEdge.Action.WALK,
                    segment.controlPoints(), segment.cost(), segment.dependencies());
            check(new Vec3(39, y, 0).equals(order.continuation(walk)), "probe from the new landing");
            check(order.landingGain(walk) == 50 && order.landingGain(segment) == 0,
                    "a handoff needs a proved walk beyond the flight");
            var reverse = step(30, -y, 31, -y);
            check(order.landingGain(new TraversalEdge(reverse.from(), reverse.to(), TraversalEdge.Action.WALK,
                            reverse.controlPoints(), reverse.cost(), reverse.dependencies())) < 0,
                    "a flat step on the wrong floor cannot grant a handoff");
            order.enqueueBand(new Vec3(30, y + 10 * sign, 0));
            check(order.continuation(walk) == null, "a new flight supersedes the older landing");
        }
    }

    private static void supportedGoal() {
        Vec3 goal = new Vec3(7.9, 14, 0);
        Vec3 shifted = goal.add(6, 0, 0);
        check(PursuitPolicy.keepApproach(Vec3.ZERO, goal, goal, shifted, false), "a cross-tile strafe preserves a detour");
        check(PursuitPolicy.keepApproach(Vec3.ZERO, goal, goal, goal.add(0, 1.252204, 0), true), "normal jump apex");
        check(!PursuitPolicy.keepApproach(Vec3.ZERO, goal, goal, goal.add(0, 2, 0), false), "new floor");
        check(!PursuitPolicy.keepApproach(Vec3.ZERO, goal, goal, goal.add(13, 0, 0), false), "sudden relocation");
        check(PursuitPolicy.keepApproach(Vec3.ZERO, goal, goal.add(20, 0, 0), goal.add(20.3, 0, 0), false),
                "smooth movement can span many tiles");
        check(!PursuitPolicy.keepApproach(Vec3.ZERO, goal, goal.add(32, 0, 0), goal.add(32.3, 0, 0), false),
                "continuous motion cannot drag a stale anchor indefinitely");
        for (int sign : new int[] { -1, 1 }) {
            var far = goal.add(0, sign * 100 - goal.y, 0);
            var run = far.add(96, 0, 0);
            var last = run.add(-.2, 0, 0);
            check(PursuitPolicy.keepApproach(Vec3.ZERO, far, last, run, false), "runner on a distant floor");
            check(!PursuitPolicy.keepApproach(new Vec3(0, 5 * sign, 0), far, last, run, false),
                    "refresh the approach as the vertical gap closes");
            check(!PursuitPolicy.keepApproach(Vec3.ZERO, far, far, run, false)
                            && !PursuitPolicy.keepApproach(Vec3.ZERO, far, last, run, true),
                    "large teleports and stale final segments still require a fresh plan");
            var higher = far.add(0, sign * 100, 0);
            check(!PursuitPolicy.keepApproach(Vec3.ZERO, higher, higher.add(128, 0, 0), higher.add(129, 0, 0), false),
                    "the allowance is bounded across a full-height room");
        }
        check(!PursuitPolicy.keepApproach(Vec3.ZERO, goal, goal, shifted, true), "a stale last segment must be replaced");
        check(!PursuitPolicy.keepApproach(goal, goal, goal, shifted, false), "close on the live player upstairs");
        check(PursuitPolicy.keepApproach(goal, goal, goal, goal.add(.2, 0, 0), true), "jitter across a tile is harmless");
    }

    private static void meleeCorridor() {
        Vec3 target = new Vec3(2, 0, 0);
        check(MeleeQueue.blocks(Vec3.ZERO, target, new Vec3(.8, 0, .4), .6), "front neighbour");
        check(!MeleeQueue.blocks(Vec3.ZERO, target, new Vec3(-.5, 0, 0), .6), "behind");
        check(!MeleeQueue.blocks(Vec3.ZERO, target, new Vec3(.5, 0, .65), .6), "clear side lane");
        check(!MeleeQueue.blocks(Vec3.ZERO, target, new Vec3(.5, 1, 0), .6), "other level");
        check(!MeleeQueue.blocks(Vec3.ZERO, target, new Vec3(1.5, 0, 0), .6), "too far to impede this mob");
        check(!MeleeQueue.blocks(Vec3.ZERO, Vec3.ZERO, Vec3.ZERO, .6), "degenerate direction");
        check(!MeleeQueue.blocks(Vec3.ZERO, new Vec3(.5, 0, 0), new Vec3(.6, 0, 0), .6), "beyond target");
        check(MeleeQueue.blocks(Vec3.ZERO, new Vec3(-2, 0, -2), new Vec3(-.5, 0, -.5), .6), "negative diagonal");
    }

    private static void queueTimeouts() {
        UUID player = UUID.randomUUID(), other = UUID.randomUUID();
        MeleeQueue queue = new MeleeQueue();
        check(queue.recoveryUntil(player, 0) == 0, "ordinary stalls have no crowd grace");
        check(queue.due(100, player) && queue.sample(100, player, 5, true), "confirmed obstruction");
        check(!queue.due(109, player) && queue.due(110, player), "bound the neighbour scan frequency");
        check(queue.due(101, other) && queue.recoveryUntil(other, 0) == 0, "changing player invalidates the evidence");
        check(queue.recoveryUntil(player, 5) == 160, "brief chance to pursue an opening");
        check(queue.recoveryUntil(player, 0) == 420, "a fall gets one finite recovery window");
        queue.sample(190, player, 0, false);
        check(queue.recoveryUntil(player, 0) == 420, "new attempts cannot renew a past obstruction");
    }

    private static void ascentOrdering() {
        RouteHints hints = new RouteHints();
        Vec3 goal = new Vec3(0, 8, 0), stair = new Vec3(0, 0, 6);
        var trail = new RouteHints.Trail();
        for (int step = 0; step < 6; step++)
            trail.append(new Vec3(0, 0, step), new Vec3(0, 0, step + 1));
        trail.append(stair, stair.add(1, 1, 1));
        hints.remember(Vec3.ZERO, trail, goal, 100);
        RouteHints.Guide guide = hints.find(new Vec3(1, 0, 0), goal.add(2, 0, 0), 120);
        check(guide != null && guide.estimate(stair, goal) < guide.estimate(Vec3.ZERO, goal), "prefer the known approach");
        check(guide.next(Vec3.ZERO).equals(new Vec3(0, 0, 1)), "suggest a local step for fresh validation");
        check(guide.contains(stair) && guide.next(stair) == null, "diagonal rises require a full neighbour scan");
        check(!guide.contains(new Vec3(0, 1, 0)), "overlapping floors never share a suggested step");
        check(hints.find(new Vec3(13, 0, 0), goal, 110) == null, "keep approaches local");
        check(hints.find(Vec3.ZERO, goal.add(0, 1, 0), 110) == null, "separate target floors");
        check(hints.find(new Vec3(0, 5, 0), goal, 110) == null, "separate starting floors");
        Vec3 jumping = new Vec3(1, 3.5, 5);
        check(RouteHints.nearby(jumping, Vec3.ZERO) && hints.find(jumping, goal, 110) == null,
                "a jumper shares the scheduling budget before qualifying for a route hint");
        check(!RouteHints.nearby(new Vec3(12, 0, 1), Vec3.ZERO), "distant searches schedule independently");
        check(hints.find(Vec3.ZERO, goal.add(30, 0, 0), 110) == null, "separate destinations");
        check(hints.find(Vec3.ZERO, goal, 701) == null, "old hints expire");
        hints.clear();
        check(hints.find(Vec3.ZERO, goal, 110) == null, "invalidation clears room hints");
        var longTrail = new RouteHints.Trail();
        for (int i = 0; i < 500; i++) longTrail.append(new Vec3(i, 0, 0), new Vec3(i+1, 0, 0));
        hints.remember(Vec3.ZERO, longTrail, goal, 800);
        var forward = hints.find(new Vec3(7, 0, 1), goal, 800);
        check(!forward.contains(new Vec3(6, 0, 0)) && forward.next(new Vec3(6, 0, 0)) == null,
                "a pursuer already ahead of the scout's start never gets sent back to its first steps");
        check(new Vec3(9, 0, 0).equals(forward.next(new Vec3(8, 0, 0))), "merge onto the local forward prefix");
        check(!hints.find(Vec3.ZERO, goal, 800).contains(new Vec3(499, 0, 0)), "hint storage is bounded");

        // The rear row climbed the first steps while waiting. Its start lies
        // outside the scout's radius, but next to the same raised approach.
        hints.clear();
        Vec3 scout = new Vec3(20.4, 1, 6.3), peer = new Vec3(30.1, 4, 13);
        Vec3 player = new Vec3(29.5, 15, 7.5);
        var approach = new RouteHints.Trail();
        Vec3 from = scout;
        for (int z = 7; z <= 20; z++) {
            Vec3 step = new Vec3(Math.min(z + 14.5, 24.5), Math.max(1, Math.min(z - 8, 4)), z + .5);
            approach.append(from, step);
            from = step;
        }
        hints.remember(scout, approach, player, 1000);
        var merged = hints.find(peer, player.add(-9, 0, 0), 1200);
        check(!RouteHints.nearby(peer, scout) && merged != null
                        && merged.contains(new Vec3(24.5, 4, 16.5)),
                "a later pursuer can join a nearby landing beyond the initial spawn radius");
        check(hints.find(peer.add(0, 1, 0), player, 1200) == null,
                "a remote start must not join a vertically different approach");
        check(hints.find(new Vec3(24.5, 4, 31.5), player, 1200) == null,
                "remote joins stay bounded to the beginning of the hint");
    }

    private static void skipSpentHandoffsWhenJoiningFromTheSide() {
        for (int sign : new int[]{ -1, 1 }) {
            var hints = new RouteHints();
            var trail = new RouteHints.Trail(17, true);
            Vec3 step = Vec3.ZERO, goal = new Vec3(175, sign * 100, 0);
            for (int x = 1; x <= 17; x++) {
                Vec3 next = new Vec3(x, sign * Math.min(x, 10), 0);
                trail.append(step, next);
                step = next;
            }
            hints.remember(Vec3.ZERO, trail, goal, 0);
            Vec3 lip = new Vec3(10, sign * 10, 0);
            check(hints.find(lip, goal, 10) != null, "seven steps ahead are still useful on the trail");
            check(hints.find(lip.add(0, 0, 8), goal, 10) == null,
                    "do not walk eight blocks back to join seven steps of an old leg");
            check(hints.find(lip.add(0, sign, 0), goal, 10) == null, "no descent to an earlier handoff");
        }
    }

    private static void aFinalFlightCanOpenOntoALongHall() {
        for (int sign : new int[]{ -1, 1 }) {
            var hints = new RouteHints();
            var trail = new RouteHints.Trail(185, false);
            Vec3 step = Vec3.ZERO;
            for (int i = 1; i <= 185; i++) {
                Vec3 next = new Vec3(i, sign * Math.min(i, 10), 0);
                trail.append(step, next);
                step = next;
            }
            hints.remember(Vec3.ZERO, trail, step, 0);
            var guide = hints.find(Vec3.ZERO, step, 700);
            Vec3 firstEnd = new Vec3(64, sign * 10, 0);
            check(guide != null && guide.handoff(firstEnd),
                    "a long return hall needs a handoff after the last short flight");
            var continuation = hints.find(firstEnd, step, 1500);
            check(continuation != null && continuation.handoff(new Vec3(128, sign * 10, 0)),
                    "the next section survives the travel time through the flight");
        }
    }

    private static void joinOnThisFloorBeforeChangingHeight() {
        for (int sign : new int[]{-1, 1}) {
            var hints = new RouteHints();
            var trail = new RouteHints.Trail(12, true);
            Vec3 step = Vec3.ZERO, lip = new Vec3(2, 0, 0), goal = new Vec3(175, 100 * sign, 0);
            for (int i = 1; i <= 12; i++) {
                Vec3 next = new Vec3(i, Math.max(0, i - 2) * sign, 0);
                trail.append(step, next);
                step = next;
            }
            hints.remember(Vec3.ZERO, trail, goal, 0);
            Vec3 beside = new Vec3(8, 0, 2);
            var guide = hints.find(beside, goal, 1);
            check(guide != null && guide.entry().equals(lip), "approach the stair on the current floor");
            check(guide.contains(lip) && guide.next(lip).equals(lip.add(1, sign, 0)),
                    "the first step is still a suggested connection that needs proof");
        }
    }

    private static void specialExitsRequireIndividualScans() {
        for (var action : List.of(TraversalEdge.Action.DROP, TraversalEdge.Action.NATIVE_INTERACTION)) {
            var hints = new RouteHints();
            Vec3 goal = new Vec3(150, -100, 0);
            var lip = new SurfaceNode(new Vec3(1, 0, 0), 1);
            var landing = new SurfaceNode(new Vec3(2, action == TraversalEdge.Action.DROP ? -4 : 0, 0), 2);
            var exit = new TraversalEdge(lip, landing, action, List.of(lip.feet(), landing.feet()), 1, Map.of());
            var trail = new RouteHints.Trail();
            trail.append(Vec3.ZERO, lip.feet());
            trail.append(exit);
            trail.append(landing.feet(), landing.feet().add(1, 0, 0));
            hints.remember(Vec3.ZERO, trail, goal, 10);
            var guide = hints.find(Vec3.ZERO, goal, 20);
            check(guide != null && guide.contains(lip.feet()) && guide.next(lip.feet()) == null,
                    "a follower must scan the entrance, even if a short step could reach the other side");
            check(landing.feet().add(1, 0, 0).equals(guide.next(landing.feet())),
                    "the follower can pick up the trail after proving its own transition");
            hints.forget(exit);
            check(hints.find(Vec3.ZERO, goal, 20) == null, "a changed passage retires its hint");
        }
    }

    private static void stairSpacing() {
        TraversalEdge low = step(0, 1, 1, 2), high = step(1, 2, 2, 3);
        Vec3 feet = low.from().feet();
        var level = step(0, 1, 1, 1);
        for (TraversalEdge.Action action : List.of(TraversalEdge.Action.WALK, TraversalEdge.Action.PRECISE_MOVE)) {
            check(PursuitPolicy.levelApproach(new TraversalEdge(level.from(), level.to(), action,
                    level.controlPoints(), 1, Map.of())), "flat corrections also need a turn at the merge");
        }
        check(!PursuitPolicy.levelApproach(new TraversalEdge(low.from(), low.to(), TraversalEdge.Action.PRECISE_MOVE,
                low.controlPoints(), 1, Map.of())), "a height change retains its spacing");
        check(!PursuitPolicy.levelApproach(low) && !PursuitPolicy.levelApproach(level),
                "stairs never waive spacing even with a small step");
        check(PursuitPolicy.followingTooClosely(feet, low, feet.add(1.3, 2.6, 0), high, .6, false),
                "a jumping leader still needs space on the stairs");
        check(!PursuitPolicy.followingTooClosely(feet, low, feet.add(-.8, 0, 0), high, .6, false), "the front mob has priority");
        check(!PursuitPolicy.followingTooClosely(feet, low, feet.add(1, 1, 1), high, .6, false), "adjacent lane stays open");
        check(!PursuitPolicy.followingTooClosely(feet, low, feet.add(1, 5, 0), high, .6, false), "different floors");
        check(!PursuitPolicy.followingTooClosely(feet, low, feet.add(1, 0, 0), step(2, 3, 1, 2), .6, false),
                "opposing routes cannot force a reciprocal wait");
        check(PursuitPolicy.followingTooClosely(feet, low, feet.add(.75, 0, 0), low, .6, false)
                        && !PursuitPolicy.followingTooClosely(feet, low, feet.add(.75, 0, 0), low, .6, true),
                "a waiting mob can enter a moving line at the foot of a stair");
        check(PursuitPolicy.followingTooClosely(feet, low, feet.add(.5, 0, 0), low, .6, true),
                "at a stair entrance the turn still requires room for both bodies");
        check(PursuitPolicy.followingTooClosely(feet, low, feet.add(1.4, .5, 0), high, .6, true),
                "the first half step restores climbing distance");
        check(PursuitPolicy.followingTooClosely(feet, low, feet.add(1.4, -.5, 0), high, .6, true),
                "changing height in either direction retains spacing");
        Vec3 landing = new Vec3(1.5, 2.5, 0);
        check(LayeredNavigationRuntime.intermediateStep(high, landing) != null, "a half stair can be verified");
        check(LayeredNavigationRuntime.intermediateStep(high, landing.add(0, .1, 0)) == null, "never skip height");
        check(LayeredNavigationRuntime.intermediateStep(high, landing.add(0, 0, .5)) == null, "outside the next step");
        check(LayeredNavigationRuntime.intermediateStep(step(2, 3, 1, 2), landing) == null, "downhill keeps exact arrival");
    }

    private static void convergingAtOneEntrance() {
        var west = new SurfaceNode(new Vec3(-1, 1, 0), 1);
        var east = new SurfaceNode(new Vec3(1, 1, 0), 1);
        var corner = new SurfaceNode(new Vec3(0, 1, 0), 1);
        var beyond = new SurfaceNode(new Vec3(0, 1, 1), 1);
        var left = new TraversalEdge(west, corner, TraversalEdge.Action.WALK,
                List.of(west.feet(), corner.feet()), 1, Map.of());
        var right = new TraversalEdge(east, corner, TraversalEdge.Action.PRECISE_MOVE,
                List.of(east.feet(), corner.feet()), 1, Map.of());
        var exit = new TraversalEdge(corner, beyond, TraversalEdge.Action.WALK,
                List.of(corner.feet(), beyond.feet()), 1, Map.of());
        Vec3 front = east.feet().add(-.75, 0, 0), rear = west.feet().add(.25, 0, 0);
        check(PursuitPolicy.clearingEntrance(left, exit, rear, right, exit, front, false)
                        && !PursuitPolicy.clearingEntrance(right, exit, front, left, exit, rear, true),
                "opposite approaches to one doorway have one leader");
        var across = new TraversalEdge(corner, east, TraversalEdge.Action.WALK,
                List.of(corner.feet(), east.feet()), 1, Map.of());
        check(!PursuitPolicy.clearingEntrance(left, across, rear, across, null, corner.feet(), false),
                "ordinary following handles a straight line without a second wait");
        var descending = step(-1, 2, 0, 1);
        check(PursuitPolicy.clearingEntrance(descending, exit, descending.from().feet(), exit, null, corner.feet(), false),
                "a sharp turn after the last stair must leave the landing clear");
        Vec3 tie = east.feet().add(-.25, 0, 0);
        check(PursuitPolicy.clearingEntrance(left, exit, rear, right, exit, tie, true)
                        && !PursuitPolicy.clearingEntrance(right, exit, tie, left, exit, rear, false),
                "equal distances have no reciprocal wait");
        check(PursuitPolicy.clearingEntrance(left, exit, rear, exit, null, corner.feet(), false)
                        && !PursuitPolicy.clearingEntrance(left, exit, rear, exit, null, beyond.feet(), true),
                "resume once the exit is clear");
        check(!PursuitPolicy.clearingEntrance(left, exit, rear, right, step(0, 1, 1, 2), front, true)
                        && !PursuitPolicy.clearingEntrance(left, exit, rear, right, null, front, true),
                "a crossing with no common exit stays independent");
    }

    private static void passageQueueCannotInventMovement() {
        var first = new RouteExecutionState();
        var middle = new RouteExecutionState();
        var last = new RouteExecutionState();
        UUID target = UUID.randomUUID(), other = UUID.randomUUID();
        check(!middle.takeMergeTurn(1000, target, 400), "only a real queue can grant a turn");
        check(middle.yieldTo(1000, target, first, 990), "front is advancing on the same stair");
        check(!middle.takeMergeTurn(1000, target, 841) && middle.takeMergeTurn(1001, target, 841),
                "a stream of different leaders must not starve a stationary follower");
        check(!middle.takeMergeTurn(1001, other, 400) && !middle.takeMergeTurn(1001, target, 1000),
                "merge priority ends at a target change or actual progress");
        check(!last.yieldTo(1001, other, middle, 400), "different targets cannot propagate queue movement");
        check(last.yieldTo(1010, target, middle, 400), "a queue can extend beyond one waiting peer");
        check(middle.yieldTo(1069, target, last, 400), "even a transient cycle uses the original time");
        long before = last.passageGraceUntil(target);
        check(!last.yieldTo(1070, target, middle, 400) && last.passageGraceUntil(target) == before,
                "a stationary group cannot refresh the front clock by waiting for itself");
        check(middle.yieldTo(1080, target, first, 1080), "fresh movement releases the queue");
        middle.leaveQueue();
        check(!last.yieldTo(1081, target, middle, 400), "leaving this line removes the indirect movement evidence");
        middle.yieldTo(1082, target, first, 1080);
        middle.clearRoute(target);
        check(middle.passageGraceUntil(target) == 1162 && middle.passageGraceUntil(other) == 0,
                "repair preserves the original deadline only for the same pursuit");
        check(!last.yieldTo(1083, target, middle, 400), "a repair never propagates stale movement");
        MovementProfile profile = new MovementProfile(.6, 1.8, 1, false, true, true, "queue");
        RoutePlan plan = new RoutePlan(UUID.randomUUID(), target, Vec3.ZERO, profile, List.of(), List.of(), Map.of());
        middle.usePlan(plan);
        middle.clearRoute(target);
        middle.usePlan(plan);
        check(middle.passageGraceUntil(target) == 1162, "repeated planning cannot extend passage recovery");
        check(middle.takeMergeTurn(1170, target, 990),
                "a new plan and an expired grace period cannot start an identical wait");
        middle.clearRoute(other);
        check(middle.passageGraceUntil(target) == 0, "changing targets retires the old deadline");
        middle.yieldTo(1090, target, first, 1080);
        middle.clearRoute();
        check(!last.yieldTo(1091, target, middle, 400) && middle.passageGraceUntil(target) == 0,
                "losing the target ends the queue");
    }

    private static TraversalEdge step(double x, double y, double endX, double endY) {
        SurfaceNode from = new SurfaceNode(new Vec3(x, y, 0), 1);
        SurfaceNode to = new SurfaceNode(new Vec3(endX, endY, 0), 1);
        return new TraversalEdge(from, to, TraversalEdge.Action.STEP, List.of(from.feet(), to.feet()), 1, Map.of());
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
        checks++;
    }
}
