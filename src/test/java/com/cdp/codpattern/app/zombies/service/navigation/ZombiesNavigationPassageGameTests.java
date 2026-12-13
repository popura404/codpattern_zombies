package com.cdp.codpattern.app.zombies.service.navigation;

import com.cdp.codpattern.app.match.model.RoomId;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Check both halves of a combined arrival and movement proof in a real level. */
@GameTestHolder("codpattern_navigation_arrival")
@PrefixGameTestTemplate(false)
public final class ZombiesNavigationPassageGameTests {
    private static final BlockPos FLOOR = new BlockPos(8, 0, 8);
    private static final BlockPos WALL = new BlockPos(9, 1, 8);

    @GameTest(setupTicks = 20, template = "zombies_navigation", batch = "navigation_stair_survey", timeoutTicks = 40)
    public static void stairHintsAreDirectionalAndNeverLoadChunks(GameTestHelper helper) {
        Vec3 origin = helper.absoluteVec(Vec3.ZERO);
        var room = surveyRoom(helper, origin);
        // Straddle a section boundary. The game test world also exercises negative Y.
        int x = 18 - (helper.absolutePos(new BlockPos(2, 0, 0)).getX() & 15);
        var stair = Blocks.STONE_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.EAST);
        for (int i = 0; i < 3; i++) helper.setBlock(new BlockPos(x - 1 + i, 1 + i, 8), stair);
        Vec3 bottom = origin.add(x - 1.5, 1, 8.5), top = origin.add(x + 2.5, 4, 8.5);
        helper.assertTrue(bottom.equals(survey(helper, room, bottom, top)), "use the foot of the ascending stairs");
        helper.assertTrue(top.equals(survey(helper, room, top, bottom)), "use the head of the descending stairs");
        BlockPos middle = new BlockPos(x, 2, 8);
        helper.setBlock(middle, stair.setValue(StairBlock.FACING, Direction.WEST));
        helper.assertTrue(survey(helper, room, bottom, top) == null, "reject a reversed stair");
        helper.setBlock(middle, stair.setValue(StairBlock.HALF, Half.TOP));
        helper.assertTrue(survey(helper, room, top, bottom) == null, "reject an upside-down stair");

