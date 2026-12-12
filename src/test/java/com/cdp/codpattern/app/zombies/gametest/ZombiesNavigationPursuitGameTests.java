package com.cdp.codpattern.app.zombies.gametest;

import com.cdp.codpattern.app.zombies.runtime.ZombiesWaveRuntimeState;
import com.cdp.codpattern.app.zombies.service.ZombiesMobRecycleService;
import com.cdp.codpattern.app.zombies.service.navigation.LayeredNavigationRuntime;
import com.cdp.codpattern.app.zombies.service.navigation.NavigationTuning;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.LongConsumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/** Production room targeting and recycling, with scripted player motion and a controlled queue. */
@GameTestHolder("codpattern_navigation_retarget")
@PrefixGameTestTemplate(false)
public final class ZombiesNavigationPursuitGameTests {
    private static final String STAIRS = "zombies_navigation_distant_stairs";
    private static final BlockPos SPAWN = new BlockPos(24, 1, 7);
    private static final BlockPos FRONT = new BlockPos(9, 1, 8);
    private static final BlockPos REAR = new BlockPos(8, 1, 8);
    private static final int SPAWN_WAIT = 160;
    private static final int DEADLINE = 2400;
    private static final int TIMEOUT = SPAWN_WAIT + DEADLINE + 10;
    private static final int GROUP_DEADLINE = 3200;
    private static final int GROUP_TIMEOUT = SPAWN_WAIT + GROUP_DEADLINE + 10;
    private static final int CROWD_DEADLINE = 4800;
    private static final int CROWD_TIMEOUT = SPAWN_WAIT + CROWD_DEADLINE + 10;

    @GameTest(setupTicks = 20, template = STAIRS, batch = "navigation_strafe", timeoutTicks = TIMEOUT)
    public static void followsUpperPlayerAcrossTiles(GameTestHelper helper) {
        single(helper, Motion.STRAFE);
    }

    @GameTest(setupTicks = 20, template = STAIRS, batch = "navigation_late_strafe", timeoutTicks = TIMEOUT)
    public static void keepsTheAscentWhenThePlayerStartsMoving(GameTestHelper helper) {
        single(helper, Motion.LATE_STRAFE);
    }

    @GameTest(setupTicks = 20, template = STAIRS, batch = "navigation_jump", timeoutTicks = TIMEOUT)
    public static void climbsToPlayerJumpingInPlace(GameTestHelper helper) {
        single(helper, Motion.JUMP);
    }

    @GameTest(setupTicks = 20, template = STAIRS, batch = "navigation_run", timeoutTicks = TIMEOUT)
    public static void pursuesPlayerRunningAndJumpingAcrossTheGallery(GameTestHelper helper) {
        single(helper, Motion.RUN);
    }

    @GameTest(setupTicks = 20, template = STAIRS, batch = "navigation_handoff", timeoutTicks = TIMEOUT)
    public static void keepsAnAscentWhileAnotherGoalControlsMovement(GameTestHelper helper) {
        single(helper, Motion.HANDOFF);
    }

    @GameTest(setupTicks = 20, template = STAIRS, batch = "navigation_ascent_8", timeoutTicks = GROUP_TIMEOUT)
    public static void eightOriginalZombiesFollowAPlayerUpDistantStairs(GameTestHelper helper) {
        group(helper, 8);
    }

    @GameTest(setupTicks = 20, template = STAIRS, batch = "navigation_ascent_24", timeoutTicks = GROUP_TIMEOUT)
    public static void twentyFourOriginalZombiesFollowAPlayerUpDistantStairs(GameTestHelper helper) {
        group(helper, 24);
    }

    @GameTest(setupTicks = 20, template = STAIRS, batch = "navigation_ascent_64", timeoutTicks = CROWD_TIMEOUT)
    public static void sixtyFourOriginalZombiesShareTheDistantStairs(GameTestHelper helper) {
        group(helper, 64);
    }

