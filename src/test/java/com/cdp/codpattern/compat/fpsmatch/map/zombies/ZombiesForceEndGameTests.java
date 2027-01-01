package com.cdp.codpattern.compat.fpsmatch.map.zombies;

import com.cdp.codpattern.app.match.runtime.termination.ForceEndCoordinator;
import com.cdp.codpattern.app.match.management.EndTeleportService;
import com.cdp.codpattern.app.match.management.MapManagementService;
import com.cdp.codpattern.app.match.management.MapMutationService;
import com.cdp.codpattern.app.match.model.RoomId;
import com.cdp.codpattern.app.match.persistence.ModeMapPersistenceRegistry;
import com.cdp.codpattern.config.storage.ServerMapStorage;
import com.cdp.codpattern.config.zombies.ZombiesConfigPaths;
import com.cdp.codpattern.config.zombies.ZombiesRoomConfig;
import com.phasetranscrystal.fpsmatch.core.data.SpawnPointData;
import net.minecraft.world.level.Level;
import java.nio.file.Files;
import com.cdp.codpattern.app.match.runtime.termination.RoomTerminationService;
import com.cdp.codpattern.app.zombies.map.object.ZombiesBarrierData;
import com.cdp.codpattern.app.zombies.model.ZombiesGamePhase;
import com.cdp.codpattern.app.zombies.service.ZombiesBarrierBlockRuntimeService;
import com.phasetranscrystal.fpsmatch.core.FPSMCore;
import com.phasetranscrystal.fpsmatch.core.data.AreaData;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.block.Blocks;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import java.util.List;
import java.util.UUID;

@GameTestHolder("codpattern_termination")
@PrefixGameTestTemplate(false)
public final class ZombiesForceEndGameTests {
    private ZombiesForceEndGameTests() { }

