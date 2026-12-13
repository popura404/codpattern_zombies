package com.cdp.codpattern.app.zombies.gametest;

import com.cdp.codpattern.app.zombies.runtime.ZombiesWaveRuntimeState;
import com.cdp.codpattern.app.zombies.service.ZombiesMobRecycleService;
import com.cdp.codpattern.app.zombies.service.navigation.LayeredNavigationRuntime;
import com.cdp.codpattern.app.zombies.service.navigation.NavigationTuning;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import static com.cdp.codpattern.app.zombies.gametest.ZombiesNavigationShapeChecks.*;

/** Physical pursuit on registry blocks. All mobs, room budgets and the recycler stay active. */
@GameTestHolder("codpattern_navigation_shapes")
@PrefixGameTestTemplate(false)
public final class ZombiesNavigationShapeGameTests {
    private static final String ROOM = "zombies_navigation";
    private static final int DEADLINE = 1600;
    private static final int TIMEOUT = DEADLINE + 180;

    @GameTest(setupTicks = 20, template = ROOM, batch = "shape_states", timeoutTicks = 60)
    public static void realQuarterBandsAndFactoryStates(GameTestHelper helper) {
        verifyStates(helper);
        helper.succeed();
    }

    @GameTest(setupTicks = 20, template = ROOM, batch = "shape_changes", timeoutTicks = 60)
    public static void clearanceUsesTheLiveOrientationFluidAndSupport(GameTestHelper helper) {
        verifyChanges(helper);
        helper.succeed();
    }

    @GameTest(setupTicks = 20, template = ROOM, batch = "shape_ramp_1", timeoutTicks = TIMEOUT)
    public static void climbsMixedQuarterAndHalfSteps(GameTestHelper helper) {
        run(helper, Lane.RAMP, 1);
    }

    @GameTest(setupTicks = 20, template = ROOM, batch = "shape_quarter_1", timeoutTicks = TIMEOUT)
    public static void keepsClearanceOnVerticalQuarters(GameTestHelper helper) {
        run(helper, Lane.QUARTER, 1);
    }

    @GameTest(setupTicks = 20, template = ROOM, batch = "shape_table_1", timeoutTicks = TIMEOUT)
    public static void walksBesideEastFacingFurniture(GameTestHelper helper) {
        run(helper, Lane.TABLE, 1);
    }

    @GameTest(setupTicks = 20, template = ROOM, batch = "shape_dogleg_1", timeoutTicks = TIMEOUT)
    public static void turnsInsideOneCellBetweenOppositeQuarters(GameTestHelper helper) {
        run(helper, Lane.DOGLEG, 1);
    }

    @GameTest(setupTicks = 20, template = ROOM, batch = "shape_halves_8", timeoutTicks = TIMEOUT)
    public static void sharesTheGapBetweenVerticalSlabs(GameTestHelper helper) {
        run(helper, Lane.HALVES, 8);
    }

    @GameTest(setupTicks = 20, template = ROOM, batch = "shape_quarter_8", timeoutTicks = TIMEOUT)
    public static void eightPursuersClearTheSameQuarterOpening(GameTestHelper helper) {
        run(helper, Lane.QUARTER, 8);
    }

    @GameTest(setupTicks = 20, template = ROOM, batch = "shape_table_8", timeoutTicks = TIMEOUT)
    public static void eightPursuersPassFoldedFurniture(GameTestHelper helper) {
        run(helper, Lane.TABLE, 8);
    }

    @GameTest(setupTicks = 20, template = ROOM, batch = "shape_turn_1", timeoutTicks = TIMEOUT)
    public static void rechecksTheFarWallAfterItTurns(GameTestHelper helper) {
        run(helper, Lane.TURN, 1);
    }

    @GameTest(setupTicks = 20, template = ROOM, batch = "shape_detour_1", timeoutTicks = TIMEOUT)
    public static void goesAroundAnImpassableHalfBlockGap(GameTestHelper helper) {
        run(helper, Lane.DETOUR, 1);
    }