    @GameTest(setupTicks = 20, template = STAIRS, batch = "navigation_ascent_narrow", timeoutTicks = CROWD_TIMEOUT)
    public static void aSingleOpenStairColumnStillCarriesTheWave(GameTestHelper helper) {
        group(helper, 64, true);
    }

    @GameTest(setupTicks = 20, template = "zombies_navigation", batch = "navigation_queue", timeoutTicks = SPAWN_WAIT + 520)
    public static void onlyLiveMeleeCongestionDefersAnExpiredRecycle(GameTestHelper helper) {
        whenLoaded(helper, () -> startQueue(helper), FRONT, REAR);
    }

    @GameTest(setupTicks = 20, template = "zombies_navigation", batch = "navigation_membership", timeoutTicks = SPAWN_WAIT + 40)
    public static void targetChecksUseLiveMembershipEvenWhenTheRosterIsStale(GameTestHelper helper) {
        whenLoaded(helper, () -> startMembershipCheck(helper), FRONT);
    }

    private static LongConsumer startMembershipCheck(GameTestHelper helper) {
        class Membership implements Predicate<ServerPlayer> {
            ServerPlayer online;
            boolean available = true;

            @Override public boolean test(ServerPlayer player) {
                if (!available) throw new IllegalStateException("room unavailable");
                return player == online;
            }
        }
        for (int x = 7; x <= 14; x++) for (int z = 6; z <= 10; z++) {
            helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
            helper.setBlock(new BlockPos(x, 6, z), Blocks.STONE);
        }
        var fixture = new ZombiesNavigationGameTests.Fixture(helper, new Vec3(11.5, 1, 8.5));
        try {
            Membership members = new Membership();
            members.online = fixture.player;
            fixture.spawnService.configureNavigationContext(fixture.roomId(), helper.getLevel(),
                    new AABB(helper.absolutePos(BlockPos.ZERO), helper.absolutePos(new BlockPos(24, 12, 24))), members);
            Mob mob = fixture.spawn("zombie", FRONT);
            var runtime = LayeredNavigationRuntime.of(mob);
            helper.assertTrue(runtime.eligible(mob, fixture.player), "initial survivor must be eligible");
            members.online = null;
            helper.assertFalse(runtime.eligible(mob, fixture.player), "same-tick exit overrides a stale candidate list");
            // The closer original object remains in the list for the whole test.
            ServerPlayer replacement = fixture.addPlayer(new Vec3(13.5, 1, 8.5));
            replacement.setUUID(fixture.player.getUUID());
            members.online = replacement;
            helper.assertFalse(runtime.eligible(mob, fixture.player), "a reconnect invalidates the old player object");
            helper.assertTrue(runtime.eligible(mob, replacement), "a reconnect accepts the new player object");
            members.available = false;
            helper.assertFalse(runtime.eligible(mob, replacement), "failed room lookup must revoke eligibility");
            members.available = true;
            return tick -> {
                if (tick < 5) return;
                try {
                    helper.assertTrue(mob.getTarget() == replacement, "the targeting goal must adopt the live survivor");
                } finally {
                    fixture.close();
                }
                helper.succeed();
            };
        } catch (RuntimeException | Error failure) {
            fixture.close();
            throw failure;
        }
    }

    /** Structure placement loads entity sections asynchronously. No mob exists during this bounded wait. */
    private static void whenLoaded(GameTestHelper helper, Supplier<LongConsumer> start, BlockPos... spawns) {
        helper.onEachTick(new Runnable() {
            private LongConsumer observe;
            private long started;

            @Override public void run() {
                if (observe == null) {
                    for (BlockPos position : spawns) {
                        BlockPos spawn = helper.absolutePos(position);
                        if (!helper.getLevel().isPositionEntityTicking(spawn)
                                || !helper.getLevel().areEntitiesLoaded(ChunkPos.asLong(spawn))) {
                            helper.assertTrue(helper.getTick() < SPAWN_WAIT, "spawn chunk never became ready: " + spawn);
                            return;
                        }
                    }
                    started = helper.getTick();
                    observe = start.get();
                }
                try {
                    observe.accept(helper.getTick() - started);
                } catch (RuntimeException | Error failure) {
                    ZombiesNavigationTestTiming.finish(helper, false);
                    throw failure;
                }
            }
        });
    }