    @GameTest(template = "empty", batch = "zombies_termination", timeoutTicks = 200)
    public static void allRoomPhasesCanBeForceEnded(GameTestHelper helper) {
        var level = helper.getLevel();
        var service = RoomTerminationService.get(level.getServer());
        for (var phase : ZombiesGamePhase.values()) {
            var map = new ZombiesMap(level, "force-"+phase.key()+"-"+UUID.randomUUID().toString().substring(0,8),
                    new AreaData(BlockPos.ZERO,new BlockPos(8,8,8)));
            FPSMCore.getInstance().registerMap(map.getGameType(), map);
            var room = map.roomId();
            try {
                service.begin(room,List.of(),null);
                if (phase == ZombiesGamePhase.FAILED) {
                    map.lifecycleRuntime().fail(com.cdp.codpattern.app.zombies.service.ZombiesErrorCode.PLAYER_DEAD);
                } else {
                    map.runtimeState().transitionTo(phase);
                }
                map.isStart = phase.isRoundRunning();
                var mob = EntityType.ZOMBIE.create(level);
                mob.moveTo(helper.absolutePos(BlockPos.ZERO).getCenter());
                com.cdp.codpattern.app.match.runtime.ModeEntityOwnershipRegistry.instance().register(room,mob);
                level.addFreshEntity(mob);
                var generation=service.generation(room);
                var result=MapManagementService.forceEnd(level.getServer().createCommandSourceStack(),room,generation);
                helper.assertTrue(result.outcome()==ForceEndCoordinator.Outcome.COMPLETED, phase+" failed: "+result.failures());
                var ending = service.terminationContext(room).orElseThrow();
                helper.assertTrue((phase == ZombiesGamePhase.FAILED ? "FAILED" : "ADMIN_FORCE_END").equals(ending.reason()),
                        phase + " must retain the original result or administrator cause");
                helper.assertTrue("ADMIN_FORCE_END".equals(ending.cleanupReason()), phase + " must record cancellation");
                helper.assertTrue(map.runtimeState().phase()==ZombiesGamePhase.WAITING && !map.isStart, phase+" must reset mode state");
                helper.assertTrue(mob.isRemoved() && !service.hasLease(room), phase+" must reclaim entities and occupancy");
                var duplicate=service.forceEnd(level.getServer().createCommandSourceStack(),room,generation);
                helper.assertTrue(result.operationId().equals(duplicate.operationId()), "duplicate must preserve operation identity");
                service.begin(room,List.of(),null);
                helper.assertTrue(!generation.equals(service.generation(room)), "clean room must allow another generation");
                service.forceEnd(level.getServer().createCommandSourceStack(),room,service.generation(room));
            } finally { FPSMCore.getInstance().unregisterMap(map); }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "zombies_management", timeoutTicks = 200)
    public static void deploymentCreatesZombiesWhileBuiltinToolRejectsThem(GameTestHelper helper) {
        var core = FPSMCore.getInstance();
        var server = helper.getLevel().getServer();
        var player = new net.minecraftforge.common.util.FakePlayer(helper.getLevel(),
                new com.mojang.authlib.GameProfile(UUID.randomUUID(), "zombie-tool-test")) {
            @Override public boolean hasPermissions(int permission) { return permission <= 2; }
        };
        String name = "deploy-scope-" + UUID.randomUUID().toString().substring(0, 8);
        var stack = new net.minecraft.world.item.ItemStack(com.phasetranscrystal.fpsmatch.common.item.FPSMItemRegister.MAP_CREATOR_TOOL.get());
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, stack);
        com.phasetranscrystal.fpsmatch.common.item.MapCreatorTool.setDraftMapName(stack, "preserve");
        var original = stack.getTag().copy();
        helper.assertTrue(core.checkGameType("zombies"), "fixture must have a registered Zombies factory");
        helper.assertTrue(com.phasetranscrystal.fpsmatch.common.item.MapCreatorToolModes.availableTypes()
                .equals(List.of("teamdeathmatch", "frontline")), "addon registration does not expand built-in creation choices");
        for (var action : com.phasetranscrystal.fpsmatch.common.packet.MapCreatorToolActionC2SPacket.Action.values()) {
            new com.phasetranscrystal.fpsmatch.common.packet.MapCreatorToolActionC2SPacket(action, "zombies", name,
                    BlockPos.ZERO, new BlockPos(8, 8, 8)).process(player);
            helper.assertTrue(original.equals(stack.getTag()), "rejected addon request preserves the old draft");
        }
        var folder = ServerMapStorage.get(server).paths().map("zombies", name);
        helper.assertTrue(core.getMapByTypeWithName("zombies", name).isEmpty() && !Files.exists(folder),
                "built-in tool cannot create an addon map or its directory");
        try (var editor = new ZombiesWorkbench(helper, com.cdp.codpattern.app.match.deployment.ToolSource.KEY)) {
            var a = helper.absolutePos(new BlockPos(0, 4, 0));
            var b = a.offset(3, 3, 3);
            var stale = editor.request(name, a, b);
            editor.level.setBlockAndUpdate(a, Blocks.AIR.defaultBlockState());
            var failed = editor.send("create", UUID.randomUUID(),
                    com.cdp.codpattern.network.map.DeploymentCommands.create(stale));
            helper.assertTrue(!failed.success() && !Files.exists(folder)
                    && core.getMapByTypeWithName("zombies", name).isEmpty(),
                    "changed corner must leave no registration or files " + failed);
            editor.create(name, a, b);
            helper.assertTrue(core.getMapByTypeWithName("zombies", name).isPresent() && Files.isDirectory(folder),
                    "deployment persists the addon map");
            helper.assertTrue(MapManagementService.modes(server).stream().map(row -> row.id()).toList()
                    .containsAll(List.of("teamdeathmatch", "frontline", "zombies")), "management still discovers all three modes");
            helper.assertTrue(MapManagementService.list(server).stream().anyMatch(row -> row.roomId().equals(RoomId.of("zombies", name))),
                    "management discovers maps created through the unified workbench");
            helper.succeed();
        } finally {
            core.getMapByTypeWithName("zombies", name).ifPresent(map -> {
                core.unregisterMap(map);
                map.getMapTeams().retireCreatedScoreboardTeams();
            });
        }
    }