        Vec3 distant = origin.add(-4096, 0, -4096);
        BlockPos pos = BlockPos.containing(distant);
        var source = helper.getLevel().getChunkSource();
        helper.assertTrue(source.getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null, "need missing terrain");
        helper.assertTrue(survey(helper, surveyRoom(helper, distant), distant.add(2, 1, 2),
                        distant.add(2, 8, 2)) == null, "no hints from missing terrain");
        helper.assertTrue(source.getChunkNow(pos.getX() >> 4, pos.getZ() >> 4) == null, "must not load a chunk");
        helper.succeed();
    }

    private static NavigationContext surveyRoom(GameTestHelper helper, Vec3 corner) {
        return new NavigationContext(RoomId.of("zombies", "survey-" + UUID.randomUUID()),
                helper.getLevel(), new AABB(corner, corner.add(24, 12, 24)), List::of, mob -> false, UUID.randomUUID());
    }

    private static Vec3 survey(GameTestHelper helper, NavigationContext room, Vec3 from, Vec3 to) {
        var survey = new StairSurvey(from, to);
        for (int i = 0; i < StairSurvey.MAX_WORK && !survey.done(); i++)
            helper.assertTrue(survey.advance(room) <= TraversalValidator.BLOCK_BATCH, "bounded block reads");
        helper.assertTrue(survey.done(), "bounded survey work");
        return survey.entrance();
    }

    @GameTest(setupTicks = 20, template = "zombies_navigation", batch = "navigation_stair_corner", timeoutTicks = 40)
    public static void aShortPreciseCorrectionMustProveTheTurn(GameTestHelper helper) {
        helper.setBlock(FLOOR, Blocks.STONE);
        helper.setBlock(WALL.below(), Blocks.STONE);
        helper.setBlock(WALL.north(), Blocks.STONE);
        Vec3 centre = helper.absoluteVec(Vec3.atBottomCenterOf(FLOOR.above()));
        // Observed at a crowded landing. The body can stand at this position
        // but turning immediately would clip the wall north of the exit.
        Vec3 actual = centre.add(.100443, 0, -.301673);
        Mob mob = EntityType.ZOMBIE.create(helper.getLevel());
        helper.assertTrue(mob != null, "zombie required");
        var context = new NavigationContext(RoomId.of("zombies", "turn-" + UUID.randomUUID()),
                helper.getLevel(), new AABB(helper.absoluteVec(Vec3.ZERO), helper.absoluteVec(new Vec3(20, 8, 20))),
                List::of, candidate -> candidate == mob, UUID.randomUUID());
        var cache = new NavigationGraphCache();
        var validator = new TraversalValidator(context, cache);
        var profile = MovementProfile.from(mob);
        TraversalEdge exit = step(cache, centre);
        TraversalEdge correction = new TraversalEdge(new SurfaceNode(actual, exit.from().version()), exit.from(),
                TraversalEdge.Action.PRECISE_MOVE, List.of(actual, centre), actual.distanceTo(centre), exit.dependencies());
        try {
            mob.setPos(actual);
            mob.setOnGround(true);
            helper.assertTrue(LayeredNavigationRuntime.canPassOffCentre(correction, exit)
                            && !validator.isStanding(mob, exit.from(), profile, .15),
                    "a short correction needs through validation before skipping the centre");
            try (var stand = validator.beginStanding(mob, exit.from(), profile, .45);
                 var turn = validator.beginPassage(mob, exit, profile, .45);
                 var recover = validator.beginValidation(mob, correction, profile)) {
                helper.assertTrue(validator.advanceValidation(stand, 256, Long.MAX_VALUE).verdict()
                        == TraversalValidator.Verdict.CLEAR, "the old standing-only check would pass");
                helper.assertTrue(validator.advanceValidation(turn, 256, Long.MAX_VALUE).verdict()
                        == TraversalValidator.Verdict.BLOCKED, "the turn from the edge of the cell must be rejected");
                helper.assertFalse(turn.blockedDestination(), "a bad angle does not invalidate the planned landing");
                helper.assertTrue(validator.advanceValidation(recover, 256, Long.MAX_VALUE).verdict()
                        == TraversalValidator.Verdict.CLEAR, "moving to the centre must remain possible");
                helper.assertTrue(validator.canResume(recover), "an unchanged precise start retains its proof");
                mob.setPos(actual.add(.04, 0, 0));
                helper.assertTrue(validator.sameDeparture(recover) && !validator.canResume(recover),
                        "a small push during a narrow turn must be checked again");
            }
            mob.setPos(centre);
            mob.setOnGround(true);
            try (var turn = validator.beginPassage(mob, exit, profile, .15)) {
                helper.assertTrue(validator.advanceValidation(turn, 256, Long.MAX_VALUE).verdict()
                        == TraversalValidator.Verdict.CLEAR, "the exit is clear from the centre");
            }
        } finally {
            mob.discard();
        }
        helper.assertTrue(cache.stats().transientEntries() == 0, "local corner proofs must be released");
        helper.succeed();
    }

    @GameTest(setupTicks = 20, template = "zombies_navigation", batch = "navigation_merge", timeoutTicks = 40)
    public static void aPushPastALaneMergeStillNeedsSupportAndAClearExit(GameTestHelper helper) {
        for (int x = 7; x <= 10; x++) for (int z = 7; z <= 10; z++)
            helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
        Mob mob = EntityType.ZOMBIE.create(helper.getLevel());
        helper.assertTrue(mob != null, "real body required");
        var context = new NavigationContext(RoomId.of("zombies", "merge-" + UUID.randomUUID()),
                helper.getLevel(), new AABB(helper.absoluteVec(Vec3.ZERO), helper.absoluteVec(new Vec3(20, 8, 20))),
                List::of, candidate -> candidate == mob, UUID.randomUUID());
        var cache = new NavigationGraphCache();
        var validator = new TraversalValidator(context, cache);
        Vec3 centre = helper.absoluteVec(Vec3.atBottomCenterOf(FLOOR.above()));
        TraversalEdge entry = step(cache, centre.add(-1, 0, 0));
        Vec3 end = centre.add(1, 0, 1);
        var destination = new SurfaceNode(end, cache.version(NavigationGraphCache.TileKey.at(end)));
        var versions = new HashMap<NavigationGraphCache.TileKey, Long>();
        versions.put(entry.to().tile(), entry.to().version());
        versions.put(destination.tile(), destination.version());
        var exit = new TraversalEdge(entry.to(), destination, TraversalEdge.Action.WALK,
                List.of(centre, end), centre.distanceTo(end), versions);
        try {
            mob.setPos(centre.add(.80, 0, -.20));
            mob.setOnGround(true);
            helper.assertTrue(!validator.isStanding(mob, entry.to(), MovementProfile.from(mob), .45)
                    && PassagePolicy.pastMerge(entry, exit, mob.position()), "outside arrival radius but inside the exit lane");
            helper.assertTrue(checkMerge(validator, mob, exit) == TraversalValidator.Verdict.CLEAR,
                    "the pushed mob can continue along this walk");
            helper.setBlock(WALL.south(), Blocks.STONE);
            helper.assertTrue(checkMerge(validator, mob, exit) == TraversalValidator.Verdict.BLOCKED,
                    "an obstructed exit must prevent rejoining");
            helper.setBlock(WALL.south(), Blocks.AIR);
            for (int x = 8; x <= 10; x++) for (int z = 7; z <= 8; z++)
                helper.setBlock(new BlockPos(x, 0, z), Blocks.AIR);
            helper.assertTrue(checkMerge(validator, mob, exit) == TraversalValidator.Verdict.BLOCKED,
                    "an onGround flag cannot replace support under the displaced body");
        } finally {
            mob.discard();
        }
        helper.assertTrue(cache.stats().transientEntries() == 0, "merge proofs must be released");
        helper.succeed();
    }

    private static TraversalValidator.Verdict checkMerge(TraversalValidator validator, Mob mob, TraversalEdge exit) {
        try (var check = validator.beginPassage(mob, exit, MovementProfile.from(mob), PassagePolicy.REJOIN_RADIUS)) {
            return validator.advanceValidation(check, 256, Long.MAX_VALUE).verdict();
        }
    }

    @GameTest(setupTicks = 20, template = "zombies_navigation", batch = "navigation_diagonal", timeoutTicks = 40)
    public static void aDoneDiagonalPathStillNeedsPhysicalMovement(GameTestHelper helper) {
        for (int x = 8; x <= 10; x++) for (int z = 8; z <= 10; z++)
            helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
        Vec3 end = helper.absoluteVec(new Vec3(8.5, 1, 8.5));
        Vec3 start = end.add(1, 0, 1);
        var edge = new TraversalEdge(new SurfaceNode(start, 1), new SurfaceNode(end, 1),
                TraversalEdge.Action.WALK, List.of(start, end), Math.sqrt(2), Map.of());
        Mob mob = EntityType.ZOMBIE.create(helper.getLevel());
        helper.assertTrue(mob != null, "the real ground navigation is required");
        try {
            // Measured at the lip of a crowded stair. Vanilla finishes the
            // waypoint with the body still more than 0.8 blocks from its centre.
            mob.setPos(end.add(.67, 0, .54));
            mob.setOnGround(true);
            var navigation = mob.getNavigation();
            var path = NativeSegment.install(navigation, edge, true);
            helper.assertTrue(path != null && !path.isDone(), "the diagonal must start with an active endpoint");
            navigation.tick();
            helper.assertTrue(path.isDone() && mob.position().distanceToSqr(end) > .8 * .8,
                    "the native cursor can finish before physical arrival");
            helper.assertTrue(NativeSegment.finishPrecisely(RouteExecutionState.Phase.FOLLOW,
                            path, edge, mob.position(), true),
                    "a completed diagonal must hand off to precise movement");
            navigation.stop();
            helper.assertTrue(NativeSegment.finishPrecisely(RouteExecutionState.Phase.PRECISE,
                            null, edge, mob.position(), true),
                    "the precise approach must survive removal of the completed cursor");

            // Reinstall after a larger push. PathNavigation.moveTo can keep
            // an equal path even when its mutable cursor is already exhausted.
            mob.setPos(start);
            helper.assertFalse(NativeSegment.finishPrecisely(RouteExecutionState.Phase.PRECISE,
                            null, edge, start, true), "a larger push needs another approach");
            var old = NativeSegment.install(navigation, edge, true);
            helper.assertTrue(old != null, "the new approach must start");
            while (!old.isDone()) old.advance();
            var replacement = NativeSegment.install(navigation, edge, true);
            helper.assertTrue(replacement != null && replacement != old && replacement == navigation.getPath()
                            && replacement.getNextNodeIndex() == 1 && !replacement.isDone(),
                    "the same segment must restart with a fresh cursor");
            helper.succeed();
        } finally {
            mob.getNavigation().stop();
            mob.discard();
        }
    }

    @GameTest(setupTicks = 20, template = "zombies_navigation", batch = "navigation_suggestion", timeoutTicks = 40)
    public static void aSuggestedStepCachesOnlyThisMobAndNeverItsTerminalCheck(GameTestHelper helper) {
        for (int x = 7; x <= 10; x++) for (int z = 7; z <= 9; z++)
            helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
        Vec3 start = helper.absoluteVec(new Vec3(8.5, 1, 8.5));
        Mob first = EntityType.ZOMBIE.create(helper.getLevel()), second = EntityType.ZOMBIE.create(helper.getLevel());
        helper.assertTrue(first != null && second != null, "two distinct collision contexts required");
        first.setPos(start);
        second.setPos(start);
        var context = new NavigationContext(RoomId.of("zombies", "suggestion-" + UUID.randomUUID()),
                helper.getLevel(), new AABB(helper.absoluteVec(Vec3.ZERO), helper.absoluteVec(new Vec3(20, 8, 20))),
                List::of, candidate -> candidate == first || candidate == second, UUID.randomUUID());
        var cache = new NavigationGraphCache();
        var validator = new TraversalValidator(context, cache);
        TraversalEdge path = step(cache, start);
        var original = connect(helper, validator, first, path, false);
        helper.assertTrue(original.size() == 1, "open suggested step must be usable");
        long initialReads = validator.scanStats().blockReads();
        helper.assertTrue(initialReads > 0 && original.equals(connect(helper, validator, first, path, false))
                        && initialReads == validator.scanStats().blockReads(), "repeat step uses matching geometry");
        helper.assertTrue(original.equals(connect(helper, validator, second, path, false))
                        && validator.scanStats().blockReads() > initialReads, "another body needs independent evidence");
        // This standalone cache is deliberately not subscribed to block events.
        helper.setBlock(WALL, Blocks.STONE);
        helper.assertTrue(connect(helper, validator, first, path, true).isEmpty(),
                "a terminal connection always reads the fresh wall");
        cache.invalidate(new AABB(helper.absolutePos(WALL)), "wall");
        helper.assertTrue(connect(helper, validator, first, step(cache, start), false).isEmpty(),
                "invalidating the tile must discard suggested-step geometry too");
        helper.assertTrue(cache.stats().transientEntries() == 0, "suggested and terminal scans release scratch space");
        helper.succeed();
    }

    private static List<TraversalEdge> connect(GameTestHelper helper, TraversalValidator validator, Mob mob,
                                               TraversalEdge edge, boolean terminal) {
        var profile = MovementProfile.from(mob);
        try (var cursor = terminal ? validator.beginConnection(mob, edge.from(), edge.to().feet(), profile)
                : validator.beginSuggestedStep(mob, edge.from(), edge.to().feet(), profile)) {
            var batch = validator.advanceConnection(cursor, 128, Long.MAX_VALUE);
            helper.assertTrue(batch.status() == TraversalValidator.ScanStatus.COMPLETE, "local step must finish");
            return batch.edges();
        }
    }

    @GameTest(setupTicks = 20, template = "zombies_navigation", batch = "navigation_passage", timeoutTicks = 130)
    public static void combinedArrivalRechecksPositionFloorAndOnwardSweep(GameTestHelper helper) {
        for (int x = 7; x <= 10; x++) for (int z = 7; z <= 9; z++)
            helper.setBlock(new BlockPos(x, 0, z), Blocks.STONE);
        Vec3 start = helper.absoluteVec(new Vec3(8.5, 1, 8.5));
        Mob mob = EntityType.ZOMBIE.create(helper.getLevel());
        helper.assertTrue(mob != null, "real body required");
        // Keep the pose fixed even when support vanishes. The onGround flag
        // alone must never satisfy the standing proof.
        mob.setNoAi(true);
        mob.setInvulnerable(true);
        mob.moveTo(start.x, start.y, start.z, 0, 0);
        mob.setOnGround(true);
        helper.assertTrue(helper.getLevel().addFreshEntity(mob), "test body must enter the level");
        var context = new NavigationContext(RoomId.of("zombies", "passage-" + UUID.randomUUID()),
                helper.getLevel(), new AABB(helper.absoluteVec(Vec3.ZERO), helper.absoluteVec(new Vec3(20, 8, 20))),
                List::of, candidate -> candidate == mob, UUID.randomUUID());
        var planner = new NavigationPlanner(context);
        var profile = MovementProfile.from(mob);
        helper.onEachTick(new Runnable() {
            private Stage stage = Stage.INITIAL;
            private TraversalEdge edge = step(planner.cache(), start);

            @Override public void run() {
                try {
                    helper.assertTrue(helper.getTick() < 120, "no validation result in " + stage);
                    var verdict = switch (stage) {
                        case STAND_AT_WALL -> planner.requestArrivalValidation(mob, edge.from(), profile, .45);
                        case RESUMED -> planner.requestValidation(mob, edge, profile);
                        default -> planner.requestValidation(mob, edge, profile, .45);
                    };
                    if (verdict == TraversalValidator.Verdict.UNKNOWN) return;
                    switch (stage) {
                        case INITIAL -> {
                            helper.assertTrue(verdict == TraversalValidator.Verdict.CLEAR, "clear floor and exit required");
                            long work = planner.stats().geometry();
                            helper.assertTrue(work > 0 && planner.requestValidation(mob, edge, profile)
                                            == TraversalValidator.Verdict.CLEAR && planner.stats().geometry() == work,
                                    "a proved exit is available to the controller without rescanning");
                            helper.assertFalse(planner.recheckAfterQueue(mob), "waiting in place retains the proof");
                            // Move more than .2 while keeping the entire .6-wide body
                            // over the one support block we will remove.
                            mob.setPos(start.add(.16, 0, .16));
                            helper.assertTrue(mob.position().distanceToSqr(start) > .04
                                            && mob.getBoundingBox().maxX < start.x + .5
                                            && mob.getBoundingBox().maxZ < start.z + .5,
                                    "fixture must have exactly one possible support after moving");
                            helper.assertTrue(planner.requestValidation(mob, edge, profile, .45)
                                            == TraversalValidator.Verdict.UNKNOWN,
                                    "a different actual pose inside the same cell must queue a new scan");
                            stage = Stage.MOVED;
                        }
                        case MOVED -> {
                            helper.assertTrue(verdict == TraversalValidator.Verdict.CLEAR, "off-centre exit must be reproved");
                            mob.setPos(start.add(-.16, 0, -.16));
                            helper.assertTrue(planner.recheckAfterQueue(mob)
                                            && planner.requestValidation(mob, edge, profile) == TraversalValidator.Verdict.UNKNOWN,
                                    "a displaced queue exit must wait for a new sweep from the actual feet");
                            stage = Stage.RESUMED;
                        }
                        case RESUMED -> {
                            helper.assertTrue(verdict == TraversalValidator.Verdict.CLEAR, "the resumed body can leave");
                            helper.setBlock(FLOOR, Blocks.AIR);
                            planner.invalidate(new AABB(helper.absolutePos(FLOOR)), "removed-support");
                            helper.assertTrue(planner.requestValidation(mob, edge, profile, .45)
                                            != TraversalValidator.Verdict.CLEAR,
                                    "a terrain change must invalidate the previous combined proof");
                            edge = step(planner.cache(), start);
                            stage = Stage.NO_FLOOR;
                        }
                        case NO_FLOOR -> {
                            helper.assertTrue(verdict == TraversalValidator.Verdict.BLOCKED, "missing support returned " + verdict);
                            helper.setBlock(FLOOR, Blocks.STONE);
                            helper.setBlock(WALL, Blocks.STONE);
                            planner.invalidate(new AABB(helper.absolutePos(FLOOR)).minmax(new AABB(helper.absolutePos(WALL))),
                                    "changed-exit");
                            edge = step(planner.cache(), start);
                            stage = Stage.STAND_AT_WALL;
                        }
                        case STAND_AT_WALL -> {
                            helper.assertTrue(verdict == TraversalValidator.Verdict.CLEAR, "standing alone is possible");
                            stage = Stage.WALL;
                        }
                        case WALL -> {
                            helper.assertTrue(verdict == TraversalValidator.Verdict.BLOCKED, "blocked exit returned " + verdict);
                            helper.assertTrue(planner.cache().valid(edge), "testing a hypothetical exit must not evict terrain");
                            edge = exit(planner.cache(), start, true);
                            stage = Stage.STEP;
                        }
                        case STEP -> {
                            helper.assertTrue(verdict == TraversalValidator.Verdict.CLEAR, "a single block can be climbed");
                            // Both standing bodies fit, but a full-block jump needs additional headroom.
                            BlockPos ceiling = WALL.above(3);
                            helper.setBlock(ceiling, Blocks.STONE);
                            planner.invalidate(new AABB(helper.absolutePos(ceiling)), "blocked-step-apex");
                            edge = exit(planner.cache(), start, true);
                            stage = Stage.LOW_CEILING;
                        }
                        case LOW_CEILING -> {
                            helper.assertTrue(verdict == TraversalValidator.Verdict.BLOCKED, "the ascent must clear its apex");
                            planner.close();
                            mob.discard();
                            helper.assertTrue(planner.cache().stats().transientEntries() == 0, "proof ownership must end");
                            helper.succeed();
                        }
                    }
                } catch (RuntimeException | Error failure) {
                    planner.close();
                    mob.discard();
                    throw failure;
                }
            }
        });
    }

    private enum Stage { INITIAL, MOVED, RESUMED, NO_FLOOR, STAND_AT_WALL, WALL, STEP, LOW_CEILING }

    private static TraversalEdge step(NavigationGraphCache cache, Vec3 start) {
        return exit(cache, start, false);
    }

    private static TraversalEdge exit(NavigationGraphCache cache, Vec3 start, boolean climb) {
        Vec3 end = start.add(1, climb ? 1 : 0, 0);
        var from = new SurfaceNode(start, cache.version(NavigationGraphCache.TileKey.at(start)));
        var to = new SurfaceNode(end, cache.version(NavigationGraphCache.TileKey.at(end)));
        var versions = new HashMap<NavigationGraphCache.TileKey, Long>();
        versions.put(from.tile(), from.version());
        versions.put(to.tile(), to.version());
        return new TraversalEdge(from, to, climb ? TraversalEdge.Action.STEP : TraversalEdge.Action.WALK,
                List.of(start, end), 1, versions);
    }
}
