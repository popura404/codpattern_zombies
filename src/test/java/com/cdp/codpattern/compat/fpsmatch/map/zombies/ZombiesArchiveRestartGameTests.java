package com.cdp.codpattern.compat.fpsmatch.map.zombies;

import com.cdp.codpattern.app.match.deployment.DeploymentPicking;
import com.cdp.codpattern.app.match.deployment.api.DeploymentDescriptor.Action;
import com.cdp.codpattern.app.zombies.map.ZombiesMapObjects;
import com.cdp.codpattern.app.zombies.map.object.ZombiesInitialSpawnData;
import com.cdp.codpattern.app.zombies.map.object.ZombiesWeaponWallData;
import com.cdp.codpattern.app.zombies.map.object.ZombiesZombieSpawnData;
import com.phasetranscrystal.fpsmatch.core.data.AreaData;
import com.cdp.codpattern.app.match.deployment.ToolSource;
import com.cdp.codpattern.app.match.management.EndTeleportService;
import com.cdp.codpattern.app.match.management.MapManagementService;
import com.cdp.codpattern.app.match.management.MapMutationService;
import com.cdp.codpattern.app.match.model.RoomId;
import com.cdp.codpattern.app.match.runtime.termination.RoomTerminationService;
import com.cdp.codpattern.app.match.service.ModeRoomInteractionService;
import com.cdp.codpattern.app.zombies.model.ZombiesGamePhase;
import com.cdp.codpattern.app.zombies.service.ZombiesPurchasableBlockService;
import com.phasetranscrystal.fpsmatch.core.data.SpawnPointData;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import static com.cdp.codpattern.compat.fpsmatch.map.zombies.ZombiesWorkbench.*;

/**
 * Keep both archives in the same disposable world across two real server restarts.
 * Stage ordinary fixtures first. A deliberately unresolved COMMITTED deletion disables CREATE
 * for the entire mode, so no new map may be requested once the interruption has been injected.
 */