    private static LongConsumer startQueue(GameTestHelper helper) {
        for (int x = 5; x <= 14; x++) for (int z = 5; z <= 14; z++) {
            helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
            helper.setBlock(new BlockPos(x, 6, z), Blocks.STONE);
        }
        var fixture = new ZombiesNavigationGameTests.Fixture(helper, new Vec3(10.5, 1, 8.5));
        var recycler = fixture.createRecycler();
        try {
            Mob front = fixture.spawn("zombie", FRONT);
            Mob rear = fixture.spawn("zombie", REAR);
            // Freeze both AIs so no movement, attack, or planning credit can mask the timeout.
            front.setNoAi(true);
            rear.setNoAi(true);
            // NoAI skips even the initial gravity tick on the two full stone supports.
            front.setOnGround(true);
            rear.setOnGround(true);
            var runtime = LayeredNavigationRuntime.of(rear);
            var initial = runtime.progress(rear);
            recycler.tick(fixture.roomId(), helper.getLevel(), fixture.waveState(), 0);
            return tick -> {
                if (tick % 80 != 0 || tick < 80) return;
                try {
                    if (tick <= 400) {
                        helper.assertTrue(runtime.waitingForMelee(rear), "same-target front row must obstruct melee");
                        var scan = recycler.tick(fixture.roomId(), helper.getLevel(), fixture.waveState(), tick);
                        helper.assertTrue(scan.requeued() == 0 && !rear.isRemoved() && initial.equals(runtime.progress(rear)),
                                "queuing must defer this scan without renewing progress");
                        if (tick == 400) {
                            Vec3 original = fixture.player.position();
                            fixture.player.setPos(original.add(-2, 0, 2));
                            helper.assertFalse(runtime.waitingForMelee(rear), "a clear approach releases the queue");
                            fixture.player.setPos(original);
                            front.setTarget(null);
                            helper.assertFalse(runtime.waitingForMelee(rear), "an unrelated neighbour grants no protection");
                        }
                    } else {
                        var scan = recycler.tick(fixture.roomId(), helper.getLevel(), fixture.waveState(), tick);
                        helper.assertTrue(scan.requeued() == 1 && rear.isRemoved(),
                                "the first unblocked scan must still recycle a genuinely stalled mob");
                        recycler.reset();
                        fixture.close();
                        helper.succeed();
                    }
                } catch (RuntimeException | Error failure) {
                    recycler.reset();
                    fixture.close();
                    throw failure;
                }
            };
        } catch (RuntimeException | Error failure) {
            recycler.reset();
            fixture.close();
            throw failure;
        }
    }

    private enum Motion { STRAFE, LATE_STRAFE, JUMP, RUN, HANDOFF }

    private static void single(GameTestHelper helper, Motion motion) {
        ZombiesNavigationTestTiming.begin(helper, "pursuit-" + motion.name().toLowerCase(Locale.ROOT), true);
        whenLoaded(helper, () -> start(helper, motion), SPAWN);
    }

    private static void group(GameTestHelper helper, int count) {
        group(helper, count, false);
    }

    private static void group(GameTestHelper helper, int count, boolean narrow) {
        ZombiesNavigationTestTiming.begin(helper, "group-ascent-" + (narrow ? "narrow" : count), true);
        BlockPos[] spawns = new BlockPos[count];
        int columns = count == 64 ? 12 : 8;
        for (int i = 0; i < count; i++) spawns[i] = new BlockPos(24 - columns / 2 + i % columns, 1, 7 - i / columns);
        whenLoaded(helper, () -> new Group(helper, spawns, narrow)::observe, spawns);
    }