    @GameTest(template = "empty", batch = "zombies_management", timeoutTicks = 200)
    public static void managementRenameLoadsPreservedRules(GameTestHelper helper) throws Exception {
        var server = helper.getLevel().getServer();
        String name = "manage-z-" + UUID.randomUUID().toString().substring(0, 8);
        RoomId original = RoomId.of("zombies", name);
        RoomId target = RoomId.of("zombies", name + "-renamed");
        var rules = ZombiesRoomConfig.defaults();
        rules.getRoom().setStartVoteRequiredPercent(73);
        var roomFile = ZombiesConfigPaths.zombiesMapRoom(server, name);
        Files.createDirectories(roomFile.getParent());
        Files.writeString(roomFile, new com.google.gson.Gson().toJson(rules));
        var map = new ZombiesMap(helper.getLevel(), name, new AreaData(BlockPos.ZERO, new BlockPos(8, 8, 8)));
        var endpoint = new SpawnPointData(Level.NETHER, new BlockPos(8, 72, -4), 60F, 7F);
        map.setMatchEndTeleportPoint(endpoint);
        var core = FPSMCore.getInstance();
        core.registerMap("zombies", map);
        var provider = ModeMapPersistenceRegistry.find("zombies").orElseThrow();
        provider.save(map, core.getFPSMDataManager());
        try {
            helper.assertTrue(MapManagementService.list(server).stream().anyMatch(row -> row.roomId().equals(original)),
                    "installed addon map is discovered through its runtime provider");
            var detail = MapManagementService.detail(server, original).orElseThrow();
            helper.assertTrue(detail.endPointSupported() && detail.endPoint().orElseThrow().equals(endpoint),
                    "Zombies exposes configured end point through the shared detail contract");
            var renamed = MapMutationService.rename(server, original, detail.revision(), target.mapName());
            helper.assertTrue(renamed.outcome() == MapMutationService.Outcome.RENAMED, "Zombies rename succeeds: " + renamed);
            var replacement = (ZombiesMap) core.getMapByTypeWithName("zombies", target.mapName()).orElseThrow();
            helper.assertTrue(replacement.serverConfig().getRoom().getRoom().getStartVoteRequiredPercent() == 73,
                    "replacement constructor loads non-default rules at the final destination");
            helper.assertTrue(replacement.matchEndTeleportPoint().orElseThrow().equals(endpoint),
                    "Zombies definition preserves configured end point");
            var deleted = MapMutationService.delete(server, target, MapManagementService.revision(server, target));
            helper.assertTrue(deleted.outcome() == MapMutationService.Outcome.DELETED, "Zombies deletion succeeds: " + deleted);
            helper.assertTrue(!Files.exists(ServerMapStorage.get(server).paths().map("zombies", target.mapName())),
                    "Zombies deletion archives its full definition and rules directory");
            helper.succeed();
        } finally {
            core.getMapByTypeWithName("zombies", target.mapName()).ifPresent(value -> {
                core.unregisterMap(value);
                value.getMapTeams().retireCreatedScoreboardTeams();
            });
            core.unregisterMap(map);
            map.getMapTeams().retireCreatedScoreboardTeams();
        }
    }

