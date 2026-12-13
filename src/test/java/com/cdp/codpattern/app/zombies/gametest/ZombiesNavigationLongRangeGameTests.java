package com.cdp.codpattern.app.zombies.gametest;

import com.cdp.codpattern.app.zombies.gametest.ZombiesNavigationLongRangeTerrain.Course;
import com.cdp.codpattern.app.zombies.runtime.ZombiesWaveRuntimeState;
import com.cdp.codpattern.app.zombies.service.ZombiesMobRecycleService;
import com.cdp.codpattern.app.zombies.service.navigation.LayeredNavigationRuntime;
import com.cdp.codpattern.app.zombies.service.navigation.NavigationTuning;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.cdp.codpattern.app.zombies.gametest.ZombiesNavigationLongRangeTerrain.*;

/** Real room spawn, movement, scheduler, and recycling over long, fully ticking routes. */
@GameTestHolder("codpattern_navigation_long_range")
@PrefixGameTestTemplate(false)
public final class ZombiesNavigationLongRangeGameTests {
    private static final String HALL = "zombies_navigation_long_hall";
    private static final String TOWER = "zombies_navigation_long_tower";
    private static final String ASCENT = "zombies_navigation_long_ascent";
    private static final String ATRIUM = "zombies_navigation_long_atrium";
    private static final String SIDE = "zombies_navigation_long_side";
    // The headless server can run thousands of empty ticks before its IO threads catch up.
    // This allowance ends before spawning. No AI or recycling deadline depends on it.
    private static final int LOAD_WAIT = 12_000;
    private static final int SETUP = LOAD_WAIT + 10;

    @GameTest(setupTicks = 20, template = HALL, batch = "long_straight", timeoutTicks = HALL_LIMIT + SETUP)
    public static void followAcross175Blocks(GameTestHelper helper) {
        run(helper, Course.STRAIGHT);
    }

    @GameTest(setupTicks = 20, template = HALL, batch = "long_weave", timeoutTicks = HALL_LIMIT + SETUP)
    public static void weaveThrough175BlockHall(GameTestHelper helper) {
        run(helper, Course.WEAVE);
    }