    /** One real wave so all original entities, including the rear row, face the real recycler. */
    private static final class Group {
        final GameTestHelper helper;
        final ZombiesNavigationGameTests.Fixture fixture;
        final ZombiesWaveRuntimeState state = new ZombiesWaveRuntimeState();
        final ZombiesMobRecycleService recycler;
        final List<Mob> mobs = new ArrayList<>();
        final Map<Integer, Long> firstEdges = new LinkedHashMap<>();
        final Map<Integer, Long> arrivals = new LinkedHashMap<>();
        final Set<Integer> occupiedColumns = new TreeSet<>();
        final Vec3 origin;
        final boolean narrow;
        final LayeredNavigationRuntime runtime;
        final Vec3 target;
        final Vec3[] previous;
        long geometry, maxWork, expansions, maxExpansions;
        boolean finished;

        Group(GameTestHelper helper, BlockPos[] spawns, boolean narrow) {
            this.helper = helper;
            this.narrow = narrow;
            origin = helper.absoluteVec(Vec3.ZERO);
            previous = new Vec3[spawns.length];
            fixture = ZombiesNavigationStairGameTests.distantStairs(helper);
            recycler = fixture.createRecycler();
            target = fixture.player.position();
            try {
                if (narrow) {
                    for (int x = 22; x <= 26; x++) if (x != 24)
                        for (int z = 34; z <= 44; z++) for (int y = z - 29; y < 19; y++)
                            helper.setBlock(new BlockPos(x, y, z), Blocks.STONE);
                }
                ZombiesNavigationTestWave.spawn(helper, fixture, spawns, state, mobs);
                for (int i = 0; i < spawns.length; i++) previous[i] = mobs.get(i).position();
                runtime = LayeredNavigationRuntime.of(mobs.get(0));
            } catch (RuntimeException | Error failure) {
                close();
                throw failure;
            }
        }

        void observe(long tick) {
            if (finished) return;
            try {
                var player = fixture.player;
                player.moveTo(target.x + 5 * Math.sin(.04 * tick), target.y, target.z, 0, 0);
                player.setHealth(player.getMaxHealth());
                player.invulnerableTime = 20;
                var stats = runtime.planningStats();
                maxWork = Math.max(maxWork, stats.geometry() - geometry);
                geometry = stats.geometry();
                helper.assertTrue(maxWork <= NavigationTuning.DEFAULT.roomGeometry(), "group geometry budget exceeded");
                maxExpansions = Math.max(maxExpansions, stats.expansions() - expansions);
                expansions = stats.expansions();
                helper.assertTrue(maxExpansions <= NavigationTuning.DEFAULT.roomExpansions(), "group search budget exceeded");
                var scan = recycler.tick(fixture.roomId(), helper.getLevel(), state, tick);
                helper.assertTrue(scan.requeued() == 0 && scan.discarded() == 0 && state.activeZombies() == mobs.size()
                                && state.remainingBudget() == 0 && fixture.ownedRoomCount() == mobs.size(),
                        "lost an original wave member while pursuing up distant stairs at tick " + tick);
                for (int i = 0; i < mobs.size(); i++) {
                    Mob mob = mobs.get(i);
                    helper.assertTrue(mob.isAlive() && helper.getLevel().getEntity(mob.getUUID()) == mob
                                    && mob.position().distanceToSqr(previous[i]) < 4,
                            "original pursuer " + i + " disappeared or skipped the stairs");
                    previous[i] = mob.position();
                    if (!firstEdges.containsKey(i) && runtime.activeEdge(mob) != null) firstEdges.put(i, tick);
                    double z = mob.getZ() - origin.z, y = mob.getY() - origin.y;
                    if (z >= 38 && z < 39 && y >= 8 && y <= 12)
                        occupiedColumns.add((int) Math.floor(mob.getX() - origin.x));
                    if (!arrivals.containsKey(i) && mob.onGround() && mob.getTarget() == player
                            && Math.abs(mob.getY() - player.getY()) < .15 && mob.distanceToSqr(player) < 16
                            && mob.getSensing().hasLineOfSight(player)) arrivals.put(i, tick);
                }
                if (arrivals.size() == mobs.size()) {
                    if (narrow) helper.assertTrue(occupiedColumns.equals(Set.of(24)), "must use only the open stair");
                    finish(true, tick);
                    ZombiesNavigationTestTiming.succeed(helper);
                } else if (tick >= (mobs.size() == 64 ? CROWD_DEADLINE : GROUP_DEADLINE)) {
                    ZombiesNavigationTestTiming.fail(helper, "distant stair arrivals " + arrivals.size() + "/" + mobs.size());
                }
            } catch (RuntimeException | Error failure) {
                if (!finished) finish(false, tick);
                throw failure;
            }
        }