@GameTestHolder("codpattern_zombie_archive")
@PrefixGameTestTemplate(false)
public final class ZombiesArchiveRestartGameTests {
    @GameTest(template = "empty", batch = "zombies_archive_restart", setupTicks = 20, timeoutTicks = 400)
    public static void verifyArchivedWorld(GameTestHelper helper) throws Exception {
        var stage = System.getProperty("codpattern.zombies.archiveStage");
        helper.assertTrue("stage".equals(stage) || "resume".equals(stage),"archive stage must be explicit");
        if ("stage".equals(stage)) {
            var core = com.phasetranscrystal.fpsmatch.core.FPSMCore.getInstance();
            helper.assertTrue(core.getMapByTypeWithName("zombies","cold-replaced").isPresent()
                            && core.getMapByTypeWithName("zombies","remote-start").isPresent(),
                    "stage both independent maps before committing the interrupted deletions");
        }
        ZombiesDeploymentGameTests.managedFacilityArchiveRecovery(helper);
    }
    @GameTest(template = "empty", batch = "zombies_archive_restart", timeoutTicks = 500)
    public static void coldRemoteMapStartsWithoutEditorChunkLoads(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var server = level.getServer();
        var start = new BlockPos(2340,134,2468);
        var facility = start.east(48);
        var end = start.east(5);
        String name = "remote-start";
        var room = RoomId.of("zombies",name);
        try (var editor = new ZombiesWorkbench(h,ToolSource.KEY)) {
            if ("stage".equals(System.getProperty("codpattern.zombies.archiveStage"))) {
                var source = new ZombiesMap(level,name,new AreaData(start.offset(-4,-3,-4),facility.offset(4,8,4)));
                var dim = level.dimension();
                source.applyObjects(new ZombiesMapObjects(
                        List.of(new ZombiesInitialSpawnData(dim,start,0,0)),
                        List.of(new ZombiesZombieSpawnData("enemy",0,1,dim,start.south(3),0,0)),
                        List.of(),List.of(new ZombiesWeaponWallData("wall",dim,facility,Optional.empty())),
                        List.of(),List.of(),Optional.empty(),List.of(),List.of(),List.of(),List.of()));
                EndTeleportService.registerAndSaveNew(server,source);
                ZombiesUnifiedDeploymentGameTests.installShopRules(server,name);
                ZombiesUnifiedDeploymentGameTests.installWave(server,name);
                for (var p : List.of(start,start.south(3),end,facility)) {
                    // Persist the fixture floor so cold boots see the same standing targets.
                    level.setBlockAndUpdate(p.below(),Blocks.STONE.defaultBlockState());
                    level.setBlockAndUpdate(p,Blocks.AIR.defaultBlockState());
                    level.setBlockAndUpdate(p.above(),Blocks.AIR.defaultBlockState());
                    h.assertTrue(DeploymentPicking.standing(level,p,null).isEmpty(),"unsafe fixture "+p);
                }
                var open = editor.client.read(room);
                var wall = open.elements().stream().filter(e -> e.id().equals("wall")).findFirst().orElseThrow();
                var saved = editor.save(open,List.of(edit(Action.REPAIR,wall)));
                var point = new SpawnPointData(level.dimension(),end,0,0);
                var result = EndTeleportService.save(editor.player,room,saved.revision(),point);
                h.assertTrue(result.code().equals("saved"),"remote endpoint "+result);
                System.out.println("PASS ZOMBIES_REMOTE_STAGED "+room+" "+start+" "+facility);
            } else {
                h.assertTrue(unloaded(level,start) && unloaded(level,facility),"remote targets must begin unloaded");
                h.assertTrue(MapManagementService.detail(server,room).isPresent(),"remote management detail");
                var current = editor.client.read(room);
                h.assertTrue(current.elements().size()==3 && unloaded(level,start) && unloaded(level,facility),
                        "summary and editor OPEN must leave remote chunks unloaded");
                var runtime = map(room);
                var messages = new ArrayList<String>();
                var player = actor(h,()->false,messages);
                try {
                    var admission = ModeRoomInteractionService.joinRoom(player,room.encode(),"");
                    h.assertTrue(admission.success() && unloaded(level,start) && unloaded(level,facility),
                            "admission should leave targets unloaded until START "+admission);
                    runtime.startGame();
                    h.assertTrue(runtime.isStart && runtime.currentPhase()==ZombiesGamePhase.OPENING_COUNTDOWN
                                    && player.blockPosition().equals(start) && !unloaded(level,start)
                                    && ZombiesPurchasableBlockService.placements(runtime.objects()).stream()
                                    .allMatch(p -> ZombiesPurchasableBlockService.matches(level,p)),
                            "START must resolve existing distant spawns and facilities "+runtime.currentPhase()+" "+messages);
                    var termination = RoomTerminationService.get(server);
                    var ended = MapManagementService.forceEnd(server.createCommandSourceStack(),room,termination.generation(room));
                    h.assertTrue(ended.outcome()==com.cdp.codpattern.app.match.runtime.termination.ForceEndCoordinator.Outcome.COMPLETED
                                    && player.blockPosition().equals(end) && ModeRoomInteractionService.leaveRoom(player).success(),
                            "end and leave the remote room "+ended);
                } finally { leave(player); }
                System.out.println("PASS ZOMBIES_REMOTE_START summary=unloaded open=unloaded START=loaded "+room);
            }
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "zombies_archive_restart", timeoutTicks = 400)
    public static void sameImageRevocationSurvivesColdBoot(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var pos = new BlockPos(11,-35,14);
        var room = RoomId.of("zombies","cold-replaced");
        if ("stage".equals(System.getProperty("codpattern.zombies.archiveStage"))) {
            try (var editor = new ZombiesWorkbench(h,ToolSource.KEY)) {
                editor.create(room.mapName(),pos.offset(-2,-2,-2),pos.offset(3,3,3));
                editor.prepareEmpty(pos);
                var initial = editor.client.read(room);
                editor.save(initial,List.of(editor.place(change(element("weaponWalls","cold-wall",pos),"facing","west"))));
            }
            var original = level.getBlockState(pos);
            h.assertTrue(!original.isAir() && level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState())
                    && level.setBlockAndUpdate(pos,original),"replace registered block with the same state");
        }
        try (var incoming = new ZombiesWorkbench(h,ToolSource.OFF_HAND)) {
            var live = map(room);
            var path = file(level,room);
            var document = java.nio.file.Files.readString(path);
            var state = level.getBlockState(pos);
            var view = incoming.client.read(room);
            h.assertTrue(view.elements().size()==1 && view.elements().get(0).id().equals("cold-wall")
                    && ZombiesPurchasableBlockService.matches(level,ZombiesPurchasableBlockService.placements(live.objects()).get(0)),
                    "same image must survive cold boot");
            var denied = incoming.submit(delta(view,List.of(edit(Action.DELETE,view.elements().get(0)))));
            var admin = MapMutationService.delete(level.getServer(),room,view.revision());
            h.assertTrue(denied.error().equals("unowned") && admin.outcome()!=MapMutationService.Outcome.DELETED
                            && map(room)==live && level.getBlockState(pos).equals(state)
                            && java.nio.file.Files.readString(path).equals(document),
                    "cold boot must not claim a matching replacement "+denied+" "+admin);
            System.out.println("PASS ZOMBIES_COLD_REPLACEMENT "+System.getProperty("codpattern.zombies.archiveStage")
                    +" state="+state+" denied="+denied.error()+" management="+admin.outcome());
        }
        h.succeed();
    }

    private static boolean unloaded(ServerLevel level, BlockPos pos) {
        return level.getChunkSource().getChunkNow(pos.getX() >> 4,pos.getZ() >> 4)==null;
    }
}