    @GameTest(setupTicks = 20, template = HALL, batch = "long_gate_0", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void backtrackToReachAPlayer175BlocksAway(GameTestHelper helper) {
        run(helper, Course.GATE);
    }

    @GameTest(setupTicks = 20, template = HALL, batch = "long_gate_1", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void eightZombiesBacktrackWhenTheLongGateCloses(GameTestHelper helper) {
        run(helper, Course.GATE, 8);
    }

    @GameTest(setupTicks = 20, template = HALL, batch = "long_gate_24", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void twentyFourBacktrackWhenTheLongGateCloses(GameTestHelper helper) {
        run(helper, Course.GATE, 24);
    }

    @GameTest(setupTicks = 20, template = TOWER, batch = "long_up", timeoutTicks = TOWER_LIMIT + SETUP)
    public static void climbTenFloors100Blocks(GameTestHelper helper) {
        run(helper, Course.UP);
    }

    @GameTest(setupTicks = 20, template = TOWER, batch = "long_down", timeoutTicks = TOWER_LIMIT + SETUP)
    public static void descendTenFloors100Blocks(GameTestHelper helper) {
        run(helper, Course.DOWN);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_both", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void cross175ThenClimb100(GameTestHelper helper) {
        run(helper, Course.BOTH);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_reverse", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void descend100ThenCross175(GameTestHelper helper) {
        run(helper, Course.REVERSE);
    }

    @GameTest(setupTicks = 20, template = ATRIUM, batch = "long_atrium_0", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void crossADiagonal175BlockAtriumAndClimb100(GameTestHelper helper) {
        run(helper, Course.DIAGONAL);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_moving", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void cross175ThenClimb100ToMovingPlayer(GameTestHelper helper) {
        run(helper, Course.MOVING);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_wave_both", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void eightZombiesCross175ThenClimb100(GameTestHelper helper) {
        run(helper, Course.MOVING, 8);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_moving_64", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void sixtyFourPursueMovingPlayerAcross175AndUp100(GameTestHelper helper) {
        run(helper, Course.MOVING, 64);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_terrace", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void crossTenLongFloorsAndClimb100(GameTestHelper helper) {
        run(helper, Course.TERRACE);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_terrace_8", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void eightChaseAcrossTenTerraces(GameTestHelper helper) {
        run(helper, Course.TERRACE, 8);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_bridge_up_1", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void ascend100WithTheLongHallHalfwayUp(GameTestHelper helper) {
        run(helper, Course.BRIDGE_UP);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_bridge_up_8", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void eightAscend100WithTheLongHallHalfwayUp(GameTestHelper helper) {
        run(helper, Course.BRIDGE_UP, 8);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_bridge_up_24", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void twentyFourAscendViaTheSkybridge(GameTestHelper helper) {
        run(helper, Course.BRIDGE_UP, 24);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_bridge_down_1", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void descend100WithTheLongHallHalfwayDown(GameTestHelper helper) {
        run(helper, Course.BRIDGE_DOWN);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_bridge_down_8", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void eightDescend100WithTheLongHallHalfwayDown(GameTestHelper helper) {
        run(helper, Course.BRIDGE_DOWN, 8);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_bridge_down_24", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void twentyFourDescendViaTheSkybridge(GameTestHelper helper) {
        run(helper, Course.BRIDGE_DOWN, 24);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_out_up", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void reachOverheadPlayerViaStairs175BlocksAway(GameTestHelper helper) {
        run(helper, Course.OUT_UP);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_wave_up", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void eightZombiesShareTheRemoteAscent(GameTestHelper helper) {
        run(helper, Course.OUT_UP, 8);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_wave_24", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void twentyFourZombiesReachTheOverheadPlayer(GameTestHelper helper) {
        run(helper, Course.OUT_UP, 24);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_wave_64", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void sixtyFourZombiesReachTheOverheadPlayer(GameTestHelper helper) {
        run(helper, Course.OUT_UP, 64);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_out_down", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void reachLowerPlayerViaStairs175BlocksAway(GameTestHelper helper) {
        run(helper, Course.OUT_DOWN);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_wave_down", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void eightZombiesShareTheRemoteDescent(GameTestHelper helper) {
        run(helper, Course.OUT_DOWN, 8);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_out_down_24", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void twentyFourDescend100ViaRemoteStairs(GameTestHelper helper) {
        run(helper, Course.OUT_DOWN, 24);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_offset", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void reachOffsetStairwellBeyondFourPartitions(GameTestHelper helper) {
        run(helper, Course.OFFSET);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_offset_24", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void twentyFourFollowRemoteOffsetStairs(GameTestHelper helper) {
        run(helper, Course.OFFSET, 24);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_mutation", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void rerouteWhenTheLongHallCloses(GameTestHelper helper) {
        run(helper, Course.MUTATION);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_mutation_8", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void eightRerouteMidwayToTheRemoteStair(GameTestHelper helper) {
        run(helper, Course.MUTATION, 8);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_displaced", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void reachPlayerBeyondTheStartViaStairs175BlocksAway(GameTestHelper helper) {
        run(helper, Course.DISPLACED);
    }

    @GameTest(setupTicks = 20, template = ATRIUM, batch = "long_atrium_1", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void reachOverheadPlayerViaTheOppositeAtriumCorner(GameTestHelper helper) {
        run(helper, Course.ATRIUM);
    }

    @GameTest(setupTicks = 20, template = ATRIUM, batch = "long_atrium_3", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void eightZombiesShareTheAtriumDetour(GameTestHelper helper) {
        run(helper, Course.ATRIUM, 8);
    }

    @GameTest(setupTicks = 20, template = ATRIUM, batch = "long_atrium_2", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void descendViaTheOppositeAtriumCorner(GameTestHelper helper) {
        run(helper, Course.ATRIUM_DOWN);
    }

    @GameTest(setupTicks = 20, template = SIDE, batch = "long_side", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void climb100WithStairsOffThe175BlockAxis(GameTestHelper helper) {
        run(helper, Course.SIDE);
    }

    @GameTest(setupTicks = 20, template = SIDE, batch = "long_side_8", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void eightPursueViaTheRemoteSideWall(GameTestHelper helper) {
        run(helper, Course.SIDE, 8);
    }

    @GameTest(setupTicks = 20, template = ATRIUM, batch = "long_interior", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void findTheInteriorStairsToTheOverheadPlayer(GameTestHelper helper) {
        run(helper, Course.INTERIOR);
    }

    @GameTest(setupTicks = 20, template = ATRIUM, batch = "long_interior_8", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void eightFindInteriorStairsInTheOpenHall(GameTestHelper helper) {
        run(helper, Course.INTERIOR, 8);
    }

    @GameTest(setupTicks = 20, template = ATRIUM, batch = "long_interior_down", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void descendViaInteriorStairsInTheOpenHall(GameTestHelper helper) {
        run(helper, Course.INTERIOR_DOWN);
    }

    @GameTest(setupTicks = 20, template = ATRIUM, batch = "long_interior_far", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void cross175WithStairsInsideTheAtrium(GameTestHelper helper) {
        run(helper, Course.INTERIOR_FAR);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_decoy", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void ignoreASealedRunOfStairsAndReachTheRealFlight(GameTestHelper helper) {
        run(helper, Course.DECOY);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_blocks", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void useOrdinaryFullBlocksToClimb100(GameTestHelper helper) {
        run(helper, Course.BLOCKS);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_terrace_64", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void sixtyFourTurnOnAllTenTerraces(GameTestHelper helper) {
        run(helper, Course.TERRACE, 64);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_reverse_terrace_64", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void sixtyFourDescendAllTenTerraces(GameTestHelper helper) {
        run(helper, Course.TERRACE_DOWN, 64);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_wide_terrace_64", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void sixtyFourFindTheWiderReturnFlights(GameTestHelper helper) {
        run(helper, Course.TERRACE_WIDE, 64);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_compact_up", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void twentyFourCross175AndClimbTwentyFiveFlights(GameTestHelper helper) {
        run(helper, Course.COMPACT_UP, 24);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_compact_down", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void twentyFourDescendTwentyFiveFlightsAndCross175(GameTestHelper helper) {
        run(helper, Course.COMPACT_DOWN, 24);
    }

    @GameTest(setupTicks = 20, template = TOWER, batch = "long_narrow_up", timeoutTicks = TOWER_LIMIT + SETUP)
    public static void eightClimbTwentyNarrowFlights(GameTestHelper helper) {
        run(helper, Course.NARROW_UP, 8);
    }

    @GameTest(setupTicks = 20, template = TOWER, batch = "long_narrow_down", timeoutTicks = TOWER_LIMIT + SETUP)
    public static void eightDescendTwentyNarrowFlights(GameTestHelper helper) {
        run(helper, Course.NARROW_DOWN, 8);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_reverse_64", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void sixtyFourDescendBeforeCrossing175(GameTestHelper helper) {
        run(helper, Course.REVERSE, 64);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_blocks_64", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void sixtyFourClimbFullBlocksAndReturn175(GameTestHelper helper) {
        run(helper, Course.BLOCKS, 64);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_mirrored_64", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void sixtyFourClimbMirroredTerraces(GameTestHelper helper) {
        run(helper, Course.TERRACE_MIRROR, 64);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_tight_cross_up", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void twentyFourCross175AndClimbNarrowStairs(GameTestHelper helper) {
        run(helper, Course.NARROW_CROSS_UP, 24);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_tight_cross_down", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void twentyFourDescendNarrowStairsAndCross175(GameTestHelper helper) {
        run(helper, Course.NARROW_CROSS_DOWN, 24);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_low_bridge_down", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void eightDescendThirteenFloorsCrossTheBridgeThenTwelveMore(GameTestHelper helper) {
        run(helper, Course.BRIDGE_COMPACT_DOWN, 8);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_up_patrol", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void twentyFourTakeRemoteStairsToRunnerAbove(GameTestHelper helper) {
        run(helper, Course.OUT_UP, 24, Motion.PATROL);
    }

    @GameTest(setupTicks = 20, template = ASCENT, batch = "long_down_patrol", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void twentyFourTakeRemoteStairsToRunnerBelow(GameTestHelper helper) {
        run(helper, Course.OUT_DOWN, 24, Motion.PATROL);
    }

    @GameTest(setupTicks = 20, template = SIDE, batch = "long_side_patrol", timeoutTicks = BOTH_LIMIT + SETUP)
    public static void eightChaseRunnerViaSideStaircase(GameTestHelper helper) {
        run(helper, Course.SIDE, 8, Motion.PATROL);
    }

    private static void run(GameTestHelper helper, Course course) {
        run(helper, course, 1);
    }

    private static void run(GameTestHelper helper, Course course, int count) {
        run(helper, course, count, course == Course.MOVING ? Motion.STRAFE : Motion.FIXED);
    }

    private enum Motion { FIXED, STRAFE, PATROL }

    private static void run(GameTestHelper helper, Course course, int count, Motion motion) {
        ZombiesNavigationLongRangeTerrain.build(helper, course);
        String scenario = course.id + (motion == Motion.PATROL ? "-patrol" : "") + (count == 1 ? "" : "-wave-" + count);
        ZombiesNavigationTestTiming.begin(helper, scenario, true);
        helper.onEachTick(new Trial(helper, course, count, scenario, motion));
    }

    private record Sample(long tick, double x, double y, double z, long requests, long expansions,
                          long geometry, long resources, int records, int transientEntries, String reason) { }

    private static final class Walker {
        private static final double STAY_RADIUS = 1.5;
        private Vec3 stayOrigin, longestStayOrigin;
        private long staySince, longestStayStart, longestStayTicks;
        final Mob mob;
        final List<Long> landings = new ArrayList<>();
        Vec3 previous;
        long firstTarget = -1, firstEdge = -1, firstMotion = -1, firstEdgeRequests = -1, firstNative = -1;
        long arrival = -1, contact = -1, returned = -1, crossedBridge = -1;
        double travelled;
        String beforeRecycle;

        final ZombiesNavigationLongRangeTown.Crossing crossing;

        Walker(Mob mob, ZombiesNavigationLongRangeTown town) {
            crossing = town == null ? null : town.new Crossing();
            this.mob = mob;
            previous = mob.position();
            stayOrigin = longestStayOrigin = previous;
        }

        // Measure crowd stalls separately from the time spent walking a floor.
        // A jump or a small push need not clear the current area. Stop at first
        // arrival so a mob waiting beside the player cannot inflate this value.
        void observeStay(Vec3 feet, long tick) {
            if (arrival >= 0) return;
            if (feet.distanceToSqr(stayOrigin) >= STAY_RADIUS * STAY_RADIUS) {
                stayOrigin = feet;
                staySince = tick;
            } else if (tick - staySince > longestStayTicks) {
                longestStayTicks = tick - staySince;
                longestStayStart = staySince;
                longestStayOrigin = stayOrigin;
            }
        }

        Map<String, Object> observations(Vec3 origin, ZombiesNavigationGameTests.Fixture fixture) {
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("firstTarget", firstTarget);
            result.put("firstNative", firstNative);
            result.put("firstEdge", firstEdge);
            result.put("firstEdgeRequests", firstEdgeRequests);
            result.put("firstMotion", firstMotion);
            result.put("landings", landings);
            result.put("travelled", travelled);
            result.put("longestStayTicks", longestStayTicks);
            result.put("longestStayStart", longestStayStart);
            result.put("longestStayPosition", longestStayOrigin.subtract(origin).toString());
            result.put("lastPosition", mob.position().subtract(origin).toString());
            result.put("playerDistance", mob.distanceTo(fixture.player));
            result.put("arrival", arrival);
            result.put("contact", contact);
            if (returned >= 0) result.put("returned", returned);
            if (crossedBridge >= 0) result.put("crossedBridge", crossedBridge);
            if (crossing != null) crossing.report(result);
            if (beforeRecycle != null && !mob.isAlive()) result.put("beforeRecycle", beforeRecycle);
            return result;
        }
    }

    private static final class Trial implements Runnable {
        final GameTestHelper helper;
        final Course course;
        final ZombiesNavigationLongRangeTown town;
        final Vec3 origin;
        final List<ChunkPos> chunks = new ArrayList<>(), tickets = new ArrayList<>();
        final List<Sample> samples = new ArrayList<>();
        final ZombiesWaveRuntimeState wave = new ZombiesWaveRuntimeState();
        final List<Mob> mobs = new ArrayList<>();
        final List<Walker> walkers = new ArrayList<>();
        final int count;
        final String scenario;
        final Motion motion;
        double furthestPatrol;
        ZombiesNavigationGameTests.Fixture fixture;
        LayeredNavigationRuntime runtime;
        ZombiesMobRecycleService recycler;
        long started, previousExpansions, previousGeometry, maxExpansions, maxGeometry;
        int requeued, discarded;
        long closedAt = -1, crossedAt = -1;
        boolean finished;

        Trial(GameTestHelper helper, Course course, int count, String scenario, Motion motion) {
            this.motion = motion;
            this.count = count;
            this.scenario = scenario;
            this.helper = helper;
            this.course = course;
            town = ZombiesNavigationLongRangeTown.install(helper, course, count);
            origin = helper.absoluteVec(Vec3.ZERO);
            ChunkPos min = new ChunkPos(helper.absolutePos(BlockPos.ZERO));
            ChunkPos max = new ChunkPos(helper.absolutePos(course.size.offset(-1, -1, -1)));
            for (int x = min.x; x <= max.x; x++) for (int z = min.z; z <= max.z; z++) {
                ChunkPos chunk = new ChunkPos(x, z);
                chunks.add(chunk);
                if (helper.getLevel().setChunkForced(x, z, true)) tickets.add(chunk);
            }
        }

        @Override public void run() {
            if (finished) return;
            try {
                if (fixture == null) {
                    for (ChunkPos chunk : chunks) {
                        boolean ticking = helper.getLevel().isPositionEntityTicking(chunk.getWorldPosition());
                        boolean loaded = helper.getLevel().areEntitiesLoaded(chunk.toLong());
                        if (!ticking || !loaded) {
                            if (helper.getTick() >= LOAD_WAIT)
                                helper.fail("route chunk " + chunk + " not ready before spawn, ticking=" + ticking
                                        + ", entitiesLoaded=" + loaded);
                            return;
                        }
                    }
                    started = helper.getTick();
                    fixture = new ZombiesNavigationGameTests.Fixture(helper, course.target(), course.size);
                    BlockPos[] spawns = new BlockPos[count];
                    int width = count > 24 ? 16 : 8;
                    for (int i = 0; i < count; i++) {
                        int column = i % width;
                        int lane = (column + 1) / 2 * (column % 2 == 0 ? -1 : 1);
                        spawns[i] = course.spawn.offset(-i / width, 0, lane);
                    }
                    ZombiesNavigationTestWave.spawn(helper, fixture, spawns, wave, mobs);
                    runtime = LayeredNavigationRuntime.of(mobs.get(0));
                    recycler = fixture.createRecycler();
                    for (int i = 0; i < count; i++) {
                        Walker walker = new Walker(mobs.get(i), town);
                        walkers.add(walker);
                        helper.assertTrue(runtime.eligible(walker.mob, fixture.player) && walker.mob.getTarget() == fixture.player,
                                "room pursuit must acquire the distant player at spawn " + i);
                        Vec3 expected = helper.absoluteVec(Vec3.atBottomCenterOf(spawns[i]));
                        helper.assertTrue(walker.previous.distanceToSqr(expected) < .001,
                                "unexpected spawn position " + walker.previous.subtract(origin));
                    }
                }
                observe(helper.getTick() - started);
            } catch (RuntimeException | Error failure) {
                try {
                    if (!finished) finish(false, helper.getTick() - started);
                } finally {
                    ZombiesNavigationTestTiming.finish(helper, false);
                }
                throw failure;
            }
        }

        private void observe(long tick) {
            if (course == Course.MUTATION || course == Course.GATE) {
                Vec3 at = mobs.get(0).position().subtract(origin);
                int gate = course == Course.GATE ? 143 : 110;
                if (closedAt < 0 && at.x >= 60 && at.y < 2) {
                    ZombiesNavigationLongRangeTerrain.closeGate(helper, gate);
                    runtime.invalidate(new AABB(origin.add(gate, 1, 1), origin.add(gate + 1, 5, 16)), "close-corridor");
                    closedAt = tick;
                }
                if (crossedAt < 0 && at.x >= gate && at.y < 2) {
                    helper.assertTrue(closedAt >= 0 && at.z > 16, "must use the remaining opening");
                    crossedAt = tick;
                }
            }
            var player = fixture.player;
            if (motion != Motion.FIXED) {
                Vec3 pos = origin.add(course.target());
                if (motion == Motion.PATROL) {
                    // A 100-block run in each direction at four blocks per second.
                    double phase = (tick % 1000) * .2;
                    pos = pos.add(Math.min(phase, 200 - phase), 0, 0);
                } else pos = pos.add(0, 0, 4 * Math.sin(tick * .032));
                player.moveTo(pos.x, pos.y, pos.z, 0, 0);
                if (motion == Motion.PATROL)
                    furthestPatrol = Math.max(furthestPatrol, player.getX() - origin.x - course.target().x);
            }
            player.setHealth(player.getMaxHealth());
            player.invulnerableTime = 20;
            var stats = runtime.planningStats();
            maxExpansions = Math.max(maxExpansions, stats.expansions() - previousExpansions);
            maxGeometry = Math.max(maxGeometry, stats.geometry() - previousGeometry);
            previousExpansions = stats.expansions();
            previousGeometry = stats.geometry();
            helper.assertTrue(maxExpansions <= NavigationTuning.DEFAULT.roomExpansions()
                            && maxGeometry <= NavigationTuning.DEFAULT.roomGeometry(), "room budget exceeded");
            boolean arrived = true, contacted = false;
            for (Walker walker : walkers) {
                observeWalker(tick, walker, stats.requests());
                arrived &= walker.arrival >= 0;
                contacted |= walker.contact >= 0;
            }
            var recycled = recycler.tick(fixture.roomId(), helper.getLevel(), wave, tick);
            requeued += recycled.requeued();
            discarded += recycled.discarded();
            helper.assertTrue(requeued == 0 && discarded == 0 && wave.activeZombies() == count
                            && wave.remainingBudget() == 0 && fixture.activeRoomCount() == count
                            && fixture.ownedRoomCount() == count, "lost original pursuers in " + scenario + " at " + tick);
            if (arrived && contacted) {
                if (motion == Motion.PATROL)
                    helper.assertTrue(furthestPatrol >= 99.99 && tick >= 1000, "player must finish the first round trip");
                if (course == Course.MUTATION || course == Course.GATE)
                    helper.assertTrue(closedAt >= 0 && crossedAt > closedAt,
                            "expected a mid-route obstacle and verified detour");
                finish(true, tick);
                ZombiesNavigationTestTiming.succeed(helper);
            } else if (tick >= course.limit) {
                helper.fail("no arrival in " + scenario);
            }
        }

        private void observeWalker(long tick, Walker walker, long requests) {
            var player = fixture.player;
            Mob mob = walker.mob;
            helper.assertTrue(mob.isAlive() && helper.getLevel().getEntity(mob.getUUID()) == mob,
                    "original zombie disappeared in " + scenario);
            Vec3 pos = mob.position();
            Vec3 relative = pos.subtract(origin);
            if (walker.crossing != null) walker.crossing.observe(helper, mob, relative, tick);
            if (course == Course.GATE && closedAt >= 0 && walker.returned < 0 && relative.x < 7 && relative.z > 15)
                walker.returned = tick;
            double moved = pos.distanceTo(walker.previous);
            helper.assertTrue(moved < 2, "unexpected displacement " + moved);
            walker.travelled += moved;
            walker.previous = pos;
            walker.observeStay(pos, tick);
            if (tick % 80 == 0 && tick >= 240) {
                var status = runtime.progress(mob);
                if (status != null && helper.getLevel().getGameTime() - status.lastProgressGameTime() >= 240)
                    walker.beforeRecycle = "tick=" + tick + ", position=" + relative + ", progress=" + status
                            + ", " + runtime.describe(mob);
            }
            if (walker.firstMotion < 0 && walker.travelled > .25) walker.firstMotion = tick;
            if (walker.firstTarget < 0 && mob.getTarget() == player) walker.firstTarget = tick;
            if (walker.firstNative < 0 && !mob.getNavigation().isDone() && runtime.activeEdge(mob) == null)
                walker.firstNative = tick;
            if (walker.firstEdge < 0 && runtime.activeEdge(mob) != null) {
                walker.firstEdge = tick;
                walker.firstEdgeRequests = requests;
            }
            int floors = Math.abs(course.floors) + 1;
            int nextY = course.spawn.getY() + Integer.signum(course.floors) * course.rise * walker.landings.size();
            boolean landing = walker.landings.size() < floors && mob.onGround() && Math.abs(relative.y - nextY) < .05;
            if (landing) walker.landings.add(tick);
            if (course.bridge() && walker.crossedBridge < 0 && mob.onGround()
                    && Math.abs(relative.x - course.length * .5) < 1
                    && Math.abs(relative.y - (course.deckFloor() * course.rise + 1)) < .05)
                walker.crossedBridge = tick;
            if (walker == walkers.get(0) && (tick % 80 == 0 || landing || tick == walker.firstEdge)) {
                var stats = runtime.planningStats();
                samples.add(new Sample(tick, relative.x, relative.y, relative.z, requests, stats.expansions(),
                        stats.geometry(), stats.resourceWaits(), stats.searchRecords(), runtime.cacheStats().transientEntries(),
                        String.valueOf(runtime.progress(mob))));
            }
            double distance = mob.distanceToSqr(player);
            if (distance <= 16 && mob.onGround() && mob.getTarget() == player && Math.abs(pos.y - player.getY()) < .1
                    && mob.getSensing().hasLineOfSight(player)) {
                // A successful vanilla path is deliberately left in control.
                helper.assertTrue(walker.landings.size() == floors && walker.firstMotion >= 0
                                && (walker.firstNative >= 0 || walker.firstEdge >= 0),
                        "missing a floor or no movement path " + walker.landings);
                if (course == Course.GATE) helper.assertTrue(walker.returned > closedAt, "must backtrack to the passage");
                if (course.bridge()) {
                    int approach = course.flightsBeforeBridge();
                    helper.assertTrue(walker.crossedBridge > walker.landings.get(approach)
                                    && walker.crossedBridge < walker.landings.get(approach + 1),
                            "must walk across the bridge between the two flights");
                }
                if (walker.crossing != null) walker.crossing.check(helper, tick);
                if (walker.arrival < 0) walker.arrival = tick;
                double reach = mob.getBbWidth() * 2;
                if (walker.contact < 0 && distance <= reach * reach + player.getBbWidth()) walker.contact = tick;
            }
        }

        private void finish(boolean success, long tick) {
            finished = true;
            Map<String, Object> result = new LinkedHashMap<>();
            try {
                if (runtime == null) return;
                result.put("ticks", tick);
                result.put("spawnWaitTicks", started);
                Vec3 delta = course.target().subtract(Vec3.atBottomCenterOf(course.spawn));
                result.put("horizontal", Math.hypot(delta.x, delta.z));
                result.put("hallLength", Math.hypot(course.length, course.stairZ()));
                result.put("vertical", course.floors * course.rise);
                result.put("floorRise", course.rise);
                result.put("count", count);
                result.put("targetMotion", motion.name());
                if (motion == Motion.PATROL) result.put("furthestPatrol", furthestPatrol);
                if (course == Course.MUTATION || course == Course.GATE) {
                    result.put("closedAt", closedAt);
                    result.put("crossedAt", crossedAt);
                }
                if (count == 1) result.putAll(walkers.get(0).observations(origin, fixture));
                else result.put("walkers", walkers.stream().map(w -> w.observations(origin, fixture)).toList());
                result.put("requeued", requeued);
                result.put("discarded", discarded);
                result.put("maxExpansions", maxExpansions);
                result.put("maxGeometry", maxGeometry);
                result.put("planning", runtime.planningStats());
                var cache = runtime.cacheStats();
                result.put("cache", cache);
                helper.assertTrue(cache.peakTransientEntries() <= cache.transientLimit(), "room capacity exceeded");
                result.put("samples", samples);
                if (!success) result.put("diagnosis", mobs.stream().map(runtime::describe).toList());
            } finally {
                try {
                    if (recycler != null) recycler.reset();
                    mobs.forEach(Mob::discard);
                    if (fixture != null) fixture.close();
                } finally {
                    for (ChunkPos ticket : tickets) helper.getLevel().setChunkForced(ticket.x, ticket.z, false);
                }
            }
            boolean released = runtime.controllerCount() == 0 && runtime.planningStats().activeRequests() == 0
                    && runtime.planningStats().searchRecords() == 0 && runtime.cacheStats().transientEntries() == 0;
            result.put("released", released);
            result.put("success", success && released);
            ZombiesNavigationTestReport.write(scenario, result);
            helper.assertTrue(released, "room teardown leaked navigation state");
        }
    }
}