        void finish(boolean success, long tick) {
            finished = true;
            var planning = runtime.planningStats();
            var cache = runtime.cacheStats();
            Map<Integer, String> remaining = new LinkedHashMap<>();
            for (int i = 0; i < mobs.size(); i++) if (!arrivals.containsKey(i)) {
                Mob mob = mobs.get(i);
                remaining.put(i, mob.position().subtract(origin) + " " + runtime.describe(mob));
            }
            close();
            boolean released = runtime.controllerCount() == 0 && runtime.cacheStats().transientEntries() == 0
                    && runtime.planningStats().searchRecords() == 0 && runtime.planningStats().activeRequests() == 0;
            Map<String, Object> report = new LinkedHashMap<>();
            report.put("success", success && released);
            report.put("ticks", tick);
            report.put("spawnWaitTicks", helper.getTick() - tick);
            report.put("firstEdges", firstEdges);
            report.put("arrivals", arrivals);
            report.put("maxRoomGeometryPerTick", maxWork);
            report.put("maxRoomExpansionsPerTick", maxExpansions);
            report.put("planning", planning);
            report.put("peakTransientEntries", cache.peakTransientEntries());
            report.put("released", released);
            report.put("stairColumns", occupiedColumns);
            report.put("unarrived", remaining);
            ZombiesNavigationTestReport.write("group-ascent-" + (narrow ? "narrow" : mobs.size()), report);
            helper.assertTrue(released, "closing the room must release all routes, searches and shared steps");
            helper.assertTrue(cache.peakTransientEntries() <= cache.transientLimit(), "room transient budget exceeded");
        }

        void close() {
            recycler.reset();
            mobs.forEach(Mob::discard);
            fixture.close();
        }
    }

    private static LongConsumer start(GameTestHelper helper, Motion motion) {
        var fixture = ZombiesNavigationStairGameTests.distantStairs(helper);
        try {
            return new Run(helper, fixture, motion)::observe;
        } catch (RuntimeException | Error failure) {
            fixture.close();
            throw failure;
        }
    }

    /** Hold MOVE during one search while the normal observation goal keeps sampling. */
    private static final class MovementPause extends Goal {
        private static final int DURATION = 64;
        int elapsed;
        boolean enabled;

        MovementPause() { setFlags(java.util.EnumSet.of(Flag.MOVE)); }
        @Override public boolean canUse() { return enabled && elapsed < DURATION; }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public void tick() { elapsed++; }
    }

    private static final class Run {
        final GameTestHelper helper;
        final ZombiesNavigationGameTests.Fixture fixture;
        final Motion motion;
        final ZombiesMobRecycleService recycler;
        final Mob mob;
        final LayeredNavigationRuntime runtime;
        final Vec3 origin, target;
        final MovementPause pause;
        Vec3 previous;
        long firstEdge = -1, firstAscent = -1, upperFloor = -1, previousGeometry, firstEdgeRequests;
        boolean finished;

        Run(GameTestHelper helper, ZombiesNavigationGameTests.Fixture fixture, Motion motion) {
            this.helper = helper;
            this.fixture = fixture;
            this.motion = motion;
            origin = helper.absoluteVec(Vec3.ZERO);
            target = fixture.player.position();
            mob = fixture.spawn("zombie", SPAWN);
            pause = motion == Motion.HANDOFF ? new MovementPause() : null;
            if (pause != null) mob.goalSelector.addGoal(0, pause);
            previous = mob.position();
            runtime = LayeredNavigationRuntime.of(mob);
            recycler = fixture.createRecycler();
        }

