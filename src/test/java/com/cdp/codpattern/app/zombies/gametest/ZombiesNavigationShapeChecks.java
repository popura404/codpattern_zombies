package com.cdp.codpattern.app.zombies.gametest;

import com.cdp.codpattern.app.match.model.RoomId;
import com.cdp.codpattern.app.zombies.service.navigation.MovementProfile;
import com.cdp.codpattern.app.zombies.service.navigation.NavigationContext;
import com.cdp.codpattern.app.zombies.service.navigation.NavigationGraphCache;
import com.cdp.codpattern.app.zombies.service.navigation.OrdinaryBlockClassifier;
import com.cdp.codpattern.app.zombies.service.navigation.SurfaceNode;
import com.cdp.codpattern.app.zombies.service.navigation.TraversalEdge;
import com.cdp.codpattern.app.zombies.service.navigation.TraversalValidator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraftforge.fml.ModList;
import net.minecraftforge.registries.ForgeRegistries;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.cdp.codpattern.app.zombies.gametest.ZombiesNavigationStairGameTests.propertyValue;
import static com.cdp.codpattern.app.zombies.gametest.ZombiesNavigationStairGameTests.yuushyaBlock;

/** Independent collision fixtures for the optional, unmodified mod. */
final class ZombiesNavigationShapeChecks {
    private ZombiesNavigationShapeChecks() { }

    static BlockState block(String id, String... properties) {
        BlockState state = yuushyaBlock(id).defaultBlockState();
        for (int i = 0; i < properties.length; i += 2)
            state = propertyValue(state, properties[i], properties[i + 1]);
        return state;
    }

    static BlockState quarters(String outer, String inner) {
        return block("half_slab_white_concrete", "type", outer, "other", inner);
    }

    static BlockState side(boolean thin, String facing) {
        return block(thin ? "half_side_slab_white_concrete" : "side_slab_white_concrete", "facing", facing);
    }

    static BlockState table(String facing, String form) {
        return block("oak_foldable_table", "facing", facing, "form", form);
    }

    static String version() {
        return ModList.get().getModContainerById("yuushya").orElseThrow().getModInfo().getVersion().toString();
    }

    /** Compare every registered state to the real zombie collision, including wet and multipart states. */
    static void verifyRegistry(GameTestHelper helper) {
        BlockPos pos = helper.absolutePos(new BlockPos(8, 1, 8));
        Mob mob = EntityType.ZOMBIE.create(helper.getLevel());
        helper.assertTrue(mob != null, "real collision context required");
        mob.setPos(Vec3.atBottomCenterOf(pos));
        CollisionContext context = CollisionContext.of(mob);
        var blocks = ForgeRegistries.BLOCKS.getEntries().stream()
                .filter(entry -> entry.getKey().location().getNamespace().equals("yuushya"))
                .map(Map.Entry::getValue).toList();
        var states = blocks.stream().flatMap(block -> block.getStateDefinition().getPossibleStates().stream()).iterator();
        helper.onEachTick(new Runnable() {
            int total, accepted, full, wet, empty, hollow, multipart;
            @Override public void run() {
                try {
                    for (int i = 0; i < 2048 && states.hasNext(); i++) {
                        BlockState state = states.next();
                        VoxelShape actual = state.getCollisionShape(helper.getLevel(), pos, context);
                        boolean cube = !Shapes.joinIsNotEmpty(Shapes.block(), actual, BooleanOp.NOT_SAME);
                        boolean dry = state.getFluidState().isEmpty();
                        total++;
                        if (!dry) wet++;
                        if (cube) full++;
                        else if (actual.isEmpty()) empty++;
                        else {
                            if (actual.bounds().equals(Shapes.block().bounds())) hollow++;
                            if (actual.toAabbs().size() > 1) multipart++;
                        }
                        if (!OrdinaryBlockClassifier.isOrdinarySolid(state, helper.getLevel(), pos)) continue;
                        if (!dry || !cube) helper.fail("unsafe full-cube fast path for " + state);
                        accepted++;
                    }
                    if (states.hasNext()) return;
                    helper.assertTrue(accepted > 0 && wet > 0 && empty > 0 && hollow > 0 && multipart > 0,
                            "shape registry missed an expected category");
                    ZombiesNavigationTestReport.write("shape-registry", Map.of("version", version(), "blocks", blocks.size(),
                            "states", total, "accepted", accepted, "full", full, "wet", wet, "empty", empty,
                            "hollow", hollow, "multipart", multipart));
                    mob.discard();
                    helper.succeed();
                } catch (RuntimeException | Error failure) {
                    mob.discard();
                    throw failure;
                }
            }
        });
    }

