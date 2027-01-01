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
public final class ZombiesBoxFacingPersistenceGameTests {
    private static final List<Direction> DIRECTIONS = List.of(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST);

    private static final List<String> TYPES = List.of("weaponWalls","ammoBoxes","armorStations",
            "sodaMachines","ultimateMachines","mysteryBoxes");

    private ZombiesBoxFacingPersistenceGameTests() {}

    @GameTest(template = "empty", batch = "zombies_deploy", timeoutTicks = 240, required = true)
    public static void capturedFacingSurvivesSaveReloadAndMissingBlockRepair(GameTestHelper helper) throws Exception {
        ServerLevel level = helper.getLevel();
        var positions = positions(helper,24);
        var original = clearTargets(level,positions);
        String name = "facing-" + UUID.randomUUID().toString().substring(0,8);
        try (var editor = new ZombiesWorkbench(helper,ToolSource.OFF_HAND)) {
            var room = editor.create(name,positions.get(0).offset(-2,-2,-2),positions.get(23).offset(2,2,2));
            var initial = editor.client.read(room);
            var edits = new ArrayList<Edit>();
            for (String type : TYPES) for (var look : DIRECTIONS) {
                editor.player.setYRot(look.toYRot());
                var facing = editor.player.getDirection().getOpposite().getName();
                var entry = change(element(type,type+"-"+facing,positions.get(edits.size())),"facing",facing);
                edits.add(editor.place(entry));
            }
            var placed = editor.save(initial,edits);
            assertCapturedFacings(level,positions);
            var saved = map(room).objects();
            var placements = ZombiesPurchasableBlockService.placements(saved);
            check(placements.size()==24 && placements.stream().allMatch(p -> ZombiesPurchasableBlockService.matches(level,p)),
                    "all six boxes in four directions match the startup preflight");
            var codec = ZombiesMapObjects.CODEC.codec();
            var json = codec.encodeStart(JsonOps.INSTANCE,saved).result().orElseThrow();
            check(codec.parse(JsonOps.INSTANCE,json).result().orElseThrow().equals(saved)
                    && reload(level,room).equals(saved),"native and disk reload retain all directions");
            for (var pos : positions) level.setBlock(pos,Blocks.AIR.defaultBlockState(),Block.UPDATE_ALL);
            check(placements.stream().noneMatch(p -> ZombiesPurchasableBlockService.matches(level,p)),
                    "preflight detects missing blocks without recreating them");
            var repaired = editor.save(placed,placed.elements().stream().map(e -> edit(REPAIR,e)).toList());
            assertCapturedFacings(level,positions);
            check(repaired.elements().equals(placed.elements()) && reload(level,room).equals(saved),"repair retains definitions");
            try (var cleanup = new ZombiesWorkbench(helper,ToolSource.KEY)) {
                cleanup.save(cleanup.client.read(room),TYPES.stream().map(type -> clear(type,4)).toList());
                check(positions.stream().allMatch(level::isEmptyBlock),"all 24 removed by the transaction");
            }
        } finally {
            restore(level,original);
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "zombies_deploy", timeoutTicks = 240, required = true)
    public static void facingOnlyUpdatesAtExistingPositionsCanBeRolledBack(GameTestHelper helper) throws Exception {
        var level = helper.getLevel();
        var positions = positions(helper,6);
        var original = clearTargets(level,positions);
        String name = "rotate-" + UUID.randomUUID().toString().substring(0,8);
        try (var owner = new ZombiesWorkbench(helper,ToolSource.MAIN_HAND)) {
            var room = owner.create(name,positions.get(0).offset(-2,-2,-2),positions.get(5).offset(2,4,2));
            var initial = owner.client.read(room);
            var edits = new ArrayList<Edit>();
            for (String kind : TYPES)
                edits.add(owner.place(change(element(kind,kind,positions.get(edits.size())),"facing","south")));
            var before = owner.save(initial,edits);
            for (var direction : DIRECTIONS) try (var editor = new ZombiesWorkbench(helper,ToolSource.KEY)) {
                var current = editor.client.read(room);
                var rotated = editor.save(current,current.elements().stream().map(e ->
                        edit(EDIT,change(e,"facing",direction.getName()))).toList());
                for (int i=0;i<positions.size();i++) assertFacing(level,positions.get(i),boxes().get(i),direction);
                var reverted = editor.save(rotated,before.elements().stream().map(e -> edit(EDIT,e)).toList());
                for (int i=0;i<positions.size();i++) assertFacing(level,positions.get(i),boxes().get(i),Direction.SOUTH);
                check(reverted.elements().equals(before.elements()) && reload(level,room).equals(map(room).objects()),
                        "inverse restores both state and disk data");
            }
            try (var cleanup = new ZombiesWorkbench(helper,ToolSource.KEY)) {
                cleanup.save(cleanup.client.read(room),TYPES.stream().map(type -> clear(type,1)).toList());
            }
        } finally {
            restore(level,original);
        }
        helper.succeed();
    }

    private static void assertCapturedFacings(ServerLevel level, List<BlockPos> positions) {
        for (int typeIndex = 0; typeIndex < boxes().size(); typeIndex++) {
            for (int directionIndex = 0; directionIndex < DIRECTIONS.size(); directionIndex++) {
                assertFacing(level, positions.get(typeIndex * 4 + directionIndex), boxes().get(typeIndex),
                        DIRECTIONS.get(directionIndex).getOpposite());
            }
        }
    }

    private static void assertFacing(ServerLevel level, BlockPos pos, Block expected, Direction facing) {
        BlockState actual = level.getBlockState(pos);
        check(actual.is(expected) && actual.getValue(ZombiesBoxInteractionBlock.FACING) == facing,
                "expected " + expected + " facing " + facing + " at " + pos + ", got " + actual);
    }

    private static List<Block> boxes() {
        return List.of(CodPatternBlockRegister.ZOMBIES_WEAPON_WALL_BOX.get(),
                CodPatternBlockRegister.ZOMBIES_AMMO_BOX.get(), CodPatternBlockRegister.ZOMBIES_ARMOR_STATION_BOX.get(),
                CodPatternBlockRegister.ZOMBIES_SODA_MACHINE_BOX.get(), CodPatternBlockRegister.ZOMBIES_ULTIMATE_MACHINE_BOX.get(),
                CodPatternBlockRegister.ZOMBIES_MYSTERY_BOX.get());
    }

    private static List<BlockPos> positions(GameTestHelper helper, int count) {
        return java.util.stream.IntStream.range(0, count)
                .mapToObj(index -> helper.absolutePos(new BlockPos(0, 6 + index * 3, 0))).toList();
    }

    private static Map<BlockPos, BlockState> clearTargets(ServerLevel level, List<BlockPos> positions) {
        Map<BlockPos, BlockState> original = new LinkedHashMap<>();
        for (BlockPos pos : positions)
            ZombiesWorkbench.prepareEmpty(level,original,pos,Blocks.STONE.defaultBlockState());
        return original;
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
