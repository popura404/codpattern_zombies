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
        followBothFacesOfARidge();
        specialExitsRequireIndividualScans();
        aFinalFlightCanOpenOntoALongHall();
        earlyHandoffSurvivesTheReturnTrip();
        skipSpentHandoffsWhenJoiningFromTheSide();
        stairSpacing();
        convergingAtOneEntrance();
        aTurningLeaderCannotYieldBackToItsFollower();
        rejoiningAFlatLaneAfterAPush();
        passageQueueCannotInventMovement();
        passageEvidenceDuringAlignment();
        onlyOrderedWaitsPauseTheStallClock();
        for (int sign : new int[]{1, -1}) {
            check(NativeSegment.aimAlong(sign * .875, sign) == sign * .125,
                    "correct towards a nearby point on the validated lane");
            check(NativeSegment.aimAlong(sign * 1.25, sign) == sign * .25,
                    "a push behind the start cannot extend the lane");
            check(NativeSegment.aimAlong(sign * .0625, sign) == sign * .0625
                            && NativeSegment.aimAlong(-sign * .25, sign) == -sign * .25,
                    "finish at the actual end, including after overshoot");
        }
        neighbouringLanesAndPushedTurns();
        approachingTheSamePassage();
        retryOnLongPassageOnly();
        localRouteHints();
        levelCorridorSuggestions();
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
        check(lastFlight == PursuitSearchOrder.Mode.DESCENT && lastFlight.surveysStairs() && !lastFlight.coarseFirst(),
                "the last descent can share hints while retaining its detailed drop scan");
        var descending = new PursuitSearchOrder(start, start.add(-20, -10, -2));
        Vec3 stair = start.add(-7, 0, -6), flat = start.add(-10, 0, 0);
        check(!descending.prefersStairCentres(stair), "ordinary ledges keep their detailed scan");
        descending.suggestEntrance(stair);
        check(descending.prefersStairCentres(stair) && descending.prefersStairCentres(stair.add(-5, -4, 0)),
                "prefer the centre at the lip and partway down observed stairs");
        check(!descending.prefersStairCentres(start) && !descending.prefersStairCentres(stair.add(-10, -10, 0)),
                "keep normal scans on the approach and the final landing");
        int atStair = descending.enqueueBand(stair);
        check(descending.score(stair, 10, atStair) < descending.score(flat, 10, descending.enqueueBand(flat)),
                "try the observed last flight before exploring the target projection");
        check(descending.enqueueBand(stair.add(-1, -1, 0)) < atStair,
                "continue a proved descent instead of filling the upper floor");
        check(descending.continuation(step(0, -30, 1, -31)) == null,
                "a short descent does not force a single step");
        var end = step(0, -40, 1, -40);
        check(descending.landingGain(new TraversalEdge(end.from(), end.to(), TraversalEdge.Action.WALK,
                end.controlPoints(), 1, Map.of())) == 0, "no early handoff on the last flight");
        check(!PursuitSearchOrder.Mode.ASCENT.surveysStairs() && !PursuitSearchOrder.Mode.HORIZONTAL.surveysStairs()
                && !PursuitSearchOrder.Mode.LOCAL.surveysStairs(), "do not survey ordinary approaches");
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

    private static void earlyHandoffSurvivesTheReturnTrip() {
        for (int sign : new int[]{-1, 1}) {
            var hints = new RouteHints();
            var trail = new RouteHints.Trail(196, true);
            Vec3 goal = new Vec3(0, sign * 100, 0), step = Vec3.ZERO;
            for (int i = 1; i <= 196; i++) {
                Vec3 next = new Vec3(i, sign * Math.max(0, Math.min(i - 175, 20)), 0);
                trail.append(step, next);
                step = next;
            }
            hints.remember(Vec3.ZERO, trail, goal, 0);
            Vec3 first = new Vec3(64, 0, 0), second = new Vec3(128, 0, 0);
            var guide = hints.find(first, goal, 4100);
            check(guide != null && guide.handoff(second), "the tail can use the first handoff during the return");
            long expires = 600 + (196 + (long) Math.ceil(step.distanceTo(goal))) * 16;
            check(hints.find(second, goal, expires) != null && hints.find(first, goal, expires + 1) == null,
                    "reading an early handoff cannot extend it");
            var far = new RouteHints.Trail(16, true);
            for (int i = 0; i < 16; i++) far.append(new Vec3(i, 0, 0), new Vec3(i + 1, 0, 0));
            Vec3 distant = new Vec3(9999, sign * 100, 0);
            hints.remember(Vec3.ZERO, far, distant, 0);
            check(hints.find(Vec3.ZERO, distant, 600 + 1024 * 16) != null
                    && hints.find(Vec3.ZERO, distant, 600 + 1024 * 16 + 1) == null,
                    "bounded expiry even for distant goals");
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

    private static void followBothFacesOfARidge() {
        for (int sign : new int[]{-1, 1}) {
            var hints = new RouteHints();
            var trail = new RouteHints.Trail();
            Vec3 lip = new Vec3(1, sign * .25, 0), exit = new Vec3(2, 0, 0);
            Vec3 goal = new Vec3(175, sign * 100, 0);
            trail.append(Vec3.ZERO, lip);
            trail.append(lip, exit);
            trail.append(exit, exit.add(1, 0, 0));
            hints.remember(Vec3.ZERO, trail, goal, 0);
            var guide = hints.find(Vec3.ZERO, goal, 1);
            check(guide != null && exit.equals(guide.next(lip)),
                    "the back of a ridge is forward along the recorded route");
            check(guide.prefers(exit, precise(lip, exit)), "prioritize this independently proved connection");
            check(!guide.prefers(exit, precise(lip.add(0, 0, 1), exit)),
                    "another approach cannot borrow a reversal along the trail");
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
            check(PassagePolicy.levelApproach(new TraversalEdge(level.from(), level.to(), action,
                    level.controlPoints(), 1, Map.of())), "flat corrections also need a turn at the merge");
        }
        check(!PassagePolicy.levelApproach(new TraversalEdge(low.from(), low.to(), TraversalEdge.Action.PRECISE_MOVE,
                low.controlPoints(), 1, Map.of())), "a height change retains its spacing");
        check(!PassagePolicy.levelApproach(low) && !PassagePolicy.levelApproach(level),
                "stairs never waive spacing even with a small step");
        check(PassagePolicy.followingTooClosely(feet, low, feet.add(1.3, 2.6, 0), high, .6, false),
                "a jumping leader still needs space on the stairs");
        check(!PassagePolicy.followingTooClosely(feet, low, feet.add(-.8, 0, 0), high, .6, false), "the front mob has priority");
        check(!PassagePolicy.followingTooClosely(feet, low, feet.add(1, 1, 1), high, .6, false), "adjacent lane stays open");
        check(!PassagePolicy.followingTooClosely(feet, low, feet.add(1, 5, 0), high, .6, false), "different floors");
        check(!PassagePolicy.followingTooClosely(feet, low, feet.add(1, 0, 0), step(2, 3, 1, 2), .6, false),
                "opposing routes cannot force a reciprocal wait");
        check(PassagePolicy.followingTooClosely(feet, low, feet.add(.75, 0, 0), low, .6, false)
                        && !PassagePolicy.followingTooClosely(feet, low, feet.add(.75, 0, 0), low, .6, true),
                "a waiting mob can enter a moving line at the foot of a stair");
        check(PassagePolicy.followingTooClosely(feet, low, feet.add(.5, 0, 0), low, .6, true),
                "at a stair entrance the turn still requires room for both bodies");
        check(PassagePolicy.followingTooClosely(feet, low, feet.add(1.4, .5, 0), high, .6, true),
                "the first half step restores climbing distance");
        check(PassagePolicy.followingTooClosely(feet, low, feet.add(1.4, -.5, 0), high, .6, true),
                "changing height in either direction retains spacing");
        Vec3 landing = new Vec3(1.5, 2.5, 0);
        check(LayeredNavigationRuntime.intermediateStep(high, landing) != null, "a half stair can be verified");
        check(LayeredNavigationRuntime.intermediateStep(high, landing.add(0, .1, 0)) == null, "never skip height");
        check(LayeredNavigationRuntime.intermediateStep(high, landing.add(0, 0, .5)) == null, "outside the next step");
        check(LayeredNavigationRuntime.intermediateStep(step(2, 3, 1, 2), landing) == null, "downhill keeps exact arrival");
    }

    private static void rejoiningAFlatLaneAfterAPush() {
        for (int sign : new int[]{-1, 1}) {
            var turn = new SurfaceNode(new Vec3(6.5, 1, 11.5), 1);
            var beyond = new SurfaceNode(turn.feet().add(sign, 0, 0), 1);
            var entry = new SurfaceNode(turn.feet().add(-sign * .86, 0, -1.31), 1);
            var approach = new TraversalEdge(entry, turn, TraversalEdge.Action.PRECISE_MOVE,
                    List.of(entry.feet(), turn.feet()), 1.6, Map.of());
            var exit = new TraversalEdge(turn, beyond, TraversalEdge.Action.WALK,
                    List.of(turn.feet(), beyond.feet()), 1, Map.of());
            Vec3 ahead = turn.feet().add(.60 * sign, 0, -.51);
            check(PassagePolicy.pastMerge(approach, exit, ahead), "pushed onto the outgoing lane");
            check(PassagePolicy.pastMerge(approach, exit, turn.feet().add(1.17 * sign, 0, .51)),
                    "a waiting crowd can push a mob one point ahead");
            for (var offset : List.of(new Vec3(-sign * .6, 0, 0), new Vec3(.6 * sign, 0, .76),
                    new Vec3(1.51 * sign, 0, 0), new Vec3(.7 * sign, .5, 0), new Vec3(0, 0, -.51)))
                check(!PassagePolicy.pastMerge(approach, exit, turn.feet().add(offset)),
                        "stay on this floor, ahead of the merge and inside the lane");
            check(!PassagePolicy.pastMerge(approach, null, ahead), "keep the final point");
            var reverse = new TraversalEdge(beyond, turn, TraversalEdge.Action.WALK,
                    List.of(beyond.feet(), turn.feet()), 1, Map.of());
            check(!PassagePolicy.pastMerge(reverse, exit, ahead), "no shortcut across a reversal");
            for (var action : List.of(TraversalEdge.Action.DROP, TraversalEdge.Action.NATIVE_INTERACTION,
                    TraversalEdge.Action.STEP)) {
                check(!PassagePolicy.pastMerge(new TraversalEdge(entry, turn, action,
                        approach.controlPoints(), 1, Map.of()), exit, ahead), "keep special approaches");
                check(!PassagePolicy.pastMerge(approach, new TraversalEdge(turn, beyond, action,
                        exit.controlPoints(), 1, Map.of()), ahead), "keep special exits");
            }
        }
    }

    private static void aTurningLeaderCannotYieldBackToItsFollower() {
        for (int sign : new int[]{-1, 1}) {
            var corner = new SurfaceNode(new Vec3(7.5, 1, 10.5), 1);
            var before = new SurfaceNode(corner.feet().add(-sign, 0, 1), 1);
            var after = new SurfaceNode(corner.feet().add(sign, 0, 0), 1);
            var approach = new TraversalEdge(before, corner, TraversalEdge.Action.WALK,
                    List.of(before.feet(), corner.feet()), Math.sqrt(2), Map.of());
            var exit = new TraversalEdge(corner, after, TraversalEdge.Action.WALK,
                    List.of(corner.feet(), after.feet()), 1, Map.of());
            Vec3 leader = corner.feet().add(-.36 * sign, 0, -.08);
            Vec3 follower = corner.feet().add(-.15 * sign, 0, .62);
            check(PassagePolicy.followingTooClosely(leader, exit, follower, approach, .6, false)
                    && PassagePolicy.followingTooClosely(follower, approach, leader, exit, .6, false),
                    "the two lane projections disagree on which mob is ahead");
            for (boolean first : new boolean[]{ false, true }) {
                check(!PassagePolicy.waitForPeer(exit, null, leader, approach, exit, follower, first, true),
                        "let the leader clear the merge regardless of entity order");
                check(PassagePolicy.waitForPeer(approach, exit, follower, exit, null, leader, !first, true)
                        && PassagePolicy.waitForPeer(approach, exit, follower, exit, null, leader, !first, false),
                        "a real turn needs room even during a merge");
                check(PassagePolicy.waitForPeer(exit, null, leader, approach, null, follower, first, true),
                        "a lane without the same exit retains normal spacing");
            }
        }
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
        check(PassagePolicy.clearingEntrance(left, exit, rear, right, exit, front, false)
                        && !PassagePolicy.clearingEntrance(right, exit, front, left, exit, rear, true),
                "opposite approaches to one doorway have one leader");
        var across = new TraversalEdge(corner, east, TraversalEdge.Action.WALK,
                List.of(corner.feet(), east.feet()), 1, Map.of());
        check(!PassagePolicy.clearingEntrance(left, across, rear, across, null, corner.feet(), false),
                "ordinary following handles a straight line without a second wait");
        var descending = step(-1, 2, 0, 1);
        check(PassagePolicy.clearingEntrance(descending, exit, descending.from().feet(), exit, null, corner.feet(), false),
                "a sharp turn after the last stair must leave the landing clear");
        Vec3 tie = east.feet().add(-.25, 0, 0);
        check(PassagePolicy.clearingEntrance(left, exit, rear, right, exit, tie, true)
                        && !PassagePolicy.clearingEntrance(right, exit, tie, left, exit, rear, false),
                "equal distances have no reciprocal wait");
        check(PassagePolicy.clearingEntrance(left, exit, rear, exit, null, corner.feet(), false)
                        && !PassagePolicy.clearingEntrance(left, exit, rear, exit, null, beyond.feet(), true),
                "resume once the exit is clear");
        check(!PassagePolicy.clearingEntrance(left, exit, rear, right, step(0, 1, 1, 2), front, true)
                        && !PassagePolicy.clearingEntrance(left, exit, rear, right, null, front, true),
                "a crossing with no common exit stays independent");
    }

    private static void passageQueueCannotInventMovement() {
        var first = new RouteExecutionState();
        var middle = new RouteExecutionState();
        var last = new RouteExecutionState();
        UUID target = UUID.randomUUID(), other = UUID.randomUUID();
        middle.waitForSpace();
        check(middle.passageGraceUntil(target) == 0 && !last.yieldTo(1000, target, middle, 400)
                        && middle.leaveQueue() && !middle.leaveQueue(),
                "a stopped peer only requires one departure recheck");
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

    private static void levelCorridorSuggestions() {
        Vec3 start = new Vec3(-7.5, 1, 10.375);
        check(start.add(1, 0, 0).equals(PursuitSearchOrder.alongCorridor(start, new Vec3(6.5, 1, 10.5), false)),
                "a straight step preserves the current fractional lane");
        Vec3 seam = new Vec3(0, 1, -9.5);
        check(seam.add(0, 0, -1).equals(PursuitSearchOrder.alongCorridor(seam, new Vec3(.5, 1, -13.5), true)),
                "travel along the seam of facing half slabs");
        Vec3 centred = new Vec3(-7.5, 1, 10.5), target = centred.add(8, 0, 0);
        check(PursuitSearchOrder.alongCorridor(centred, target, true) == null,
                "a guided approach still looks for its turn before entering the lane");
        check(centred.add(1, 0, 0).equals(PursuitSearchOrder.alongCorridor(centred, target, false)),
                "a local scout can follow the centre");
        check(start.add(1, 0, 0).equals(PursuitSearchOrder.alongCorridor(start, target, true)),
                "a follower can continue from its own offset");
        for (Vec3 goal : List.of(start.add(1.5, 0, 0), start.add(4, .25, 0), start.add(2, 0, .51))) {
            check(PursuitSearchOrder.alongCorridor(start, goal, false) == null
                            && PursuitSearchOrder.alongCorridor(start, goal, true) == null,
                    "leave turns, height changes and arrivals to the search");
        }
    }

    private static void onlyOrderedWaitsPauseTheStallClock() {
        UUID target = UUID.randomUUID(), other = UUID.randomUUID();
        var leader = new RouteExecutionState();
        var rear = new RouteExecutionState();
        rear.waitForSpace();
        rear.recordHold(1000, target, 800);
        check(rear.heldTicks(target, 800) == 0, "a stationary neighbour cannot create a wait allowance");
        check(rear.yieldTo(1001, target, leader, 990), "the same queue has real motion");
        rear.recordHold(1001, target, 800);
        rear.recordHold(1001, target, 800);
        rear.recordHold(1003, target, 800);
        rear.recordHold(1004, other, 800);
        rear.resumeAfterQueue();
        rear.recordHold(1005, target, 800);
        check(rear.heldTicks(target, 800) == 2 && rear.heldTicks(other, 800) == 0,
                "count distinct hold ticks, never skipped time, movement commands or another target");
        rear.waitForSpace();
        rear.recordHold(1080, target, 800);
        rear.recordHold(1081, target, 800);
        check(rear.heldTicks(target, 800) == 3 && rear.passageGraceUntil(target) == 1081,
                "a hold must be inside the original, unextended window");
        check(!leader.yieldTo(1081, target, rear, 800), "held ticks never propagate to another mob");
        rear.clearRoute(target);
        check(rear.heldTicks(target, 800) == 3 && rear.heldTicks(target, 1082) == 0,
                "only time spent waiting since the last real progress belongs to this pursuit");
        check(rear.yieldTo(1090, target, leader, 1088), "new movement allows another hold");
        rear.recordHold(1090, target, 1082);
        check(rear.heldTicks(target, 1082) == 1, "never accumulate across real progress");
        rear.clearRoute(other);
        check(rear.heldTicks(target, 1082) == 0, "changing target clears all hold accounting");
    }

    private static void passageEvidenceDuringAlignment() {
        UUID target = UUID.randomUUID();
        var profile = new MovementProfile(.6, 1.8, 1, false, true, true, "passage");
        Vec3 corner = new Vec3(10.33, 1, 6.5), near = corner.add(0, 0, .2), end = corner.add(0, 0, 1);
        var scout = new RouteExecutionState();
        var middle = new RouteExecutionState();
        var rear = new RouteExecutionState();
        var approach = new RoutePlan(UUID.randomUUID(), target, end, profile,
                List.of(precise(corner.add(1, 0, 0), corner), precise(corner, end)), List.of(), Map.of());
        try {
            middle.usePlan(new RoutePlan(UUID.randomUUID(), target, end, profile,
                    List.of(precise(near.add(-1, 0, 0), near), precise(near, end)), List.of(), Map.of()));
            check(middle.yieldTo(860, target, scout, 860) && middle.resumeAfterQueue() && !middle.resumeAfterQueue(),
                    "a pushed body must recheck its departure exactly once");
            rear.usePlan(new RoutePlan(UUID.randomUUID(), target, end, profile,
                    List.of(precise(end, corner), precise(corner, corner.add(0, 0, -1))), List.of(), Map.of()));
            check(!rear.yieldTo(870, target, middle, 686), "moving peers cannot help an opposite lane");
            Vec3 raised = corner.add(0, .25, 0), next = end.add(0, .25, 0);
            rear.usePlan(new RoutePlan(UUID.randomUUID(), target, next, profile,
                    List.of(precise(raised.add(1, 0, 0), raised), precise(raised, next)), List.of(), Map.of()));
            check(!rear.yieldTo(875, target, middle, 686), "the adjacent raised lane is separate");
            rear.usePlan(approach);
            check(!rear.yieldTo(879, UUID.randomUUID(), middle, 686), "movement belongs to one pursuit");
            check(rear.yieldTo(880, target, middle, 686) && rear.passageGraceUntil(target) == 960,
                    "a replanned follower sees the entry that its neighbour just witnessed");
            check(!rear.yieldTo(940, target, middle, 686) && rear.passageGraceUntil(target) == 960,
                    "alignment cannot refresh the original movement time");
            check(middle.yieldTo(970, target, scout, 970) && middle.resumeAfterQueue(), "observe another passage");
            middle.leaveQueue();
            check(!rear.yieldTo(971, target, middle, 686), "changing edge discards the old signal");
        } finally {
            middle.clearRoute();
            rear.clearRoute();
        }
    }

    private static void localRouteHints() {
        var hints = new RouteHints();
        var trail = new RouteHints.Trail();
        Vec3 start = new Vec3(6.5, 1, 10.375);
        for (int i = 0; i < 8; i++) trail.append(start.add(i, 0, 0), start.add(i + 1, 0, 0));
        Vec3 goal = start.add(8, 0, 0);
        hints.remember(start, trail, goal, 100);
        var guide = hints.find(start, goal.add(.5, 0, 0), 101);
        check(guide != null && start.add(1, 0, 0).equals(guide.next(start)),
                "a nearby group can suggest the exact fractional step");
        check(hints.find(start, goal.add(0, 0, 2), 101) == null, "a local hint cannot attract a different lane");
        check(hints.find(start, goal.add(0, 1, 0), 101) == null, "do not borrow the other floor");
        hints.forget(precise(start, start.add(1, 0, 0)));
        check(hints.find(start, goal, 101) == null, "a rejected entrance retires the local hint");
    }

    private static void neighbouringLanesAndPushedTurns() {
        var turn = precise(new Vec3(6.7, 1, 10.5), new Vec3(6.5, 1, 10.375));
        var exit = precise(turn.to().feet(), new Vec3(7.5, 1, 10.375));
        var other = precise(new Vec3(5.5, 1, 10.5), new Vec3(6.5, 1, 10.45));
        var peerExit = precise(other.to().feet(), new Vec3(7.5, 1, 10.45));
        check(PassagePolicy.sameOpening(turn, exit, other, peerExit), "same opening at different offsets");
        check(!PassagePolicy.sameOpening(turn, exit, other, precise(other.to().feet(), new Vec3(7.5, 1, 11))),
                "diverging exits are independent");
        check(!PassagePolicy.preciseExit(turn, precise(turn.to().feet(), new Vec3(7.5, 1.25, 10.375))),
                "a rising exit keeps its step proof");
        Vec3 near = new Vec3(6.6, 1, 10.38), far = new Vec3(6, 1, 10.26);
        check(!PassagePolicy.waitForPeer(turn, exit, near, other, peerExit, far, true, true)
                        && PassagePolicy.waitForPeer(other, peerExit, far, turn, exit, near, false, false),
                "same-mouth approaches cannot both yield");
        Vec3 pushed = new Vec3(6.9, 1, 10.375), waiting = other.to().feet();
        check(!PassagePolicy.waitForPeer(turn, exit, pushed, other, peerExit, waiting, true, true)
                        && PassagePolicy.waitForPeer(other, peerExit, waiting, turn, exit, pushed, false, false),
                "a body past the corner clears it before the one nearer the old waypoint");
        check(PassagePolicy.linedUp(exit, pushed, .065)
                        && !PassagePolicy.linedUp(exit, pushed.add(0, 0, .07), .065),
                "recheck a correction only when laterally aligned");
        Vec3 mouth = new Vec3(6.5, 1, 0);
        var approach = precise(mouth.add(-1, 0, 0), mouth);
        var step = step(6.5, 1, 7.5, 1.25);
        check(PassagePolicy.mergeExit(approach, step) && !PassagePolicy.preciseExit(approach, step),
                "reserve the first step of a flight without treating it as a flat exit");
        check(!PassagePolicy.sameOpening(approach, precise(mouth, mouth.add(.1, 0, 0)),
                approach, precise(mouth, mouth.add(-.1, 0, 0))), "opposite short turns stay separate");
        check(!PassagePolicy.pastOpening(turn, exit, turn.from().feet()), "waiting outside is not a push through");
        check(PassagePolicy.pastOpening(turn, exit, new Vec3(7.2, 1, 10.31)), "pushed into the open lane");
        check(!PassagePolicy.pastOpening(turn, exit, new Vec3(7.2, 1, 10.66))
                        && !PassagePolicy.pastOpening(turn, exit, new Vec3(7.2, 1.25, 10.375)),
                "stay aligned on this floor");
    }

    private static void retryOnLongPassageOnly() {
        var state = new RouteExecutionState();
        var profile = new MovementProfile(.6, 1.8, 1, false, true, true, "passage");
        var edges = new java.util.ArrayList<TraversalEdge>();
        for (int i = 0; i < 24; i++) {
            Vec3 from = new Vec3(i, 1, .5), to = from.add(1, 0, 0);
            edges.add(i == 5 ? precise(from, to)
                    : new TraversalEdge(new SurfaceNode(from, 1), new SurfaceNode(to, 1),
                            TraversalEdge.Action.WALK, List.of(from, to), 1, Map.of()));
        }
        for (int length : new int[]{23, 24}) {
            state.usePlan(new RoutePlan(UUID.randomUUID(), UUID.randomUUID(), edges.get(length - 1).to().feet(),
                    profile, edges.subList(0, length), List.of(), Map.of()));
            try {
                for (int i = 0; i <= length; i++) {
                    state.edgeIndex = i;
                    check(state.aligningLongRoute() == (length == 24 && (i == 4 || i == 5)),
                            "only the approach to a long route's precise move and the move itself");
                }
            } finally {
                state.clearRoute();
            }
        }
    }

    private static void approachingTheSamePassage() {
        Vec3 start = new Vec3(5.5, 1, 10.5), corner = new Vec3(6.5, 1, 10.375);
        Vec3 end = corner.add(1, 0, 0);
        TraversalEdge entry = precise(start, corner), through = precise(corner, end);
        var rear = new RouteExecutionState();
        var peer = new RouteExecutionState();
        var target = UUID.randomUUID();
        var profile = new MovementProfile(.6, 1.8, 1, false, true, true, "passage");
        var plan = new RoutePlan(UUID.randomUUID(), target, end.add(1, 0, 0), profile,
                List.of(entry, through, precise(end, end.add(1, 0, 0))), List.of(), Map.of());
        rear.usePlan(plan);
        peer.usePlan(plan);
        try {
            int first = PassagePolicy.firstPassageStep(rear);
            check(first == 0, "include a short alignment before a turn");
            peer.edgeIndex = 1;
            check(PassagePolicy.clearingLane(rear, first, start, peer, corner, .6),
                    "a peer is already entering this passage");
            check(!PassagePolicy.clearedOpening(through, peer, end),
                    "a planned step alone does not confirm traffic");
            Vec3 close = corner.add(.1, 0, 0);
            peer.edgeIndex = 2;
            check(PassagePolicy.clearedOpening(through, peer, end.add(1, 0, 0)),
                    "the immediate follower can see a peer just beyond the entrance");
            check(!PassagePolicy.clearedOpening(through, peer, end.add(3, 0, 0))
                            && !PassagePolicy.clearedOpening(through, peer, end.add(0, .25, 0))
                            && !PassagePolicy.clearedOpening(through, peer, end.add(0, 0, 1))
                            && !PassagePolicy.clearedOpening(through, peer, corner.add(-1, 0, 0)),
                    "traffic must be local and still ahead on this line and floor");
            check(rear.waitForTraffic(90, target, 11) && !rear.waitForTraffic(91, target, 11)
                            && rear.passageGraceUntil(target) == 170,
                    "old traffic loses its effect at the same deadline as direct following");
            check(PassagePolicy.clearingLane(rear, first, close, peer, end, .6),
                    "let a peer clear a recently completed step");
            check(!PassagePolicy.clearingLane(rear, first, close, peer, end.add(2, 0, 0), .6),
                    "the rear may move once the leader is distant");
            peer.usePlan(new RoutePlan(UUID.randomUUID(), target, corner, profile,
                    List.of(precise(end, corner)), List.of(), Map.of()));
            check(!PassagePolicy.clearingLane(rear, first, close, peer, end, .6), "opposite traffic");
            peer.usePlan(new RoutePlan(UUID.randomUUID(), target, end, profile,
                    List.of(precise(corner.add(0, 0, 1), end.add(0, 0, 1))), List.of(), Map.of()));
            peer.edgeIndex = 1;
            check(!PassagePolicy.clearedOpening(through, peer, end),
                    "returning from a parallel lane is not passage evidence");
            peer.edgeIndex = 0;
            check(!PassagePolicy.clearingLane(rear, first, close, peer, end.add(0, 0, 1), .6),
                    "a nearby parallel lane does not join this queue");
        } finally {
            peer.clearRoute();
            rear.clearRoute();
        }
    }

    private static TraversalEdge precise(Vec3 from, Vec3 to) {
        return new TraversalEdge(new SurfaceNode(from, 1), new SurfaceNode(to, 1),
                TraversalEdge.Action.PRECISE_MOVE, List.of(from, to), from.distanceTo(to), Map.of());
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