    static void verifyStates(GameTestHelper helper) {
        helper.assertTrue(version().equals(System.getProperty("codpattern.zombies.navigationYuushyaVersion")),
                "the selected Yuushya release must be loaded");
        BlockPos pos = helper.absolutePos(new BlockPos(8, 1, 8));
        Mob mob = EntityType.ZOMBIE.create(helper.getLevel());
        helper.assertTrue(mob != null, "real collision context required");
        try {
            mob.setPos(Vec3.atBottomCenterOf(pos));
            CollisionContext context = CollisionContext.of(mob);
            // The two properties encode the outside and inside pair of bands, respectively.
            // Opposite outside quarters have full bounds while the middle is empty.
            List<String> modes = List.of("none", "bottom", "top", "both");
            for (int mask = 0; mask < 16; mask++) {
                BlockState state = quarters(modes.get((mask & 1) | (mask >> 2 & 2)), modes.get(mask >> 1 & 3));
                VoxelShape expected = Shapes.empty();
                for (int band = 0; band < 4; band++) {
                    if ((mask & 1 << band) != 0)
                        expected = Shapes.or(expected, Shapes.box(0, band * .25, 0, 1, (band + 1) * .25, 1));
                }
                compare(helper, pos, context, state, expected, false);
            }
            for (Direction direction : Direction.Plane.HORIZONTAL) {
                String facing = direction.getName();
                for (boolean thin : List.of(false, true)) {
                    double width = thin ? .25 : .5;
                    var shape = Shapes.box(direction == Direction.EAST ? 1 - width : 0, 0,
                            direction == Direction.SOUTH ? 1 - width : 0, direction == Direction.WEST ? width : 1,
                            1, direction == Direction.NORTH ? width : 1);
                    compare(helper, pos, context, side(thin, facing), shape, false);
                }
                compare(helper, pos, context, table(facing, "0"), Shapes.block(), true);
                compare(helper, pos, context, block("crate", "facing", facing, "waterlogged", "true"), Shapes.block(), false);
            }
            compare(helper, pos, context, block("slab_white_concrete", "type", "bottom"),
                    Shapes.box(0, 0, 0, 1, .5, 1), false);
            compare(helper, pos, context, block("slab_white_concrete", "type", "top"),
                    Shapes.box(0, .5, 0, 1, 1, 1), false);
            compare(helper, pos, context, block("ridge_white_concrete", "facing", "north"),
                    Shapes.box(0, 0, 0, 1, .5, .5), false);
            compare(helper, pos, context, block("column_white_concrete"),
                    Shapes.box(.25, 0, .25, .75, 1, .75), false);
            compare(helper, pos, context, block("menu", "facing", "north"),
                    Shapes.box(0, 0, 0, 1, 1.25, .125), false);
            compare(helper, pos, context, block("white_worn_concrete"), Shapes.block(), true);
            compare(helper, pos, context, block("painting_0"), Shapes.empty(), false);
            compare(helper, pos, context, block("recycle_bin_2"), Shapes.box(0, 0, 0, 1, 1.5, 1), false);
            ZombiesNavigationTestReport.write("shape-states", Map.of("version", version(), "quarterCombinations", 16,
                    "verticalOrientations", 8, "width", mob.getBbWidth(), "height", mob.getBbHeight()));
        } finally {
            mob.discard();
        }
    }

    private static void compare(GameTestHelper helper, BlockPos pos, CollisionContext context, BlockState state,
                                VoxelShape expected, boolean ordinary) {
        VoxelShape actual = state.getCollisionShape(helper.getLevel(), pos, context);
        helper.assertFalse(Shapes.joinIsNotEmpty(expected, actual, BooleanOp.NOT_SAME), "unexpected collision for " + state);
        helper.assertTrue(OrdinaryBlockClassifier.isOrdinarySolid(state, helper.getLevel(), pos) == ordinary,
                "unexpected full-cube classification for " + state);
    }