    @GameTest(setupTicks = 20, template = ROOM, batch = "shape_registry", timeoutTicks = TIMEOUT)
    public static void onlyDryUnitCubesUseTheFastPath(GameTestHelper helper) {
        verifyRegistry(helper);
    }

    @GameTest(setupTicks = 20, template = ROOM, batch = "shape_ridge_1", timeoutTicks = TIMEOUT)
    public static void crossesAlternatingHalfByHalfRidges(GameTestHelper helper) {
        run(helper, Lane.RIDGE, 1);
    }

    @GameTest(setupTicks = 20, template = ROOM, batch = "shape_bridge_1", timeoutTicks = TIMEOUT)
    public static void crossesQuarterPostsAndHollowShelves(GameTestHelper helper) {
        run(helper, Lane.BRIDGE, 1);
    }

    @GameTest(setupTicks = 20, template = ROOM, batch = "shape_trim_1", timeoutTicks = TIMEOUT)
    public static void avoidsRepeatedJumpsNextToThinDecorations(GameTestHelper helper) {
        run(helper, Lane.TRIM, 1);
    }

    @GameTest(setupTicks = 20, template = ROOM, batch = "shape_halves_16", timeoutTicks = TIMEOUT)
    public static void sixteenPursuersFollowTheSeam(GameTestHelper helper) {
        run(helper, Lane.HALVES, 16);
    }

    @GameTest(setupTicks = 20, template = ROOM, batch = "shape_quarter_16", timeoutTicks = TIMEOUT)
    public static void sixteenPursuersShareTheQuarterOpening(GameTestHelper helper) {
        run(helper, Lane.QUARTER, 16);
    }

    @GameTest(setupTicks = 20, template = ROOM, batch = "shape_table_16", timeoutTicks = TIMEOUT)
    public static void sixteenPursuersPassFoldedFurniture(GameTestHelper helper) {
        run(helper, Lane.TABLE, 16);
    }

    @GameTest(setupTicks = 20, template = ROOM, batch = "shape_dogleg_8", timeoutTicks = TIMEOUT)
    public static void eightPursuersTurnBetweenOppositeQuarters(GameTestHelper helper) {
        run(helper, Lane.DOGLEG, 8);
    }

    @GameTest(setupTicks = 20, template = ROOM, batch = "shape_turn_8", timeoutTicks = TIMEOUT)
    public static void eightPursuersAdaptToTheTurningWall(GameTestHelper helper) {
        run(helper, Lane.TURN, 8);
    }

    @GameTest(setupTicks = 20, template = ROOM, batch = "shape_dense_halves", timeoutTicks = TIMEOUT)
    public static void thirtyTwoPursuersFollowTheSeam(GameTestHelper helper) {
        run(helper, Lane.HALVES, 32);
    }

    @GameTest(setupTicks = 20, template = ROOM, batch = "shape_dense_quarter", timeoutTicks = TIMEOUT)
    public static void thirtyTwoPursuersShareTheQuarterOpening(GameTestHelper helper) {
        run(helper, Lane.QUARTER, 32);
    }

    @GameTest(setupTicks = 20, template = ROOM, batch = "shape_dense_table", timeoutTicks = TIMEOUT)
    public static void thirtyTwoPursuersPassFoldedFurniture(GameTestHelper helper) {
        run(helper, Lane.TABLE, 32);
    }

    @GameTest(setupTicks = 20, template = ROOM, batch = "shape_dense_table_rotated", timeoutTicks = TIMEOUT)
    public static void crowdedFoldedTablesAlongZ(GameTestHelper helper) {
        run(helper, Lane.TABLE, 32, true);
    }

    @GameTest(setupTicks = 20, template = ROOM, batch = "shape_dense_ramp", timeoutTicks = TIMEOUT)
    public static void thirtyTwoPursuersClimbMixedQuarterSteps(GameTestHelper helper) {
        run(helper, Lane.RAMP, 32);
    }

