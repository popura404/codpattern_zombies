package com.cdp.codpattern.compat.fpsmatch.map.zombies;

import com.cdp.codpattern.app.match.management.MapManagementService;
import com.cdp.codpattern.app.match.management.MapMutationService;
import com.cdp.codpattern.app.match.persistence.ModeMapPersistenceRegistry;
import com.cdp.codpattern.app.match.runtime.termination.RoomTerminationService;
import com.cdp.codpattern.app.match.service.ModeRoomInteractionService;
import com.cdp.codpattern.app.zombies.model.ZombiesGamePhase;
import com.phasetranscrystal.fpsmatch.core.FPSMCore;
import com.phasetranscrystal.fpsmatch.core.data.AreaData;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.util.List;
import java.util.UUID;

@GameTestHolder("codpattern_termination")
@PrefixGameTestTemplate(false)
public final class ZombiesWaitingLeaseGameTests {
    private ZombiesWaitingLeaseGameTests() {}

    @GameTest(template = "empty", batch = "zombies_waiting", timeoutTicks = 200)
    public static void waitingExitReleasesOnlyTheFinalMembersLease(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer();
        var termination = RoomTerminationService.get(server);
        var core = FPSMCore.getInstance();
        var map = new ZombiesMap(helper.getLevel(), "leave-" + UUID.randomUUID().toString().substring(0, 8),
                new AreaData(helper.absolutePos(BlockPos.ZERO), helper.absolutePos(new BlockPos(8, 8, 8))));
        var room = map.roomId();
        core.registerMap(map.getGameType(), map);
        var first = ZombiesTestPlayers.player(helper);
        var last = ZombiesTestPlayers.player(helper);
        try {
            ModeMapPersistenceRegistry.find("zombies").orElseThrow().save(map, core.getFPSMDataManager());
            ZombiesTestPlayers.online(first, true);
            ZombiesTestPlayers.online(last, true);
            UUID prior = null;
            for (var phase : List.of(ZombiesGamePhase.WAITING, ZombiesGamePhase.START_VOTE)) {
                for (var player : List.of(first, last)) {
                    var join = ModeRoomInteractionService.joinRoom(player, room.encode(), "");
                    helper.assertTrue(join.success(), "waiting admission failed: " + join);
                }
                var generation = termination.generation(room);
                helper.assertTrue(!generation.equals(prior), "a reopened waiting room must have a new generation");
                prior = generation;
                map.runtimeState().transitionTo(phase);
                helper.assertTrue(ModeRoomInteractionService.leaveRoom(first).success(), "first departure");
                helper.assertTrue(termination.hasLease(room) && termination.valid(room, generation)
                                && map.hasSurvivor(last.getUUID()), "remaining member must retain the room");
                var busy = MapMutationService.delete(server, room, MapManagementService.revision(server, room));
                helper.assertTrue(busy.outcome() == MapMutationService.Outcome.IN_USE, "occupied map: " + busy);
                helper.assertTrue(ModeRoomInteractionService.leaveRoom(last).success(), "last departure");
                helper.assertTrue(!termination.hasLease(room) && !termination.valid(room, generation)
                                && !termination.blocked(room), "last departure must finish " + phase);
                var detail = MapManagementService.detail(server, room).orElseThrow();
                helper.assertTrue(detail.summary().status().equals("idle") && detail.summary().canDelete(),
                        "map must be immediately editable: " + detail.summary());
            }
            var deleted = MapMutationService.delete(server, room, MapManagementService.revision(server, room));
            helper.assertTrue(deleted.outcome() == MapMutationService.Outcome.DELETED,
                    "normal departure must permit immediate archival: " + deleted);
            helper.succeed();
        } finally {
            ZombiesTestPlayers.online(first, false);
            ZombiesTestPlayers.online(last, false);
            if (core.isRegistered(map)) {
                core.unregisterMap(map);
                map.getMapTeams().retireCreatedScoreboardTeams();
            }
        }
    }
}