        void observe(long tick) {
            if (finished) return;
            try {
                Vec3 pos = mob.position();
                Vec3 relative = pos.subtract(origin);
                helper.assertTrue(pos.distanceToSqr(previous) < 4, "the monster must traverse the real geometry");
                previous = pos;
                if (firstAscent < 0 && relative.z >= 34 && relative.y > 4.5) firstAscent = tick;
                if (upperFloor < 0 && relative.y >= 14.95) upperFloor = tick;

                var player = fixture.player;
                Vec3 destination = switch (motion) {
                    case STRAFE -> target.add(5 * Math.sin(.04 * tick), 0, 0);
                    case LATE_STRAFE -> target.add(firstAscent < 0 ? 0 : 5 * Math.sin(.04 * (tick - firstAscent)), 0, 0);
                    case JUMP -> target.add(0, jumpHeight((int) (tick % 20)), 0);
                    case RUN -> target.add(15 * Math.sin(.019 * tick), jumpHeight((int) (tick % 20)), 0);
                    case HANDOFF -> target.add(.25 * pause.elapsed, 0, 0);
                };
                player.moveTo(destination.x, destination.y, destination.z, 0, 0);
                player.setHealth(player.getMaxHealth());
                player.invulnerableTime = 20;

                var stats = runtime.planningStats();
                helper.assertTrue(stats.geometry() - previousGeometry <= NavigationTuning.DEFAULT.roomGeometry(),
                        "moving targets must use the same per-room geometry budget");
                previousGeometry = stats.geometry();
                if (pause != null && stats.requests() > 0) pause.enabled = true;
                if (runtime.activeEdge(mob) != null && firstEdge < 0) {
                    helper.assertTrue(pause == null || pause.elapsed >= MovementPause.DURATION,
                            "the player must move sixteen blocks during the MOVE handoff");
                    firstEdge = tick;
                    firstEdgeRequests = stats.requests();
                }
                var recycled = recycler.tick(fixture.roomId(), helper.getLevel(), fixture.waveState(), tick);
                helper.assertTrue(recycled.requeued() == 0 && recycled.discarded() == 0 && mob.isAlive()
                                && helper.getLevel().getEntity(mob.getUUID()) == mob,
                        "reachable moving target lost its original pursuer at tick " + tick + ", requests=" + stats.requests());

                double reach = mob.getBbWidth() * 2;
                boolean arrived = mob.onGround() && mob.getTarget() == player && upperFloor >= 0
                        && mob.distanceToSqr(player) <= reach * reach + player.getBbWidth()
                        && mob.getSensing().hasLineOfSight(player);
                if (arrived) {
                    helper.assertTrue(firstAscent >= 0 && firstEdge >= 0 && firstEdgeRequests == 1,
                            "the first ascent must use one continuous search, requests=" + firstEdgeRequests);
                    finish(true, tick);
                    ZombiesNavigationTestTiming.succeed(helper);
                } else if (tick >= DEADLINE) {
                    ZombiesNavigationTestTiming.fail(helper, "no physical arrival for " + motion + " at " + relative
                            + ", " + runtime.describe(mob));
                }
            } catch (RuntimeException | Error failure) {
                if (!finished) finish(false, tick);
                throw failure;
            }
        }

        void finish(boolean success, long tick) {
            finished = true;
            try {
                Map<String, Object> result = new LinkedHashMap<>();
                result.put("success", success);
                result.put("ticks", tick);
                result.put("spawnWaitTicks", helper.getTick() - tick);
                result.put("firstEdge", firstEdge);
                result.put("firstEdgeRequests", firstEdgeRequests);
                result.put("firstAscent", firstAscent);
                result.put("upperFloor", upperFloor);
                result.put("planning", runtime.planningStats());
                ZombiesNavigationTestReport.write("pursuit-" + motion.name().toLowerCase(Locale.ROOT), result);
            } finally {
                recycler.reset();
                fixture.close();
            }
        }
    }

    private static double jumpHeight(int ticks) {
        double height = 0, speed = .42;
        for (int i = 0; i < ticks; i++) {
            height += speed;
            speed = (speed - .08) * .98;
        }
        return Math.max(0, height);
    }
}