    @GameTest(setupTicks = 20, template = ROOM, batch = "shape_dense_dogleg", timeoutTicks = TIMEOUT)
    public static void thirtyTwoPursuersTurnBetweenOppositeQuarters(GameTestHelper helper) {
        run(helper, Lane.DOGLEG, 32);
    }

    private enum Lane { RIDGE, BRIDGE, TRIM, RAMP, QUARTER, TABLE, DOGLEG, HALVES, TURN, DETOUR }

    private static void run(GameTestHelper helper, Lane lane, int count) {
        run(helper, lane, count, lane == Lane.TABLE && count == 1);
    }

    private static void run(GameTestHelper helper, Lane lane, int count, boolean rotated) {
        BlockPos[] spawns = new BlockPos[count];
        for (int i = 0; i < count; i++) {
            spawns[i] = switch (count) {
                case 1 -> new BlockPos(3, 1, 10);
                case 8 -> new BlockPos(3 + i % 2 * 2, 1, 7 + i / 2 * 2);
                case 16 -> new BlockPos(2 + i % 4, 1, 7 + i / 4 * 2);
                case 32 -> new BlockPos(2 + i % 4, 1, 6 + i / 4);
                default -> throw new IllegalArgumentException("unsupported wave size " + count);
            };
        }
        if (rotated) {
            for (int i = 0; i < count; i++) {
                BlockPos pos = spawns[i];
                spawns[i] = new BlockPos(pos.getZ(), pos.getY(), pos.getX());
            }
        }
        build(helper, lane, rotated);
        helper.onEachTick(new Runnable() {
            private Trial trial;

            @Override public void run() {
                if (trial == null) {
                    for (BlockPos spawn : spawns) {
                        BlockPos pos = helper.absolutePos(spawn);
                        if (!helper.getLevel().isPositionEntityTicking(pos)
                                || !helper.getLevel().areEntitiesLoaded(ChunkPos.asLong(pos))) {
                            helper.assertTrue(helper.getTick() < 160, "spawn chunk never became ready");
                            return;
                        }
                    }
                    trial = new Trial(helper, lane, rotated, spawns);
                }
                trial.tick();
            }
        });
    }

    private static void build(GameTestHelper helper, Lane lane, boolean rotated) {
        var cube = block("white_worn_concrete");
        for (int x = 1; x <= 22; x++) for (int z = 5; z <= 15; z++) {
            BlockPos floor = rotated ? new BlockPos(z, 0, x) : new BlockPos(x, 0, z);
            helper.setBlock(floor, cube);
            helper.setBlock(floor.above(5), Blocks.STONE);
            boolean wall = z != 10 && !(lane == Lane.DETOUR && z == 12);
            if (x == 1 || x == 22 || z == 5 || z == 15 || x >= 7 && x <= 15 && wall)
                for (int y = 1; y <= 4; y++) helper.setBlock(floor.above(y), Blocks.STONE);
        }
        for (int x = 7; x <= 15; x++) {
            BlockPos pos = rotated ? new BlockPos(10, 1, x) : new BlockPos(x, 1, 10);
            switch (lane) {
                case RAMP -> helper.setBlock(pos, switch (x) {
                    case 7, 14 -> quarters("bottom", "none");
                    case 8 -> Blocks.SMOOTH_STONE_SLAB.defaultBlockState();
                    case 9, 12 -> quarters("bottom", "both");
                    case 10 -> quarters("both", "none");
                    case 11 -> cube;
                    case 13 -> block("slab_white_concrete", "type", "bottom");
                    default -> block("painting_0");
                });
                case RIDGE -> helper.setBlock(pos, block("ridge_white_concrete", "facing", x % 2 == 0 ? "north" : "south"));
                case BRIDGE -> helper.setBlock(pos.below(), block(x < 12 ? "column_white_concrete" : "shelf_white_concrete"));
                case TRIM -> helper.setBlock(pos, block(x % 2 == 0 ? "wheel" : "menu", "facing", "north"));
                case TABLE -> helper.setBlock(pos, table(rotated ? "east" : "south", "1"));
                case QUARTER -> wall(helper, pos, side(true, "south"));
                case DOGLEG -> {
                    if (x != 11) wall(helper, pos, side(true, x < 11 ? "south" : "north"));
                }
                case HALVES -> {
                    wall(helper, pos.north(), side(false, "north"));
                    wall(helper, pos, side(false, "south"));
                }
                case DETOUR -> wall(helper, pos, side(false, "south"));
                case TURN -> {
                    if (x < 10 || x > 12) wall(helper, pos, side(true, "south"));
                }
            }
        }
    }