    @GameTest(template = "empty", batch = "zombies_barrier_recovery", timeoutTicks = 100)
    public static void barrierFailureRetainsDurableFootprint(GameTestHelper helper) {
        var level=helper.getLevel();
        var room=com.cdp.codpattern.app.match.model.RoomId.of("zombies","barrier-recovery-"+UUID.randomUUID());
        var pos=helper.absolutePos(new BlockPos(0,2,0));
        level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(pos.above(),Blocks.AIR.defaultBlockState());
        var barrier=new ZombiesBarrierData("recovery-wall",1,0,true,level.dimension(),pos,pos.above(),pos);
        var original=ZombiesBarrierBlockRuntimeService.instance();
        original.placeActiveBarriers(room,List.of(barrier),ignored->false,dimension->level);
        try {
            try {
                original.clearRoom(room,dimension->null);
                throw new AssertionError("Missing dimension cannot confirm barrier deletion");
            } catch (IllegalStateException expected) { }
            helper.assertTrue(original.cellAt(room,level,pos).isPresent(),"failed cleanup must retain the cell");
            var restored=new ZombiesBarrierBlockRuntimeService();
            restored.clearRoom(room,dimension->level);
            helper.assertTrue(level.getBlockState(pos).isAir() && level.getBlockState(pos.above()).isAir(),
                    "a recreated service must recover the saved footprint and delete the barrier");
            helper.assertTrue(restored.cellAt(room,level,pos).isEmpty(),"only confirmed removal clears tracking");
            helper.succeed();
        } finally { original.clearRoom(room,dimension->level); }
    }
    @GameTest(template = "empty", batch = "zombies_barrier_ownership", timeoutTicks = 200)
    public static void residueScanAndPlacementLeaveUnownedBarrierIntact(GameTestHelper helper) {
        var level = helper.getLevel();
        var room = com.cdp.codpattern.app.match.model.RoomId.of("zombies","unowned-"+UUID.randomUUID());
        var pos = helper.absolutePos(new BlockPos(0,4,0));
        var block = com.cdp.codpattern.common.block.CodPatternBlockRegister.ZOMBIES_PLAYER_BARRIER.get();
        var barrier = new ZombiesBarrierData("unowned",1,0,true,level.dimension(),pos,pos.above(),pos);
        var service = ZombiesBarrierBlockRuntimeService.instance();
        level.setBlockAndUpdate(pos,block.defaultBlockState());
        level.setBlockAndUpdate(pos.above(),Blocks.AIR.defaultBlockState());
        try {
            var result = service.scanAndClearRoomResidue(room,List.of(barrier),dim->level);
            helper.assertTrue(result.removedCells()==0 && level.getBlockState(pos).is(block)
                    && !service.hasPendingRoom(room),"geometry alone cannot authorize unowned barrier removal");
            var placed = service.placeActiveBarriers(room,List.of(barrier),ignored->false,dim->level);
            helper.assertTrue(placed.skippedNonAirCells()==1 && placed.placedCells()==1
                    && service.cellAt(room,level,pos).isEmpty() && service.cellAt(room,level,pos.above()).isPresent(),
                    "unowned barrier must not be claimed by placement "+placed);
            service.clearRoom(room,dim->level);
            helper.assertTrue(level.getBlockState(pos).is(block) && level.isEmptyBlock(pos.above())
                    && !service.hasPendingRoom(room),"cleanup must remove only the owned cell");
        } finally {
            service.clearRoom(room,dim->level);
            level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());
        }
        helper.succeed();
    }
    @GameTest(template = "empty", batch = "zombies_barrier_disk", timeoutTicks = 300)
    public static void persistedBarrierMustBeGoneBeforeLedgerRelease(GameTestHelper h) {
        var level = h.getLevel();
        var room = com.cdp.codpattern.app.match.model.RoomId.of("zombies","durable-"+UUID.randomUUID());
        var pos = h.absolutePos(new BlockPos(0,4,0));
        var block = com.cdp.codpattern.common.block.CodPatternBlockRegister.ZOMBIES_PLAYER_BARRIER.get();
        level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(pos.above(),Blocks.AIR.defaultBlockState());
        var wall = new ZombiesBarrierData("on-disk",1,0,true,level.dimension(),pos,pos.above(),pos);
        var service = ZombiesBarrierBlockRuntimeService.instance();
        var plan = service.placeActiveBarriers(room,List.of(wall),ignored->false,dim->level);
        h.assertTrue(plan.placedCells()==2 && service.hasPendingRoom(room),"expected owned wall");
        level.getChunkSource().save(true);
        h.assertTrue(stored(level,pos).is(block) && stored(level,pos.above()).is(block),"wall must be on disk before cleanup");
        service.clearRoom(room,dim->level);
        h.assertTrue(!service.hasPendingRoom(room) && !new ZombiesBarrierBlockRuntimeService().hasPendingRoom(room)
                && level.isEmptyBlock(pos) && level.isEmptyBlock(pos.above())
                && stored(level,pos).isAir() && stored(level,pos.above()).isAir(),
                "ledger released while persisted barrier remains at "+pos+" "+stored(level,pos));
        System.out.println("PASS ZOMBIES_BARRIER_DURABLE before=barrier release=air "+room);
        h.succeed();
    }

    @GameTest(template = "empty", batch = "zombies_barrier_retry", timeoutTicks = 300)
    public static void delayedBarrierSaveKeepsLedgerUntilRetry(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var server = level.getServer();
        var pos = h.absolutePos(new BlockPos(0,4,0));
        var source = new ZombiesMap(level,"retry-"+UUID.randomUUID().toString().substring(0,8),
                new AreaData(pos.offset(-2,-2,-2),pos.offset(3,4,3)));
        var room = source.roomId();
        EndTeleportService.registerAndSaveNew(server,source);
        var sourceFile = ZombiesWorkbench.file(level,room);
        var document = Files.readString(sourceFile);
        var revision = MapManagementService.revision(server,room);
        var block = com.cdp.codpattern.common.block.CodPatternBlockRegister.ZOMBIES_PLAYER_BARRIER.get();
        level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(pos.above(),Blocks.AIR.defaultBlockState());
        var wall = new ZombiesBarrierData("retry",1,0,true,level.dimension(),pos,pos.above(),pos);
        var service = ZombiesBarrierBlockRuntimeService.instance();
        var plan = service.placeActiveBarriers(room,List.of(wall),ignored->false,dim->level);
        h.assertTrue(plan.placedCells()==2 && service.hasPendingRoom(room) && service.isActiveCell(level,pos)
                        && service.isActiveCell(level,pos.above()),"expected a tracked temporary wall");
        level.getChunkSource().save(true);
        h.assertTrue(stored(level,pos).is(block) && stored(level,pos.above()).is(block),"persist both markers");
        var chunk = level.getChunkAt(pos);
        level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(pos.above(),Blocks.STONE.defaultBlockState());
        // Model a delayed chunk write after the in-memory removal. A foreign replacement is not ours to change.
        chunk.setUnsaved(false);
        try {
            boolean refused = false;
            try { service.clearGroup(room,1,dim->level); }
            catch (IllegalStateException pending) { refused = true; }
            h.assertTrue(refused && service.hasPendingRoom(room)
                            && service.cellAt(room,level,pos).isPresent() && service.cellAt(room,level,pos.above()).isPresent()
                            && new ZombiesBarrierBlockRuntimeService().hasPendingRoom(room)
                            && stored(level,pos).is(block) && stored(level,pos.above()).is(block)
                            && level.isEmptyBlock(pos) && level.getBlockState(pos.above()).is(Blocks.STONE)
                            && !service.isActiveCell(level,pos) && !service.isActiveCell(level,pos.above())
                            && chunk.isUnsaved(),"retain both pending cells for retry without treating air or stone as a live wall");
            try (var editor = new ZombiesWorkbench(h,com.cdp.codpattern.app.match.deployment.ToolSource.KEY)) {
                var blocked = editor.client.read(room);
                var rename = MapMutationService.rename(server,room,revision,room.mapName()+"-moved");
                var delete = MapMutationService.delete(server,room,revision);
                h.assertTrue(blocked.blocked().equals("recovery_pending")
                                && rename.outcome()==MapMutationService.Outcome.IN_USE && delete.outcome()==MapMutationService.Outcome.IN_USE
                                && Files.readString(sourceFile).equals(document) && ZombiesWorkbench.map(room)==source,
                        "pending removal must guard edits, rename and delete "+blocked.blocked()+" "+rename+" "+delete);
            }
            service.clearObject(room,"retry",dim->level);
            h.assertTrue(!service.hasPendingRoom(room) && !new ZombiesBarrierBlockRuntimeService().hasPendingRoom(room)
                            && stored(level,pos).isAir() && stored(level,pos.above()).is(Blocks.STONE)
                            && level.getBlockState(pos.above()).is(Blocks.STONE),
                    "retry must flush the correct images before releasing the room");
            var deletion = MapMutationService.delete(server,room,MapManagementService.revision(server,room));
            h.assertTrue(deletion.outcome()==MapMutationService.Outcome.DELETED && !Files.exists(sourceFile)
                            && stored(level,pos).isAir() && stored(level,pos.above()).is(Blocks.STONE),
                    "only a confirmed cleanup permits deletion "+deletion);
            System.out.println("PASS ZOMBIES_BARRIER_RETRY ledger=retained disk=barrier pending=edit+rename+delete retry=air+stone deleted "+room);
        } finally {
            chunk.setUnsaved(true);
            service.clearRoom(room,dim->level);
            level.setBlockAndUpdate(pos.above(),Blocks.AIR.defaultBlockState());
        }
        h.succeed();
    }

    private static net.minecraft.world.level.block.state.BlockState stored(
            net.minecraft.server.level.ServerLevel level, BlockPos pos) {
        var storage = level.getChunkSource().chunkMap;
        storage.flushWorker();
        var tag = storage.read(new net.minecraft.world.level.ChunkPos(pos)).join().orElseThrow();
        for (var sectionTag : tag.getList("sections",net.minecraft.nbt.Tag.TAG_COMPOUND)) {
            var section = (net.minecraft.nbt.CompoundTag)sectionTag;
            if (section.getByte("Y")!=(pos.getY()>>4) || !section.contains("block_states")) continue;
            var states = net.minecraft.world.level.chunk.PalettedContainer.codecRW(
                    net.minecraft.world.level.block.Block.BLOCK_STATE_REGISTRY,
                    net.minecraft.world.level.block.state.BlockState.CODEC,
                    net.minecraft.world.level.chunk.PalettedContainer.Strategy.SECTION_STATES,
                    Blocks.AIR.defaultBlockState()).parse(net.minecraft.nbt.NbtOps.INSTANCE,
                    section.getCompound("block_states")).result().orElseThrow();
            return states.get(pos.getX()&15,pos.getY()&15,pos.getZ()&15);
        }
        return Blocks.AIR.defaultBlockState();
    }
}
