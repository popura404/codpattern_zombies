package com.cdp.codpattern.app.zombies.deploy;

import com.cdp.codpattern.CodPatternConstants;
import com.cdp.codpattern.app.match.deployment.ToolSource;
import com.cdp.codpattern.app.match.deployment.api.DeploymentData.Element;
import com.cdp.codpattern.app.match.deployment.api.DeploymentDelta.Edit;
import com.cdp.codpattern.app.match.deployment.api.DeploymentView;
import com.cdp.codpattern.compat.fpsmatch.map.zombies.ZombiesWorkbench;
import com.cdp.codpattern.app.zombies.map.ZombiesMapObjects;
import com.cdp.codpattern.app.zombies.service.ZombiesPurchasableBlockService;
import com.cdp.codpattern.common.block.CodPatternBlockRegister;
import com.cdp.codpattern.common.block.ZombiesBoxInteractionBlock;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import java.nio.file.Files;
import java.util.*;
import static com.cdp.codpattern.app.match.deployment.api.DeploymentDescriptor.Action.*;
import static com.cdp.codpattern.compat.fpsmatch.map.zombies.ZombiesWorkbench.*;

@GameTestHolder(CodPatternConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ZombiesPurchasableBlockGameTests {
    private ZombiesPurchasableBlockGameTests() { }

    @GameTest(template = "empty", batch = "zombies_deploy", timeoutTicks = 40, required = true)
    public static void boxesKeepEveryAdjacentSolidFaceVisible(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos center = helper.absolutePos(new BlockPos(0, 3, 0));
        BlockState stone = Blocks.STONE.defaultBlockState();
        Map<BlockPos, BlockState> original = new LinkedHashMap<>();
        original.put(center, level.getBlockState(center));
        for (Direction direction : Direction.values()) {
            BlockPos adjacent = center.relative(direction);
            original.put(adjacent, level.getBlockState(adjacent));
            level.setBlock(adjacent, stone, Block.UPDATE_ALL);
        }
        try {
            level.setBlock(center, stone, Block.UPDATE_ALL);
            check(!Block.shouldRenderFace(stone, level, center.above(), Direction.DOWN, center),
                    "control: a full stone cube must hide the adjacent stone face");
            for (Block box : boxes()) {
                BlockState state = box.defaultBlockState();
                level.setBlock(center, state, Block.UPDATE_ALL);
                for (Direction direction : Direction.values()) {
                    check(Block.shouldRenderFace(stone, level, center.relative(direction), direction.getOpposite(), center),
                            box + " must not hide the adjacent " + direction + " face");
                }
                check(!state.isSuffocating(level, center), box + " must not act as a suffocating full cube");
                check(!state.isViewBlocking(level, center), box + " must not block the entire view");
            }
            helper.succeed();
        } finally {
            restore(level, original);
        }
    }

    private static final List<String> TYPES = List.of("weaponWalls","ammoBoxes","armorStations",
            "sodaMachines","ultimateMachines","mysteryBoxes");

    private static DeploymentView create(ZombiesWorkbench editor, BlockPos p) {
        String name = "blocks-" + UUID.randomUUID().toString().substring(0,8);
        var room = editor.create(name,p.offset(-2,-2,-2),p.offset(3,48,3));
        return editor.client.read(room);
    }

    private static List<Edit> place(ZombiesWorkbench editor, List<BlockPos> positions) {
        var result = new ArrayList<Edit>();
        for (int i=0;i<positions.size();i++)
            result.add(editor.place(element(TYPES.get(i%TYPES.size()),"box-"+i,positions.get(i))));
        return result;
    }

    private static void remove(GameTestHelper helper, DeploymentView view) {
        try (var cleanup = new ZombiesWorkbench(helper,ToolSource.KEY)) {
            var empty = cleanup.save(cleanup.client.read(view.room()),view.elements().stream().map(item -> edit(DELETE,item)).toList());
            check(empty.elements().isEmpty(),"owned removal");
        }
    }

    @GameTest(template = "empty", batch = "zombies_deploy", timeoutTicks = 240, required = true)
    public static void synchronizationPlacesAllBoxesAndRollbackRestoresWorld(GameTestHelper helper) throws Exception {
        var level = helper.getLevel();
        var positions = positions(helper,6,7);
        var original = prepare(level,positions);
        try (var editor = new ZombiesWorkbench(helper,ToolSource.MAIN_HAND)) {
            var view = create(editor,positions.get(0));
            var edits = place(editor,positions);
            var file = file(level,view.room());
            var definition = Files.readString(file);
            for (var state : List.of(Blocks.GRASS.defaultBlockState(),boxes().get(2).defaultBlockState())) {
                var p = positions.get(2);
                level.setBlock(p,state,Block.UPDATE_ALL);
                var before = snapshot(level,positions);
                var denied = editor.submit(delta(view,edits));
                check(!denied.success() && Files.readString(file).equals(definition),"unowned non-air cell "+state);
                assertStates(level,before,"atomic rejection restores air, replaceable grass and existing matching blocks");
                level.setBlock(p,Blocks.AIR.defaultBlockState(),Block.UPDATE_ALL);
            }
            var placed = editor.save(view,edits);
            assertBoxes(level,positions.subList(0,6));
            check(level.getBlockState(positions.get(6)).is(boxes().get(0)),"a second wall can coexist");
            remove(helper,placed);
            check(positions.stream().allMatch(level::isEmptyBlock),"all seven return to air");
            try (var stale = new ZombiesWorkbench(helper,ToolSource.KEY)) {
                var repeated = stale.submit(delta(placed,placed.elements().stream().map(e -> edit(DELETE,e)).toList()));
                check(!repeated.success() && positions.stream().allMatch(level::isEmptyBlock),"repeated removal changes nothing");
            }
        } finally { restore(level,original); }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "zombies_deploy", timeoutTicks = 240, required = true)
    public static void missingBoxesAreRepairedWithoutOverwritingMapBlocks(GameTestHelper helper) throws Exception {
        var level = helper.getLevel();
        var positions = positions(helper,6,6);
        var original = prepare(level,positions);
        try (var editor = new ZombiesWorkbench(helper,ToolSource.KEY)) {
            var view = create(editor,positions.get(0));
            var placed = editor.save(view,place(editor,positions));
            for (var pos : positions) level.setBlock(pos,Blocks.AIR.defaultBlockState(),Block.UPDATE_ALL);
            level.setBlock(positions.get(1),Blocks.GRASS.defaultBlockState(),Block.UPDATE_ALL);
            level.setBlock(positions.get(4),Blocks.STONE.defaultBlockState(),Block.UPDATE_ALL);
            var damaged = snapshot(level,positions);
            var repair = placed.elements().stream().map(e -> edit(REPAIR,e)).toList();
            var result = editor.submit(delta(placed,repair));
            check(!result.success(),"stone conflict must stop repairs");
            assertStates(level,damaged,"no partial repair, no overwritten solid or replaceable block");
            level.setBlock(positions.get(4),Blocks.AIR.defaultBlockState(),Block.UPDATE_ALL);
            check(!editor.submit(delta(placed,repair)).success(),"grass is not owned air");
            level.setBlock(positions.get(1),Blocks.AIR.defaultBlockState(),Block.UPDATE_ALL);
            try (var next = new ZombiesWorkbench(helper,ToolSource.KEY)) {
                var repaired = next.save(next.client.read(placed.room()),repair);
                assertBoxes(level,positions);
                remove(helper,repaired);
            }
        } finally { restore(level,original); }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "zombies_deploy", timeoutTicks = 240, required = true)
    public static void conflictingMoveKeepsAllPreviousObjectsAndDestinationBlocks(GameTestHelper helper) throws Exception {
        var level = helper.getLevel();
        var old = positions(helper,6,6);
        var next = positions(helper,27,6);
        var original = prepare(level,old);
        original.putAll(prepare(level,next));
        try (var editor = new ZombiesWorkbench(helper,ToolSource.OFF_HAND)) {
            var view = create(editor,old.get(0));
            var before = editor.save(view,place(editor,old));
            var edits = new ArrayList<Edit>();
            for (var item : before.elements()) {
                var pos = next.get(Integer.parseInt(item.id().substring(4)));
                edits.add(editor.place(item,anchored(anchored(item,"pos",pos),"interactionPos",pos)));
            }
            level.setBlock(next.get(1),Blocks.GRASS.defaultBlockState(),Block.UPDATE_ALL);
            level.setBlock(next.get(5),Blocks.STONE.defaultBlockState(),Block.UPDATE_ALL);
            var states = snapshot(level,old);
            states.putAll(snapshot(level,next));
            var saved = Files.readString(file(level,before.room()));
            check(!editor.submit(delta(before,edits)).success(),"one solid conflict aborts the entire move");
            assertStates(level,states,"every source and destination must retain its state");
            check(Files.readString(file(level,before.room())).equals(saved),"failed move must not publish");
            level.setBlock(next.get(1),Blocks.AIR.defaultBlockState(),Block.UPDATE_ALL);
            level.setBlock(next.get(5),Blocks.AIR.defaultBlockState(),Block.UPDATE_ALL);
            try (var finalEditor = new ZombiesWorkbench(helper,ToolSource.KEY)) {
                var moved = finalEditor.save(finalEditor.client.read(before.room()),edits);
                check(old.stream().allMatch(level::isEmptyBlock),"successful move releases original cells");
                assertBoxes(level,next);
                remove(helper,moved);
            }
        } finally { restore(level,original); }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "zombies_deploy", timeoutTicks = 240, required = true)
    public static void neighborConflictRollsBackEveryAlreadyPlacedBox(GameTestHelper helper) throws Exception {
        var level = helper.getLevel();
        var positions = positions(helper,6,6);
        var original = prepare(level,positions);
        var adjacent = positions.get(2).east();
        original.put(adjacent,level.getBlockState(adjacent));
        try (var editor = new ZombiesWorkbench(helper,ToolSource.MAIN_HAND)) {
            var view = create(editor,positions.get(0));
            var changes = place(editor,positions);
            var file = file(level,view.room());
            var saved = Files.readString(file);
            // The host suppresses neighbor updates. Introduce a live signal after enqueue but before application.
            var op = UUID.randomUUID();
            long seq = editor.client.submit("save",op,com.cdp.codpattern.network.map.DeploymentDeltaWire.encode(delta(view,changes)));
            check(editor.client.receipt(op,seq).error().equals("queued"),"placement queued");
            level.setBlock(adjacent,Blocks.REDSTONE_BLOCK.defaultBlockState(),Block.UPDATE_ALL);
            var before = snapshot(level,positions);
            editor.client.flush();
            var result = editor.client.receipt(op,seq);
            check(!result.success() && level.getBlockState(adjacent).is(Blocks.REDSTONE_BLOCK),"late neighbor conflict "+result);
            check(Files.readString(file).equals(saved),"neighbor rejection preserves map");
            assertStates(level,before,"no prior box may survive an aborted publication");
            level.setBlock(adjacent,Blocks.AIR.defaultBlockState(),Block.UPDATE_ALL);
            var published = editor.save(view,changes);
            assertBoxes(level,positions);
            remove(helper,published);
        } finally { restore(level,original); }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "zombies_deploy", timeoutTicks = 240, required = true)
    public static void draftSaveCreatesDeletesAndRepairsThreeBoxKinds(GameTestHelper helper) throws Exception {
        var level = helper.getLevel();
        var positions = positions(helper,6,3);
        var original = prepare(level,positions);
        try (var editor = new ZombiesWorkbench(helper,ToolSource.MAIN_HAND)) {
            var view = create(editor,positions.get(0));
            var placed = editor.save(view,place(editor,positions));
            assertBoxes(level,positions);
            var objects = map(view.room()).objects();
            check(objects.weaponWalls().size()==1 && objects.ammoBoxes().size()==1 && objects.armorStations().size()==1,
                    "all three native definitions");
            for (var p : positions) level.setBlock(p,Blocks.AIR.defaultBlockState(),Block.UPDATE_ALL);
            editor.submit(delta(placed,List.of()));
            check(positions.stream().allMatch(level::isEmptyBlock),"ordinary save must not recreate missing blocks");
            try (var rival = new ZombiesWorkbench(helper,ToolSource.KEY)) {
                var other = create(rival,positions.get(0));
                check(!rival.submit(delta(other,place(rival,positions))).success(),"absent owned cells cannot be stolen by another map");
                check(positions.stream().allMatch(level::isEmptyBlock),"ownership conflict writes nothing");
            }
            try (var repair = new ZombiesWorkbench(helper,ToolSource.KEY)) {
                var repaired = repair.save(repair.client.read(placed.room()),placed.elements().stream().map(e -> edit(REPAIR,e)).toList());
                assertBoxes(level,positions);
                remove(helper,repaired);
                check(map(view.room()).objects().equals(ZombiesMapObjects.EMPTY) && reload(level,view.room()).equals(ZombiesMapObjects.EMPTY),
                        "deletion removes every native definition");
                check(positions.stream().allMatch(level::isEmptyBlock),"deleted cells return to air");
            }
        } finally { restore(level,original); }
        helper.succeed();
    }

    private static List<Block> boxes() {
        return List.of(CodPatternBlockRegister.ZOMBIES_WEAPON_WALL_BOX.get(),
                CodPatternBlockRegister.ZOMBIES_AMMO_BOX.get(), CodPatternBlockRegister.ZOMBIES_ARMOR_STATION_BOX.get(),
                CodPatternBlockRegister.ZOMBIES_SODA_MACHINE_BOX.get(), CodPatternBlockRegister.ZOMBIES_ULTIMATE_MACHINE_BOX.get(),
                CodPatternBlockRegister.ZOMBIES_MYSTERY_BOX.get());
    }

    private static List<BlockPos> positions(GameTestHelper helper, int firstY, int count) {
        return java.util.stream.IntStream.range(0, count)
                .mapToObj(index -> helper.absolutePos(new BlockPos(0, firstY + index * 3, 0))).toList();
    }

    private static Map<BlockPos, BlockState> prepare(ServerLevel level, List<BlockPos> positions) {
        Map<BlockPos, BlockState> original = new LinkedHashMap<>();
        for (BlockPos pos : positions)
            ZombiesWorkbench.prepareEmpty(level,original,pos,Blocks.DIRT.defaultBlockState());
        return original;
    }

    private static Map<BlockPos, BlockState> snapshot(ServerLevel level, List<BlockPos> positions) {
        Map<BlockPos, BlockState> result = new LinkedHashMap<>();
        positions.forEach(pos -> result.put(pos, level.getBlockState(pos)));
        return result;
    }

    private static void assertBoxes(ServerLevel level, List<BlockPos> positions) {
        for (int index = 0; index < positions.size(); index++) {
            check(level.getBlockState(positions.get(index)).is(boxes().get(index)),
                    "expected " + boxes().get(index) + " at " + positions.get(index));
        }
    }

    private static void assertStates(ServerLevel level, Map<BlockPos, BlockState> expected, String message) {
        expected.forEach((pos, state) -> check(level.getBlockState(pos).equals(state), message + " at " + pos));
    }

    private static void restore(ServerLevel level, Map<BlockPos, BlockState> original) {
        original.forEach((pos, state) -> level.setBlock(pos, state, Block.UPDATE_ALL));
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