    private static void wall(GameTestHelper helper, BlockPos pos, BlockState state) {
        for (int y = 0; y < 3; y++) helper.setBlock(pos.above(y), state);
    }

    private static final class Trial {
        final GameTestHelper helper;
        final Lane lane;
        final boolean rotated;
        final long start;
        final Vec3 origin;
        final ZombiesNavigationGameTests.Fixture fixture;
        final ZombiesWaveRuntimeState wave = new ZombiesWaveRuntimeState();
        final List<Mob> mobs = new ArrayList<>();
        final ZombiesMobRecycleService recycler;
        final LayeredNavigationRuntime runtime;
        final Vec3[] previous;
        final Map<Integer, Long> arrivals = new TreeMap<>();
        final Map<Integer, Long> crossings = new TreeMap<>();
        long geometry, expansions, peakWork, requests, peakExpansions;
        boolean turned, finished;
        int surfaces, jumps;
        boolean airborne;

        Trial(GameTestHelper helper, Lane lane, boolean rotated, BlockPos[] spawns) {
            this.helper = helper;
            this.lane = lane;
            this.rotated = rotated;
            start = helper.getTick();
            origin = helper.absoluteVec(Vec3.ZERO);
            previous = new Vec3[spawns.length];
            fixture = new ZombiesNavigationGameTests.Fixture(helper,
                    rotated ? new Vec3(10.5, 1, 20.5) : new Vec3(20.5, 1, 10.5));
            try {
                recycler = fixture.createRecycler();
                ZombiesNavigationTestWave.spawn(helper, fixture, spawns, wave, mobs);
                runtime = LayeredNavigationRuntime.of(mobs.get(0));
                for (int i = 0; i < mobs.size(); i++) previous[i] = mobs.get(i).position();
            } catch (RuntimeException | Error failure) {
                close();
                throw failure;
            }
        }