    static void verifyChanges(GameTestHelper helper) {
        Mob mob = EntityType.ZOMBIE.create(helper.getLevel());
        helper.assertTrue(mob != null && mob.getBbWidth() > .5 && mob.getBbWidth() < .65, "adult zombie required");
        Vec3 origin = helper.absoluteVec(Vec3.ZERO);
        Vec3 start = origin.add(7.5, 1, 8.33);
        var room = new NavigationContext(RoomId.of("zombies", "shapes-" + UUID.randomUUID()), helper.getLevel(),
                new AABB(origin, origin.add(24, 12, 24)), List::of, candidate -> candidate == mob, UUID.randomUUID());
        var cache = new NavigationGraphCache();
        var validator = new TraversalValidator(room, cache);
        BlockPos gate = new BlockPos(8, 1, 8);
        try {
            mob.setPos(start);
            mob.setOnGround(true);
            for (int x = 6; x <= 10; x++) {
                helper.setBlock(new BlockPos(x, 0, 8), block("white_worn_concrete"));
                helper.setBlock(new BlockPos(x, 1, 7), Blocks.STONE);
            }
            var profile = MovementProfile.from(mob);
            // The lip lies outside the swept body. Vanilla still checks the whole block
            // at the feet and would jump if this connection were issued as WALK.
            Vec3 centre = origin.add(7.5, 1, 8.5);
            var centred = new SurfaceNode(centre, cache.version(NavigationGraphCache.TileKey.at(centre)));
            helper.setBlock(gate, block("menu", "facing", "north"));
            try (var cursor = validator.beginConnection(mob, centred, centre.add(1, 0, 0), profile)) {
                var batch = validator.advanceConnection(cursor, 128, Long.MAX_VALUE);
                helper.assertTrue(batch.status() == TraversalValidator.ScanStatus.COMPLETE && batch.edges().size() == 1
                                && batch.edges().get(0).action() == TraversalEdge.Action.PRECISE_MOVE,
                        "the same height and a clear centre still require controlled steering beside a thin wall");
            }
            helper.setBlock(gate, side(true, "south"));
            var from = new SurfaceNode(start, cache.version(NavigationGraphCache.TileKey.at(start)));
            // A distant climb must not postpone the only side exit until every
            // centre on the starting floor has been explored.
            try (var cursor = validator.beginCoarseNeighbours(mob, from, profile, from.version())) {
                boolean sideExit = false;
                int work = 0;
                TraversalValidator.NeighborBatch batch;
                do {
                    batch = validator.advance(cursor, 4);
                    work += batch.workUsed();
                    helper.assertTrue(batch.workUsed() <= 4 && work < 4096, "unbounded passage discovery");
                    for (var candidate : batch.edges()) {
                        Vec3 end = candidate.to().feet().subtract(origin);
                        if (candidate.action() == TraversalEdge.Action.PRECISE_MOVE
                                && end.x > 8 && Math.abs(end.y - 1) < 1.0E-6 && end.z >= 8.3 && end.z <= 8.45)
                            sideExit = true;
                    }
                } while (batch.status() == TraversalValidator.ScanStatus.PENDING && batch.workUsed() > 0);
                helper.assertTrue(batch.status() == TraversalValidator.ScanStatus.COMPLETE && cursor.exhaustive() && sideExit,
                        "first pass must include the lateral exit beside the vertical quarter");
            }
            TraversalEdge edge;
            try (var cursor = validator.beginConnection(mob, from, start.add(1, 0, 0), profile)) {
                var batch = validator.advanceConnection(cursor, 128, Long.MAX_VALUE);
                helper.assertTrue(batch.status() == TraversalValidator.ScanStatus.COMPLETE && batch.edges().size() == 1,
                        "an aligned zombie must fit beside a vertical quarter");
                edge = batch.edges().get(0);
            }
            // No invalidation callback here. Each execution must see the current state anyway.
            verify(helper, mob, validator, edge, true);
            for (BlockState obstruction : List.of(side(false, "south"), side(true, "north"),
                    propertyValue(side(true, "south"), "waterlogged", "true"), block("recycle_bin_2"),
                    table("south", "0"), table("north", "1"))) {
                helper.setBlock(gate, obstruction);
                verify(helper, mob, validator, edge, false);
            }
            helper.setBlock(gate, table("south", "1"));
            verify(helper, mob, validator, edge, true);
            helper.setBlock(gate.above(), quarters("top", "none"));
            verify(helper, mob, validator, edge, false);
            helper.setBlock(gate.above(), Blocks.AIR);
            helper.setBlock(gate, block("painting_0"));
            verify(helper, mob, validator, edge, true);
            helper.setBlock(gate.below(), Blocks.AIR);
            verify(helper, mob, validator, edge, false);
        } finally {
            mob.discard();
        }
        helper.assertTrue(cache.stats().transientEntries() == 0, "shape validation leaked geometry");
    }

    private static void verify(GameTestHelper helper, Mob mob, TraversalValidator validator, TraversalEdge edge, boolean clear) {
        try (var validation = validator.beginValidation(mob, edge, MovementProfile.from(mob))) {
            var result = validator.advanceValidation(validation, 128, Long.MAX_VALUE);
            helper.assertTrue(result.status() == TraversalValidator.ScanStatus.COMPLETE
                            && result.verdict() == (clear ? TraversalValidator.Verdict.CLEAR : TraversalValidator.Verdict.BLOCKED),
                    "actual collision, support and fluid must agree with the verdict, expected clear=" + clear + ", got " + result);
        }
    }
}