        void tick() {
            if (finished) return;
            long elapsed = helper.getTick() - start;
            try {
                var player = fixture.player;
                player.setHealth(player.getMaxHealth());
                player.invulnerableTime = 20;
                var stats = runtime.planningStats();
                requests = stats.requests();
                peakExpansions = Math.max(peakExpansions, stats.expansions() - expansions);
                peakWork = Math.max(peakWork, stats.geometry() - geometry);
                helper.assertTrue(peakWork <= NavigationTuning.DEFAULT.roomGeometry()
                                && peakExpansions <= NavigationTuning.DEFAULT.roomExpansions(),
                        "shape navigation exceeded the per-tick room budget");
                geometry = stats.geometry();
                expansions = stats.expansions();
                var scan = recycler.tick(fixture.roomId(), helper.getLevel(), wave, elapsed);
                helper.assertTrue(scan.requeued() == 0 && scan.discarded() == 0 && wave.activeZombies() == mobs.size()
                                && fixture.ownedRoomCount() == mobs.size() && wave.remainingBudget() == 0,
                        "lost an original mob on " + lane + " at " + elapsed + ", arrivals=" + arrivals);
                for (int i = 0; i < mobs.size(); i++) {
                    Mob mob = mobs.get(i);
                    helper.assertTrue(mob.isAlive() && helper.getLevel().getEntity(mob.getUUID()) == mob
                                    && mob.position().distanceToSqr(previous[i]) < 4, "mob disappeared or skipped geometry");
                    previous[i] = mob.position();
                    observe(mob, i, elapsed);
                    double reach = mob.getBbWidth() * 2;
                    double range = mobs.size() == 1 ? reach * reach + player.getBbWidth() : 3.5 * 3.5;
                    if (mob.onGround() && mob.getTarget() == player && mob.distanceToSqr(player) <= range
                            && mob.getSensing().hasLineOfSight(player)) arrivals.putIfAbsent(i, elapsed);
                }
                if (arrivals.size() == mobs.size()) {
                    helper.assertTrue(crossings.size() == mobs.size(), "missed a crossing on " + lane);
                    helper.assertTrue(lane != Lane.TURN || turned, "far wall never changed");
                    helper.assertTrue(lane != Lane.RAMP || (surfaces & 14) == 14, "missed a fractional height");
                    helper.assertTrue(lane != Lane.RIDGE || surfaces == 4, "failed to stand on a quarter ridge");
                    helper.assertTrue(lane != Lane.BRIDGE || surfaces == 1, "lost support on the narrow bridge");
                    helper.assertTrue(lane != Lane.TRIM || jumps <= 2, "repeated jumps on a clear centreline: " + jumps);
                    close();
                    helper.succeed();
                } else helper.assertTrue(elapsed < DEADLINE, "timed out on " + lane + ", arrivals=" + arrivals);
            } catch (RuntimeException | Error failure) {
                close();
                throw failure;
            }
        }

        private void observe(Mob mob, int index, long elapsed) {
            Vec3 p = mob.position().subtract(origin);
            double along = rotated ? p.z : p.x, across = rotated ? p.x : p.z;
            if (lane == Lane.TURN && !turned && along > 8) {
                for (int x = 13; x <= 15; x++) wall(helper, new BlockPos(x, 1, 10), side(true, "north"));
                turned = true;
            }
            if (along < 7 || along >= 16) return;
            if (along >= 7.5 && !crossings.containsKey(index)) crossings.put(index, elapsed);
            double half = mob.getBbWidth() / 2;
            if (lane == Lane.DETOUR) helper.assertTrue(across > 12, "squeezed through a half-block aperture");
            if ((lane == Lane.RAMP || lane == Lane.RIDGE || lane == Lane.BRIDGE) && mob.onGround())
                surfaces |= 1 << (int) Math.round((p.y - 1) * 4);
            if (lane == Lane.TRIM) {
                if (p.y > 1.25 && !airborne) jumps++;
                airborne = p.y > 1.25;
            }
            if (lane == Lane.QUARTER || lane == Lane.TABLE) {
                helper.assertTrue(across - half >= 10 - 1e-6 && across + half <= 10.75 + 1e-6,
                        "body crossed the side of the passage at " + p);
                if (mobs.size() == 1) helper.assertTrue(p.y < 1.01, "jumped against a side obstacle at " + p);
            }
            helper.assertTrue(!helper.getLevel().getBlockCollisions(mob, mob.getBoundingBox().deflate(1e-6))
                    .iterator().hasNext(), "collision at " + p);
        }

        private void close() {
            if (finished) return;
            finished = true;
            mobs.forEach(Mob::discard);
            fixture.close();
            String name = lane.name().toLowerCase(Locale.ROOT) + (rotated ? "-z" : "");
            ZombiesNavigationTestReport.write("shape-" + name + "-" + mobs.size(), Map.ofEntries(
                    Map.entry("version", version()), Map.entry("arrivals", arrivals), Map.entry("crossings", crossings),
                    Map.entry("geometry", geometry), Map.entry("expansions", expansions),
                    Map.entry("peakGeometryPerTick", peakWork), Map.entry("peakExpansionsPerTick", peakExpansions),
                    Map.entry("requests", requests), Map.entry("turned", turned), Map.entry("surfaces", surfaces),
                    Map.entry("jumps", jumps)));
        }
    }
}
