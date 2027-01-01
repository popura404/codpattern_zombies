package com.cdp.codpattern.compat.fpsmatch.map.zombies;

import com.cdp.codpattern.app.match.deployment.*;
import com.cdp.codpattern.app.match.deployment.api.*;
import com.cdp.codpattern.app.match.deployment.api.DeploymentData.Element;
import com.cdp.codpattern.app.match.deployment.api.DeploymentDelta.Edit;
import com.cdp.codpattern.app.match.deployment.api.DeploymentDescriptor.Access;
import com.cdp.codpattern.app.match.management.EndTeleportService;
import com.cdp.codpattern.app.match.management.MapManagementService;
import com.cdp.codpattern.app.match.management.MapMutationService;
import com.cdp.codpattern.app.match.model.RoomId;
import com.cdp.codpattern.app.match.runtime.termination.RoomTerminationService;
import com.cdp.codpattern.app.match.service.ModeRoomInteractionService;
import com.cdp.codpattern.app.zombies.map.ZombiesMapObjects;
import com.cdp.codpattern.app.zombies.map.object.*;
import com.cdp.codpattern.app.zombies.model.ZombiesTeamNames;
import com.cdp.codpattern.app.zombies.model.ZombiesGamePhase;
import com.cdp.codpattern.app.zombies.service.ZombiesPurchasableBlockService;
import com.cdp.codpattern.common.block.CodPatternBlockRegister;
import com.cdp.codpattern.config.storage.ServerMapStorage;
import com.cdp.codpattern.config.zombies.ZombiesConfigPaths;
import com.cdp.codpattern.network.map.*;
import com.google.gson.JsonParser;
import com.phasetranscrystal.fpsmatch.common.item.FPSMItemRegister;
import com.phasetranscrystal.fpsmatch.core.FPSMCore;
import com.phasetranscrystal.fpsmatch.core.data.AreaData;
import com.phasetranscrystal.fpsmatch.core.data.SpawnPointData;
import com.phasetranscrystal.fpsmatch.core.data.SpawnPointKind;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;
import net.minecraftforge.registries.ForgeRegistries;

import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;

import static com.cdp.codpattern.app.match.deployment.api.DeploymentDescriptor.Action.*;
import static com.cdp.codpattern.compat.fpsmatch.map.zombies.ZombiesWorkbench.*;

@GameTestHolder("codpattern_termination")
@PrefixGameTestTemplate(false)
public final class ZombiesUnifiedDeploymentGameTests {
    private ZombiesUnifiedDeploymentGameTests() {}

    private static String unique(String name) {
        return name + "-" + UUID.randomUUID().toString().substring(0,8);
    }

    private static void denied(Runnable call, String expected) {
        try {
            call.run();
            throw new AssertionError("expected " + expected);
        } catch (IllegalStateException error) {
            if (!expected.equals(error.getMessage())) throw error;
        }
    }

    @GameTest(template = "empty", batch = "zombies_permissions", timeoutTicks = 200)
    public static void retiredItemsAndLegacyGrantsCannotOpenZombies(GameTestHelper h) {
        var level = h.getLevel();
        String id = "codpattern:zombies_deploy_tool";
        h.assertTrue(!ForgeRegistries.ITEMS.containsKey(ResourceLocation.parse(id)),"missing item is never remapped to an admin tool");
        var old = new CompoundTag();
        old.putString("id",id);
        old.putByte("Count",(byte)1);
        old.putByte("Slot",(byte)0);
        var tag = new CompoundTag();
        tag.putString("ZombiesDeployDraft","old-selection");
        old.put("tag",tag.copy());
        var normal = new ItemStack(Items.APPLE).save(new CompoundTag());
        normal.putByte("Slot",(byte)1);
        var list = new ListTag();
        list.add(old);
        list.add(normal);
        var ordinary = actor(h,() -> false);
        try {
            ordinary.getInventory().load(list);
            h.assertTrue(ordinary.getInventory().getItem(0).isEmpty() && ordinary.getInventory().getItem(1).is(Items.APPLE),
                    "old inventory item removed without touching the next slot");
            var chest = new ChestBlockEntity(BlockPos.ZERO,Blocks.CHEST.defaultBlockState());
            var data = new CompoundTag();
            data.put("Items",list.copy());
            chest.load(data);
            h.assertTrue(chest.getItem(0).isEmpty() && chest.getItem(1).is(Items.APPLE),"legacy chest entry");
            var drop = new ItemEntity(level,0,0,0,new ItemStack(Items.APPLE));
            var saved = drop.saveWithoutId(new CompoundTag());
            saved.put("Item",old.copy());
            drop.load(saved);
            h.assertTrue(drop.isRemoved() && drop.getItem().isEmpty(),"legacy dropped item");
            for (var source : List.of(ToolSource.KEY,ToolSource.MAIN_HAND,ToolSource.OFF_HAND)) {
                if (source.hand()!=null) ordinary.setItemInHand(source.hand(),new ItemStack(FPSMItemRegister.MAP_DEPLOYMENT_TOOL.get()));
                DeploymentSessionService.receive(ordinary,new MapToolRequest(MapToolRequest.Action.OPEN,
                        UUID.randomUUID(),1,ToolKind.DEPLOYMENT,source,null));
                h.assertTrue(DeploymentSessionService.authorizedSession(ordinary)==null,"non-operator "+source);
            }
        } finally { leave(ordinary); }
        try (var editor = new ZombiesWorkbench(h,ToolSource.KEY)) {
            var token = editor.client.session();
            var stack = new ItemStack(Items.STICK);
            stack.setTag(tag.copy());
            editor.player.setItemInHand(InteractionHand.MAIN_HAND,stack);
            DeploymentSessionService.receive(editor.player,new MapToolRequest(MapToolRequest.Action.OPEN,
                    UUID.randomUUID(),3,ToolKind.DEPLOYMENT,ToolSource.MAIN_HAND,null));
            editor.client.submit("open",UUID.randomUUID(),new byte[0]);
            h.assertTrue(token.equals(DeploymentSessionService.authorizedSession(editor.player))
                    && tag.equals(stack.getTag()),"old NBT and action cannot create or cancel a valid key session");
        }
        for (var source : List.of(ToolSource.LEGACY_CREATOR,ToolSource.LEGACY_SPAWN)) {
            var player = actor(h,() -> true);
            try {
                player.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(source==ToolSource.LEGACY_CREATOR
                        ? FPSMItemRegister.MAP_CREATOR_TOOL.get() : FPSMItemRegister.SPAWN_POINT_TOOL.get()));
                try (var client = new DeploymentClientGameTests(player,source)) {
                    h.assertTrue(!DeploymentSessionService.visible(player,"zombies"),"V1 presence grants no Zombies access");
                    denied(client::negotiate,"denied");
                }
            } finally { leave(player); }
        }
        System.out.println("PASS ZOMBIES_RETIRED inventory, chest, drop, old NBT, legacy tools and non-op");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "zombies_permissions", timeoutTicks = 240)
    public static void revokedQueuedCreationDoesNotPublish(GameTestHelper h) throws Exception {
        var first = h.absolutePos(new BlockPos(0,6,0));
        var second = first.offset(4,5,4);
        for (String reason : List.of("permission","same-id","hand","logout","death","dimension","connection")) {
            var op = new AtomicBoolean(true);
            var source = reason.equals("same-id") ? ToolSource.OFF_HAND : ToolSource.MAIN_HAND;
            try (var editor = new ZombiesWorkbench(h,source,op::get)) {
                var player = editor.player;
                var name = unique("denied");
                var handle = UUID.randomUUID();
                var creation = DeploymentCommands.create(editor.request(name,first,second));
                long seq = editor.client.submit("create",handle,creation);
                h.assertTrue(editor.client.receipt(handle,seq).error().equals("queued"),reason+" must exercise a queued action");
                switch (reason) {
                    case "permission" -> op.set(false);
                    case "same-id" -> player.setItemInHand(source.hand(),player.getItemInHand(source.hand()).copy());
                    case "hand" -> {
                        player.setItemInHand(InteractionHand.OFF_HAND,player.getMainHandItem());
                        player.setItemInHand(InteractionHand.MAIN_HAND,ItemStack.EMPTY);
                    }
                    case "logout" -> DeploymentSessionService.logout(
                            new net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent(player));
                    case "death" -> player.setHealth(0);
                    case "dimension" -> DeploymentSessionService.dimension(
                            new net.minecraftforge.event.entity.player.PlayerEvent.PlayerChangedDimensionEvent(
                                    player,editor.level.dimension(),net.minecraft.world.level.Level.NETHER));
                    case "connection" -> ZombiesTestPlayers.connect(player);
                }
                editor.client.flush();
                h.assertTrue(DeploymentSessionService.authorizedSession(player)==null && !Files.exists(
                                ServerMapStorage.get(player.server).paths().map("zombies",name))
                        && FPSMCore.getInstance().getMapByTypeWithName("zombies",name).isEmpty(),
                        "revocation prevented any publication "+reason);
            }
        }
        System.out.println("PASS ZOMBIES_REVOKED seven queued invalidations");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "zombies_permissions", timeoutTicks = 200)
    public static void grantsAreScopedToModeAndOperation(GameTestHelper h) throws Exception {
        var p = h.absolutePos(new BlockPos(0,7,0));
        try (var editor = new ZombiesWorkbench(h,ToolSource.KEY)) {
            var room = editor.create(unique("scoped"),p.offset(-2,-2,-2),p.offset(5,12,5));
            var path = file(editor.level,room);
            String before = Files.readString(path);
            var view = editor.client.read(room);
            var point = element("initialSpawns","test",p);
            var legitimate = editor.place(point);
            var first = delta(view,List.of(legitimate));
            var clear = MapAdminRequestPacket.clearEndPoint(editor.client.session(),3,room,view.revision());
            h.assertTrue(clear.process(editor.player).code()==MapAdminResponsePacket.Code.DENIED,"deployment cannot clear end point");
            var wrong = new Edit(ADD,legitimate.key(),point,"",-1,Map.of(),Map.of("pos",UUID.randomUUID()));
            h.assertTrue(!editor.submit(delta(view,List.of(wrong))).success(),"standing cannot use FEET");
            denied(() -> editor.client.feet(room,point.layer(),"pos"),"invalid_target");
            var forged = Edit.put(ADD,provider().descriptor().layer(point.layer()),anchored(point,"pos",p.east()),legitimate.hits());
            h.assertTrue(!editor.submit(delta(view,List.of(forged))).success(),"anchor must match authoritative hit");
            var manager = actor(h,() -> true);
            try (var client = new DeploymentClientGameTests(manager,ToolSource.KEY,ToolKind.MANAGEMENT)) {
                h.assertTrue(client.negotiate().get("zombies").access().equals(Set.of(Access.READ)),"management catalog is read only");
                denied(() -> client.save(UUID.randomUUID(),first),"denied");
                denied(() -> client.read(room),"denied");
            } finally { leave(manager); }
            try (var narrow = new ZombiesWorkbench(h,ToolSource.MAIN_HAND)) {
                String fingerprint = DeploymentHandshake.fingerprint(provider());
                var bad = new DeploymentHandshake.Capability("zombies","0".repeat(64),EnumSet.allOf(Access.class));
                h.assertTrue(!narrow.client.negotiate(List.of(bad)).containsKey("zombies"),"wrong provider fingerprint");
                denied(() -> narrow.client.read(room),"denied");
                var readOnly = new DeploymentHandshake.Capability("zombies",fingerprint,Set.of(Access.READ));
                h.assertTrue(narrow.client.negotiate(List.of(readOnly)).get("zombies").access().equals(Set.of(Access.READ)),
                        "narrowed access");
                narrow.client.read(room);
                denied(() -> narrow.client.save(UUID.randomUUID(),first),"denied");
            }
            h.assertTrue(Files.readString(path).equals(before) && map(room).initialSpawns().isEmpty(),
                    "denied attempts preserve disk and runtime");
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "zombies_three_sources", timeoutTicks = 320)
    public static void keyboardAndBothHandsCanCreateResizeReadAndSave(GameTestHelper h) throws Exception {
        var p = h.absolutePos(new BlockPos(0,6,0));
        for (var source : List.of(ToolSource.KEY,ToolSource.MAIN_HAND,ToolSource.OFF_HAND)) {
            try (var editor = new ZombiesWorkbench(h,source)) {
                var room = editor.create(unique("rights"),p.offset(-2,-2,-2),p.offset(3,10,3));
                var view = editor.client.read(room);
                var upper = view.second().offset(1,2,1);
                var boundary = new DeploymentRange(view.first(),upper,null,editor.hit(upper.above()));
                var point = element("initialSpawns","temporary",p);
                var data = new DeploymentDelta(room,view.revision(),view.fingerprint(),boundary,List.of(editor.place(point)));
                var receipt = editor.submit(data);
                h.assertTrue(receipt.success(),source+" resize with new points "+receipt);
                var published = editor.client.read(room);
                h.assertTrue(published.second().equals(upper) && published.elements().size()==1
                        && !published.revision().equals(view.revision()) && reload(editor.level,room).equals(map(room).objects()),
                        "fresh read "+source);
                var crop = new DeploymentRange(view.first().above(3),upper,null,null);
                var denied = editor.submit(new DeploymentDelta(room,published.revision(),published.fingerprint(),crop,List.of()));
                h.assertTrue(denied.error().equals("outside_range") && editor.client.read(room).equals(published),
                        "cannot crop retained objects "+denied);
                System.out.println("PASS ZOMBIES_RIGHTS "+source+" CREATE READ SAVE RESIZE room="+room+" revision="+published.revision());
            }
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "zombies_origin_legacy", timeoutTicks = 300)
    public static void firstDefaultOriginSurvivesSaveAndRepair(GameTestHelper helper) throws Exception {
        verifyDefaultCorner(helper,true);
    }

    @GameTest(template = "empty", batch = "zombies_origin_legacy", timeoutTicks = 300)
    public static void secondDefaultOriginSurvivesSaveAndRepair(GameTestHelper helper) throws Exception {
        verifyDefaultCorner(helper,false);
    }

    private static void verifyDefaultCorner(GameTestHelper h, boolean first) throws Exception {
        var level = h.getLevel();
        var dim = level.dimension();
        var opposite = new BlockPos(13,42,13);
        var pos = new BlockPos(first ? 3 : 9,32,6);
        var area = first ? new AreaData(BlockPos.ZERO,opposite) : new AreaData(opposite,BlockPos.ZERO);
        var key = first ? "Position1" : "Position2";
        try (var editor = new ZombiesWorkbench(h,ToolSource.KEY)) {
            editor.prepareEmpty(pos);
            var source = new ZombiesMap(level,unique("origin"),area);
            var room = source.roomId();
            source.applyObjects(new ZombiesMapObjects(List.of(),List.of(),List.of(),
                    List.of(new ZombiesWeaponWallData("origin-wall",dim,pos,Optional.empty())),List.of(),List.of(),
                    Optional.empty(),List.of(),List.of(),List.of(),List.of()));
            EndTeleportService.registerAndSaveNew(level.getServer(),source);
            var path = file(level,room);
            var json = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
            var data = json.getAsJsonObject("areaData");
            h.assertTrue(!data.has(key) && data.size()==1,"native codec should omit "+key+" "+data);
            data.addProperty("external-area",19);
            json.addProperty("external-root","preserved");
            json.getAsJsonArray("weaponWalls").get(0).getAsJsonObject().addProperty("external-wall","preserved");
            Files.writeString(path,json.toString());
            var opened = editor.client.read(room);
            h.assertTrue(opened.first().equals(area.pos1()) && opened.second().equals(area.pos2())
                    && Files.readString(path).equals(json.toString()),"read omitted "+key+" without changes");
            var wall = opened.elements().get(0);
            var repaired = editor.save(opened,List.of(edit(REPAIR,wall)));
            h.assertTrue(!level.isEmptyBlock(pos) && JsonParser.parseString(Files.readString(path)).getAsJsonObject()
                    .getAsJsonObject("areaData").equals(data),"REPAIR must preserve original area and "+key);
            var current = editor.save(repaired,List.of(edit(EDIT,change(repaired.elements().get(0),"facing","east"))));
            var disk = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
            var storedWall = disk.getAsJsonArray("weaponWalls").get(0).getAsJsonObject();
            h.assertTrue(current.first().equals(area.pos1()) && current.second().equals(area.pos2())
                    && disk.getAsJsonObject("areaData").equals(data) && !disk.getAsJsonObject("areaData").has(key)
                    && disk.get("external-root").equals(json.get("external-root"))
                    && storedWall.get("external-wall").getAsString().equals("preserved")
                    && storedWall.get("facing").getAsString().equalsIgnoreCase("east")
                    && reload(level,room).equals(map(room).objects()),"normal save must preserve omitted "+key+" and extensions");
            // Preserve the normal per-actor request budget. A second administrator independently
            // reads the published revision and removes the fixture through the same gateway.
            try (var cleanup = new ZombiesWorkbench(h,ToolSource.MAIN_HAND)) {
                var published = cleanup.client.read(room);
                h.assertTrue(published.revision().equals(current.revision()),"independent read of "+key);
                var cleared = cleanup.save(published,List.of(edit(DELETE,published.elements().get(0))));
                h.assertTrue(cleared.elements().isEmpty() && level.isEmptyBlock(pos)
                                && JsonParser.parseString(Files.readString(path)).getAsJsonObject().getAsJsonObject("areaData").equals(data),
                        "remove fixture facility and retain "+key);
            }
            System.out.println("PASS ZOMBIES_ORIGIN "+key+" OPEN REPAIR EDIT DELETE extensions=3");
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "zombies_legacy_data", timeoutTicks = 300)
    public static void oldNativeMapKeepsExtensionsAndNeedsExplicitRepair(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var server = level.getServer();
        var p = h.absolutePos(new BlockPos(0,7,0));
        var cell = p.above(8);
        var dim = level.dimension();
        var source = new ZombiesMap(level,unique("legacy"),new AreaData(p.offset(-2,-2,-2),p.offset(5,28,5)));
        var room = source.roomId();
        var endpoint = new SpawnPointData(dim,p.east(3),30f,0f);
        var retained = new ZombiesInitialSpawnData(dim,p.east(),90f,10f);
        var windows = List.of(new ZombiesWindowData("hidden",dim,p.above(18),p.above(22),Optional.of(p.above(20))));
        source.applyObjects(new ZombiesMapObjects(List.of(new ZombiesInitialSpawnData(dim,p,0,0),retained),
                List.of(new ZombiesZombieSpawnData("old-z",0,1,dim,p.above(4),0,0)),List.of(),
                List.of(new ZombiesWeaponWallData("old-wall",dim,cell,Optional.empty())),List.of(),List.of(),
                Optional.empty(),List.of(),List.of(),List.of(),windows));
        EndTeleportService.registerAndSaveNew(server,source);
        var path = file(level,room);
        var manifest = path.resolveSibling("deployment/owned.json");
        var legacy = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
        legacy.addProperty("thirdParty","unchanged");
        legacy.getAsJsonArray("initialSpawns").get(0).getAsJsonObject().addProperty("owner","first");
        legacy.getAsJsonArray("initialSpawns").get(1).getAsJsonObject().addProperty("owner","second");
        var wall = legacy.getAsJsonArray("weaponWalls").get(0).getAsJsonObject();
        wall.remove("facing");
        wall.addProperty("ruleExtension",42);
        legacy.getAsJsonArray("windows").get(0).getAsJsonObject().addProperty("extra",7);
        Files.writeString(path,legacy.toString());
        try (var editor = new ZombiesWorkbench(h,ToolSource.KEY)) {
            for (var pos : List.of(p,p.east(),p.above(4),cell)) editor.hit(pos);
            var initial = editor.client.read(room);
            var facility = initial.elements().stream().filter(e -> e.id().equals("old-wall")).findFirst().orElseThrow();
            h.assertTrue(initial.elements().size()==4 && !Files.exists(manifest) && level.isEmptyBlock(cell)
                    && Files.readString(path).equals(legacy.toString()),"opening old map is read only");
            var shrink = new DeploymentRange(initial.first(),initial.second().below(10),null,null);
            var invalid = editor.submit(new DeploymentDelta(room,initial.revision(),initial.fingerprint(),shrink,List.of()));
            h.assertTrue(!invalid.success() && Files.readString(path).equals(legacy.toString()),
                    "cannot crop the far corner of a hidden window");
            var matching = ZombiesPurchasableBlockService.placements(source.objects()).get(0).block().defaultBlockState();
            level.setBlockAndUpdate(cell,matching);
            var repair = List.of(edit(REPAIR,facility));
            var refused = editor.submit(delta(initial,repair));
            h.assertTrue(refused.error().equals("unowned") && level.getBlockState(cell).equals(matching)
                    && !Files.exists(manifest),"unclaimed matching blocks cannot be adopted "+refused);
            level.setBlockAndUpdate(cell,Blocks.AIR.defaultBlockState());
            var op = UUID.randomUUID();
            var proposal = delta(initial,repair);
            var saved = editor.send("save",op,DeploymentDeltaWire.encode(proposal));
            h.assertTrue(saved.success() && Files.isRegularFile(manifest) && level.getBlockState(cell).is(matching.getBlock()),
                    "explicit repair recreates an absent legacy cell "+saved);
            DeploymentSessionService.logout(new net.minecraftforge.event.entity.player.PlayerEvent.PlayerLoggedOutEvent(editor.player));
            try (var renewed = new DeploymentClientGameTests(editor.player,ToolSource.OFF_HAND)) {
                renewed.negotiate();
                h.assertTrue(renewed.status(room,op,DeploymentCommands.digest(proposal),false).equals(saved),
                        "reconnect finds the original receipt");
                var current = renewed.read(room);
                var oldRequest = delta(current,List.of(edit(DELETE,current.elements().get(0))));
                var result = EndTeleportService.save(editor.player,room,current.revision(),endpoint);
                h.assertTrue(result.code().equals("saved"),"external management edit "+result);
                h.assertTrue(renewed.save(UUID.randomUUID(),oldRequest).error().equals("stale"),
                        "old deployment may not replace management end point");
            }
            try (var finalEditor = new ZombiesWorkbench(h,ToolSource.MAIN_HAND)) {
                var base = finalEditor.client.read(room);
                var first = base.elements().get(0);
                var second = base.elements().get(1);
                var moved = anchored(second,"pos",p.east(2));
                var changed = finalEditor.save(base,List.of(edit(DELETE,first),finalEditor.place(second,moved),
                        edit(EDIT,change(facility,"facing","east"))));
                var runtime = map(room);
                var json = JsonParser.parseString(Files.readString(path)).getAsJsonObject();
                var selected = json.getAsJsonArray("initialSpawns").get(0).getAsJsonObject();
                var team = runtime.getMapTeams().getTeamByName(ZombiesTeamNames.SURVIVORS).orElseThrow();
                h.assertTrue(json.get("windows").equals(legacy.get("windows")) && json.get("thirdParty").equals(legacy.get("thirdParty"))
                        && selected.get("owner").getAsString().equals("second") && !selected.has("objectId")
                        && json.getAsJsonArray("weaponWalls").get(0).getAsJsonObject().get("ruleExtension").getAsInt()==42
                        && runtime.matchEndTeleportPoint().orElseThrow().equals(endpoint)
                        && runtime.objects().windows().equals(windows) && reload(level,room).equals(runtime.objects())
                        && team.getSpawnPointsData(SpawnPointKind.INITIAL).size()==1
                        && team.getSpawnPointsData(SpawnPointKind.INITIAL).get(0).getPosition().equals(p.east(2)),
                        "opaque metadata, anonymous survivor association, team slots, windows, end point and stable ID");
                finalEditor.save(changed,List.of(edit(DELETE,facility)));
                h.assertTrue(level.isEmptyBlock(cell) && !Files.exists(manifest),"remove repaired cell");
            }
        }
        System.out.println("PASS ZOMBIES_LEGACY clean old map, repair, receipt, management conflict, windows, unknown JSON, survivor identity");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "zombies_replaced_facilities", timeoutTicks = 500)
    public static void matchingReplacementIsNeverAnOwnedFacility(GameTestHelper helper) throws Exception {
        replacedFacilities(helper,false);
    }

    @GameTest(template = "empty", batch = "zombies_rotated_facilities", timeoutTicks = 500)
    public static void externalRotationDoesNotRestoreOwnership(GameTestHelper helper) throws Exception {
        replacedFacilities(helper,true);
    }

    private static void replacedFacilities(GameTestHelper h, boolean rotate) throws Exception {
        var failures = new ArrayList<String>();
        var anchor = h.absolutePos(new BlockPos(0,10,0));
        int count = 0;
        for (var layer : provider().descriptor().layers()) {
            if (!layer.section().equals("facilities")) continue;
            var pos = anchor.above(4*count++);
            try (var builder = new ZombiesWorkbench(h,ToolSource.KEY)) {
                var room = builder.create(unique("foreign"),pos.offset(-2,-2,-2),pos.offset(3,3,3));
                builder.prepareEmpty(pos);
                var initial = builder.client.read(room);
                var item = change(element(layer.id(),"external-"+layer.id(),pos),"facing","west");
                builder.save(initial,List.of(builder.place(item)));
                // Keep the controlled support and neighbours until the third actor finishes REPAIR.
                verifyReplacement(h,rotate,failures,layer.id(),pos,room);
            }
        }
        h.assertTrue(count==7 && failures.isEmpty(),"external "+(rotate ? "turn" : "replacement")
                +" reused managed ownership and removed foreign blocks "+failures);
        System.out.println("PASS ZOMBIES_FOREIGN "+(rotate ? "turn" : "replacement")+" layers="+count);
        h.succeed();
    }

    private static void verifyReplacement(GameTestHelper h, boolean rotate, List<String> failures, String layer,
                                          BlockPos pos, RoomId room) throws Exception {
        var level = h.getLevel();
        var original = level.getBlockState(pos);
        h.assertTrue(!original.isAir(),"missing fixture "+layer);
        var intermediate = rotate ? original.rotate(net.minecraft.world.level.block.Rotation.CLOCKWISE_90)
                : Blocks.AIR.defaultBlockState();
        h.assertTrue(!original.equals(intermediate) && level.setBlockAndUpdate(pos,intermediate)
                        && level.setBlockAndUpdate(pos,original) && level.getBlockState(pos).equals(original),
                "external modification of "+layer);
        var root = file(level,room).getParent();
        var bytes = files(root);
        var live = map(room);
        var before = live.objects();
        try (var incoming = new ZombiesWorkbench(h,ToolSource.OFF_HAND)) {
            var view = incoming.client.read(room);
            var item = view.elements().get(0);
            var operation = incoming.submit(delta(view,List.of(edit(DELETE,item))));
            if (!operation.error().equals("unowned") || !level.getBlockState(pos).equals(original)) {
                failures.add(layer+"="+operation.success()+"/"+operation.error());
                return;
            }
            var destination = pos.east(2);
            incoming.prepareEmpty(destination);
            var fix = incoming.submit(delta(view,List.of(edit(REPAIR,item))));
            var move = incoming.submit(delta(view,List.of(incoming.place(item,anchored(item,"pos",destination)))));
            var deletion = MapMutationService.delete(level.getServer(),room,view.revision());
            h.assertTrue(fix.error().equals("unowned") && move.error().equals("unowned")
                            && deletion.outcome()!=MapMutationService.Outcome.DELETED
                            && level.isEmptyBlock(destination) && level.getBlockState(pos).equals(original)
                            && files(root).equals(bytes) && map(room)==live && live.objects().equals(before),
                    "refuse same-image repair, move and management delete without mutation "+fix+" "+move+" "+deletion);
        }
        if (layer.equals("weaponWalls")) {
            var name = room.mapName()+"-new";
            var rename = MapMutationService.rename(level.getServer(),room,MapManagementService.revision(level.getServer(),room),name);
            h.assertTrue(rename.outcome()==MapMutationService.Outcome.RENAMED,"rename only the definition "+rename);
            room = RoomId.of("zombies",name);
            try (var other = new ZombiesWorkbench(h,ToolSource.KEY)) {
                var view = other.client.read(room);
                var refused = other.submit(delta(view,List.of(edit(DELETE,view.elements().get(0)))));
                h.assertTrue(refused.error().equals("unowned") && level.getBlockState(pos).equals(original),
                        "rename must retain revoked location "+refused);
            }
        }
        level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());
        try (var repairing = new ZombiesWorkbench(h,ToolSource.MAIN_HAND)) {
            var view = repairing.client.read(room);
            var fixed = repairing.save(view,List.of(edit(REPAIR,view.elements().get(0))));
            h.assertTrue(level.getBlockState(pos).equals(original),"explicit repair of air "+layer);
            var cleared = repairing.save(fixed,List.of(edit(DELETE,fixed.elements().get(0))));
            h.assertTrue(cleared.elements().isEmpty() && level.isEmptyBlock(pos),"delete after repair "+layer);
        }
    }

    private static Map<String,String> files(java.nio.file.Path root) throws Exception {
        var snapshot = new TreeMap<String,String>();
        try (var paths = Files.walk(root)) {
            for (var p : paths.filter(Files::isRegularFile).toList()) {
                snapshot.put(root.relativize(p).toString(),Base64.getEncoder().encodeToString(Files.readAllBytes(p)));
            }
        }
        return snapshot;
    }

    @GameTest(template = "empty", batch = "zombies_powered_ownership", timeoutTicks = 300)
    public static void normalPowerAndWorkbenchRotationKeepOwnership(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(0,8,0));
        RoomId room;
        try (var editor = new ZombiesWorkbench(h,ToolSource.KEY)) {
            room = editor.create(unique("power"),pos.offset(-2,-2,-2),pos.offset(3,3,3));
            editor.prepareEmpty(pos);
            var initial = editor.client.read(room);
            editor.save(initial,List.of(editor.place(change(element("powerSwitch","switch",pos),"facing","west"))));
        }
        var state = level.getBlockState(pos);
        h.assertTrue(com.cdp.codpattern.common.block.ZombiesPowerSwitchBlock.setPowered(level,pos,true)
                        && !level.getBlockState(pos).equals(state)
                        && com.cdp.codpattern.common.block.ZombiesPowerSwitchBlock.setPowered(level,pos,false)
                        && level.getBlockState(pos).equals(state),"power cycle must not remove the switch");
        try (var editor = new ZombiesWorkbench(h,ToolSource.MAIN_HAND)) {
            var before = editor.client.read(room);
            var rotated = editor.save(before,List.of(edit(EDIT,change(before.elements().get(0),"facing","east"))));
            h.assertTrue(!level.getBlockState(pos).equals(state),"authorized rotation");
            var cleared = editor.save(rotated,List.of(edit(DELETE,rotated.elements().get(0))));
            h.assertTrue(cleared.elements().isEmpty() && level.isEmptyBlock(pos),"authorized removal after power and turn");
        }
        System.out.println("PASS ZOMBIES_POWERED_OWNER POWERED round trip + authorized turn + delete");
        h.succeed();
    }

    @GameTest(template = "empty", batch = "zombies_runtime_power", timeoutTicks = 300)
    public static void externalPowerSwitchDoesNotFollowRoomState(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var pos = h.absolutePos(new BlockPos(0,8,0));
        var powered = com.cdp.codpattern.common.block.ZombiesPowerSwitchBlock.POWERED;
        try (var editor = new ZombiesWorkbench(h,ToolSource.KEY)) {
            var room = editor.create(unique("runtime-power"),pos.offset(-2,-2,-2),pos.offset(3,3,3));
            editor.prepareEmpty(pos);
            var view = editor.client.read(room);
            var item = change(element("powerSwitch","switch",pos),"facing","west");
            var saved = editor.save(view,List.of(editor.place(item)));
            var live = map(room);
            var owner = editor.player.getUUID();
            var roomPower = live.powerService();
            var economy = live.economyService();
            h.assertTrue(economy.addPoints(owner,500).success(),"initial credit");
            var original = level.getBlockState(pos);
            h.assertTrue(!original.getValue(powered) && roomPower.turnOn(owner,100).success()
                            && roomPower.isPowerOn() && level.getBlockState(pos).getValue(powered),
                    "room power should still drive an unchanged authorized fixture");
            roomPower.reset();
            h.assertTrue(!roomPower.isPowerOn() && level.getBlockState(pos).equals(original),"authorized reset");
            var sync = new com.cdp.codpattern.app.zombies.service.ZombiesPowerSwitchBlockStateService(ignored -> level);
            var configured = live.objects().powerSwitch().orElseThrow();
            var wrongFacing = new ZombiesPowerSwitchData("switch",configured.block(),0,level.dimension(),
                    pos,Optional.empty(),configured.facing().getOpposite());
            var wrongWorld = new ZombiesPowerSwitchData("switch",configured.block(),0,
                    net.minecraft.world.level.Level.NETHER,pos,Optional.empty(),configured.facing());
            var remotePos = new BlockPos(131072,64,131072);
            var remote = new ZombiesPowerSwitchData("switch",configured.block(),0,level.dimension(),
                    remotePos,Optional.empty(),configured.facing());
            h.assertTrue(!level.hasChunkAt(remotePos) && !sync.setPowered(remote,true)
                            && !level.hasChunkAt(remotePos) && !sync.setPowered(wrongWorld,true)
                            && !sync.setPowered(wrongFacing,true) && level.getBlockState(pos).equals(original),
                    "wrong dimension, facing or unloaded chunk must not be touched");
            var root = file(level,room).getParent();
            var before = files(root);
            var changed = new ArrayList<String>();
            for (boolean rotate : List.of(false,true)) {
                var off = rotate ? original.rotate(net.minecraft.world.level.block.Rotation.CLOCKWISE_90) : original;
                h.assertTrue(level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState())
                        && level.setBlockAndUpdate(pos,off),"external switch replacement");
                var on = off.setValue(powered,true);
                h.assertTrue(roomPower.turnOn(owner,100).success() && roomPower.isPowerOn(),
                        "physical sync is best effort, room power stays authoritative");
                if (!level.getBlockState(pos).equals(off)) changed.add((rotate ? "turned" : "same")+"-turnOn");
                // The foreign owner sets the switch to its own ON state before room cleanup.
                level.setBlockAndUpdate(pos,on);
                h.assertTrue(level.getBlockState(pos).equals(on),"external owner turned the switch on");
                roomPower.reset();
                h.assertTrue(!roomPower.isPowerOn(),"logical power reset");
                if (!level.getBlockState(pos).equals(on)) changed.add((rotate ? "turned" : "same")+"-reset");
            }
            level.setBlockAndUpdate(pos,original);
            var denied = editor.submit(delta(saved,List.of(edit(DELETE,saved.elements().get(0)))));
            var balance = economy.displayPoints(owner);
            System.out.println("ZOMBIES_SWITCH_REPLAY room="+room+" changed="+changed+" balance="+balance
                    +" delete="+denied.error()+" pos="+pos);
            h.assertTrue(changed.isEmpty() && balance==200 && denied.error().equals("unowned")
                            && map(room)==live && before.equals(files(root)) && level.getBlockState(pos).equals(original),
                    "room power changed a foreign switch "+changed+" balance="+balance+" delete="+denied);
            // Restoring air followed by an explicit repair is the only path back to a working switch.
            h.assertTrue(level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState()),"owner cleared the switch");
            try (var repair = new ZombiesWorkbench(h,ToolSource.OFF_HAND)) {
                var current = repair.client.read(room);
                var repaired = repair.save(current,List.of(edit(REPAIR,current.elements().get(0))));
                var published = map(room);
                h.assertTrue(published!=live && level.getBlockState(pos).equals(original)
                                && published.powerService().turnOn(owner,0).success()
                                && level.getBlockState(pos).getValue(powered),"repaired switch receives power");
                roomPower.reset();
                h.assertTrue(level.getBlockState(pos).getValue(powered),"a retired room must not sync power");
                published.powerService().reset();
                h.assertTrue(level.getBlockState(pos).equals(original),"repaired switch resets");
                repair.save(repaired,List.of(edit(DELETE,repaired.elements().get(0))));
                h.assertTrue(level.isEmptyBlock(pos),"authorized cleanup of repaired switch");
            }
            System.out.println("PASS ZOMBIES_SWITCH_SYNC unchanged=powered foreign=untouched remote=unloaded repaired=powered retired=ignored");
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "zombies_facility_limit", timeoutTicks = 400)
    public static void exactFacilityLimitAndAtomicRejection(GameTestHelper h) throws Exception {
        var p = h.absolutePos(new BlockPos(0,7,0));
        try (var editor = new ZombiesWorkbench(h,ToolSource.KEY)) {
            var room = editor.create(unique("block-limit"),p.offset(-2,-2,-2),p.offset(34,30,32));
            var view = editor.client.read(room);
            var file = file(editor.level,room);
            var before = Files.readString(file);
            var edits = new ArrayList<Edit>();
            for (int i=0; i<257; i++) {
                var pos = p.offset((i%17)*2,24,(i/17)*2);
                editor.prepareEmpty(pos);
                edits.add(editor.place(element("weaponWalls","wall-"+i,pos)));
            }
            for (var edit : edits) {
                var position = edit.value().anchors().get("pos");
                var ray = edit.hits().get("pos");
                h.assertTrue(editor.level.isEmptyBlock(position)
                        && DeploymentPicking.verify(editor.player,ray,false).isEmpty(),
                        "limit fixture must be unobstructed "+edit.value().id()+" "+position+" state="+
                                editor.level.getBlockState(position)+" support="+editor.level.getBlockState(position.below())
                                +" ray="+ray+" confirmation="+DeploymentPicking.verify(editor.player,ray,false));
            }
            var tooLarge = editor.submit(delta(view,edits));
            h.assertTrue(tooLarge.error().equals("too_large") && Files.readString(file).equals(before)
                    && !Files.exists(file.resolveSibling("deployment/owned.json")) && map(room).objects().weaponWalls().isEmpty()
                    && edits.stream().allMatch(e -> editor.level.isEmptyBlock(e.value().anchors().get("pos"))),
                    "257 physical cells refuse the entire batch "+tooLarge);
            var accepted = editor.save(view,edits.subList(0,256));
            var physical = ZombiesPurchasableBlockService.placements(map(room).objects());
            h.assertTrue(accepted.elements().size()==256 && physical.size()==256
                    && physical.stream().allMatch(f -> ZombiesPurchasableBlockService.matches(editor.level,f)),
                    "256 managed positions and disk claim");
            try (var cleanup = new ZombiesWorkbench(h,ToolSource.OFF_HAND)) {
                var current = cleanup.client.read(room);
                var staleCount = cleanup.submit(delta(current,List.of(clear("weaponWalls",255))));
                h.assertTrue(staleCount.error().equals("stale") && physical.stream().allMatch(f ->
                        ZombiesPurchasableBlockService.matches(editor.level,f)),"clear requires exact count");
                cleanup.save(current,List.of(clear("weaponWalls",256)));
                h.assertTrue(physical.stream().allMatch(f -> editor.level.isEmptyBlock(f.pos()))
                        && !Files.exists(file.resolveSibling("deployment/owned.json")),"exact removal");
            }
            System.out.println("PASS ZOMBIES_FACILITY_LIMIT add=256 clear=256 refused=257 wrong_count=255");
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "zombies_barrier_diagnostics", timeoutTicks = 300)
    public static void barrierProblemsIdentifyTheActualField(GameTestHelper h) throws Exception {
        var p = h.absolutePos(new BlockPos(0,7,0));
        try (var editor = new ZombiesWorkbench(h,ToolSource.KEY)) {
            var room = editor.create(unique("barrier-check"),p.offset(-3,-3,-3),p.offset(6,12,6));
            var path = file(editor.level,room);
            var original = Files.readString(path);
            var rules = ZombiesConfigPaths.zombiesMapBarrierGroups(editor.player.server,room.mapName());
            Files.createDirectories(rules.getParent());
            String empty = "{\"schemaVersion\":2,\"groups\":{}}";
            Files.writeString(rules,empty);
            var view = editor.client.read(room);
            for (var pos : List.of(p,p.east(),p.south())) editor.prepareEmpty(pos);
            var flat = anchored(anchored(element("barriers","door",p),"areaTo",p.east()),"interactionPos",p.south());
            var op = UUID.randomUUID();
            var result = editor.send("save",op,DeploymentDeltaWire.encode(delta(view,List.of(editor.place(flat)))));
            var issues = editor.client.problems(op);
            h.assertTrue(!result.success() && issues.size()==2 && issues.stream().allMatch(i -> i.element().equals("door")
                            && i.severity()==DeploymentProblem.Severity.ERROR)
                            && issues.stream().anyMatch(i -> i.translationKey().endsWith(".binding") && i.field().equals("group")
                                && i.args().equals(List.of("2")))
                            && issues.stream().anyMatch(i -> i.translationKey().endsWith(".barrier_height") && i.field().equals("areaTo")
                                && i.args().equals(List.of("2","8"))),
                    "independent missing group and height issues "+result+" "+issues);
            var valid = anchored(flat,"areaTo",p.east().above());
            editor.prepareEmpty(p.east().above());
            var op2 = UUID.randomUUID();
            var rejected = editor.send("save",op2,DeploymentDeltaWire.encode(delta(view,List.of(editor.place(valid)))));
            var missing = editor.client.problems(op2);
            h.assertTrue(!rejected.success() && missing.size()==1 && missing.get(0).field().equals("group")
                            && missing.get(0).translationKey().endsWith(".binding") && missing.get(0).args().equals(List.of("2"))
                            && Files.readString(path).equals(original) && Files.readString(rules).equals(empty),
                    "valid geometry must leave one actionable missing-group problem "+rejected+" "+missing);
            String orphan = """
                    {"schemaVersion":2,"groups":{"2":{"entries":{"1":{"cost":50}}},
                    "3":{"spawnGroupChanges":{"enable":[5]},"entries":{"1":{"cost":50}}}}}
                    """;
            Files.writeString(rules,orphan);
            try (var checker = new ZombiesWorkbench(h,ToolSource.OFF_HAND)) {
                var base = checker.client.read(room);
                var opRule = UUID.randomUUID();
                var other = anchored(anchored(element("barriers","group_3",p),"areaTo",p.east().above()),"interactionPos",p.south());
                var denied = checker.send("save",opRule,DeploymentDeltaWire.encode(delta(base,List.of(checker.place(other)))));
                var rule = checker.client.problems(opRule);
                h.assertTrue(!denied.success() && rule.size()==1 && rule.get(0).translationKey().endsWith(".spawn_group")
                                && rule.get(0).element().isEmpty() && rule.get(0).field().isEmpty()
                                && Files.readString(path).equals(original) && Files.readString(rules).equals(orphan),
                        "rule-only problem must not select an unrelated barrier with the same ID " + denied + " " + rule);
            }
            String partial = "{\"schemaVersion\":2,\"groups\":{\"2\":{\"entries\":{\"2\":{\"cost\":50}}}}}";
            Files.writeString(rules,partial);
            try (var next = new ZombiesWorkbench(h,ToolSource.OFF_HAND)) {
                var base = next.client.read(room);
                var op3 = UUID.randomUUID();
                var denied = next.send("save",op3,DeploymentDeltaWire.encode(delta(base,List.of(next.place(valid)))));
                var entry = next.client.problems(op3);
                h.assertTrue(!denied.success() && entry.size()==1 && entry.get(0).field().equals("entryId")
                                && entry.get(0).element().equals("door") && entry.get(0).translationKey().endsWith(".binding_entry")
                                && entry.get(0).args().equals(List.of("2","1")) && Files.readString(path).equals(original),
                        "missing entry must identify the group and selected entry "+denied+" "+entry);
                var published = next.save(base,List.of(next.place(change(valid,"entryId","2"))));
                h.assertTrue(published.elements().size()==1 && map(room).objects().barriers().get(0).entryId()==2
                        && Files.readString(rules).equals(partial),"correcting the missing entry allows the same geometry");
            }
            System.out.println("PASS ZOMBIES_BARRIER_PROBLEMS flat=group+height vertical=group missing=entryId fixed=published orphan=map");
        }
        h.succeed();
    }

    @GameTest(template = "empty", batch = "zombies_ten_layers", timeoutTicks = 400)
    public static void allNativeLayersLaunchThenReturnToIdle(GameTestHelper h) throws Exception {
        var level = h.getLevel();
        var server = level.getServer();
        var p = h.absolutePos(new BlockPos(0,7,0));
        var name = unique("native");
        try (var editor = new ZombiesWorkbench(h,ToolSource.KEY)) {
            var room = editor.create(name,p.offset(-3,-2,-3),p.offset(6,46,5));
            var root = file(level,room);
            var base = JsonParser.parseString(Files.readString(root)).getAsJsonObject();
            base.addProperty("otherAddon","root-value");
            base.getAsJsonObject("areaData").addProperty("extension",72);
            Files.writeString(root,base.toString());
            var ruleFile = ZombiesConfigPaths.zombiesMapBarrierGroups(server,name);
            Files.createDirectories(ruleFile.getParent());
            String rules = """
                    {"schemaVersion":2,"groups":{"2":{"entries":{"1":{"cost":100}}}}}
                    """;
            Files.writeString(ruleFile,rules);
            // The native default legendary pool is intentionally empty. Use the documented
            // single-pool setup for a playable map and verify that map edits never rewrite it.
            var shopRules = installShopRules(server,name);
            var wall = ZombiesConfigPaths.zombiesMapWeaponWall(server,name);
            var mystery = ZombiesConfigPaths.zombiesMapMysteryBox(server,name);
            var initial = editor.client.read(room);
            var entries = new ArrayList<Element>();
            for (var layer : provider().descriptor().layers()) {
                var pos = p.above(4*entries.size());
                var element = element(layer.id(),"object-"+entries.size(),pos);
                if (layer.section().equals("facilities")) element = change(element,"facing","west");
                switch (layer.id()) {
                    case "barriers" -> element = change(anchored(element,"areaTo",pos.east(2).above(2)),"name","Gate A");
                    case "ammoBoxes" -> element = change(element,"pricesByWeaponLevel","1","25","2","100");
                    case "powerSwitch" -> element = change(element,"cost","70");
                    case "armorStations" -> element = change(change(element,"armorLevel","2"),"buyCost","125");
                    case "sodaMachines" -> element = change(change(element,"buffId","speed_boost"),"cost","300");
                    case "ultimateMachines" -> element = change(element,"requiresPower","false");
                    case "zombieSpawns" -> element = change(element,"weight","2.5");
                }
                entries.add(element);
            }
            for (var element : entries) element.anchors().values().stream().distinct().forEach(editor::prepareEmpty);
            var proposals = entries.stream().map(editor::place).toList();
            for (var proposal : proposals) for (var pair : proposal.hits().entrySet()) {
                var pos = proposal.value().anchors().get(pair.getKey());
                var error = DeploymentPicking.verify(editor.player,pair.getValue(),false);
                h.assertTrue(error.isEmpty() && level.isEmptyBlock(pos),"native hit "+pair.getValue()
                        +" target="+level.getBlockState(pos)+" support="+level.getBlockState(pos.below())+" "+error);
            }
            var all = editor.save(initial,proposals);
            var runtime = map(room);
            var objects = runtime.objects();
            h.assertTrue(all.elements().size()==10 && all.elements().stream().map(Element::layer).distinct().count()==10
                    && reload(level,room).equals(objects) && objects.powerSwitch().orElseThrow().cost()==70
                    && objects.ammoBoxes().get(0).pricesByWeaponLevel().equals(Map.of("1",25,"2",100))
                    && objects.armorStations().get(0).buyCost()==125 && objects.sodaMachines().get(0).cost()==300
                    && !objects.ultimateMachines().get(0).requiresPower() && objects.zombieSpawns().get(0).weight()==2.5,
                    "all ten native rows must be readable from disk and in memory");
            var persisted = JsonParser.parseString(Files.readString(root)).getAsJsonObject();
            h.assertTrue(persisted.get("otherAddon").getAsString().equals("root-value")
                    && persisted.getAsJsonObject("areaData").get("extension").getAsInt()==72
                    && Files.readString(ruleFile).equals(rules) && Files.readString(wall).equals(shopRules.get(wall))
                    && Files.readString(mystery).equals(shopRules.get(mystery)),"opaque metadata and separate rules");
            var placements = ZombiesPurchasableBlockService.placements(objects);
            h.assertTrue(placements.size()==7 && placements.stream().allMatch(e -> ZombiesPurchasableBlockService.matches(level,e)),
                    "all seven world facilities");
            var manifest = root.resolveSibling("deployment/owned.json");
            h.assertTrue(JsonParser.parseString(Files.readString(manifest)).getAsJsonObject().getAsJsonObject("manifest")
                    .getAsJsonArray("claims").size()==7,"durable ownership");
            var ammo = all.elements().stream().filter(e -> e.layer().equals("ammoBoxes")).findFirst().orElseThrow();
            var duplicate = change(ammo,"pricesByWeaponLevel","1","50","1","100");
            var op = UUID.randomUUID();
            var bad = editor.send("save",op,DeploymentDeltaWire.encode(delta(all,List.of(edit(EDIT,duplicate)))));
            h.assertTrue(bad.error().equals("invalid_target") && editor.client.problems(op).stream().anyMatch(i ->
                    i.element().equals(ammo.id()) && i.field().equals("pricesByWeaponLevel")
                    && i.translationKey().endsWith(".error.price") && i.severity()==DeploymentProblem.Severity.ERROR),
                    "duplicate price row is focused on its field "+bad);
            var end = new SpawnPointData(level.dimension(),p.east(4),30f,0f);
            editor.prepareEmpty(end.getPosition());
            h.assertTrue(DeploymentPicking.standing(level,end.getPosition(),null).isEmpty(),
                    "the management end point must have a clear destination");
            var endpoint = EndTeleportService.save(editor.player,room,all.revision(),end);
            h.assertTrue(endpoint.code().equals("saved") && runtime.matchEndTeleportPoint().orElseThrow().equals(end),
                    "complete the map with a management end point "+endpoint);
            installWave(server,name);
            var termination = RoomTerminationService.get(server);
            var messages = new ArrayList<String>();
            var player = actor(h,() -> false,messages);
            try (var queued = new ZombiesWorkbench(h,ToolSource.OFF_HAND)) {
                var current = queued.client.read(room);
                var attempt = delta(current,List.of(edit(EDIT,change(ammo,"pricesByWeaponLevel","3","75"))));
                var ticket = UUID.randomUUID();
                var seq = queued.client.submit("save",ticket,DeploymentDeltaWire.encode(attempt));
                h.assertTrue(queued.client.receipt(ticket,seq).error().equals("queued"),"publish before player admission");
                var join = ModeRoomInteractionService.joinRoom(player,room.encode(),"");
                h.assertTrue(join.success(),"real survivor admission "+join);
                queued.client.flush();
                h.assertTrue(!queued.client.receipt(ticket,seq).success() && map(room)==runtime
                        && runtime.objects().equals(objects),"occupied map cannot receive a queued edit");
                var gate = objects.barriers().get(0);
                var surface = gate.areaTo().below();
                h.assertTrue(level.isEmptyBlock(gate.areaFrom()) && level.getBlockState(surface).is(Blocks.STONE),
                        "startup fixture contains both an open cell and a protected support");
                runtime.startGame();
                h.assertTrue(runtime.isStart && runtime.currentPhase()==ZombiesGamePhase.OPENING_COUNTDOWN,
                        "native startup preflight and starter kit "+runtime.currentPhase()+" "+messages);
                h.assertTrue(level.getBlockState(gate.areaFrom()).is(CodPatternBlockRegister.ZOMBIES_PLAYER_BARRIER.get())
                        && level.getBlockState(surface).is(Blocks.STONE),
                        "starting the round must fill only the unoccupied barrier cells");
                h.assertTrue(player.getInventory().items.stream().anyMatch(stack -> stack.hasTag()
                                && "tacz:glock_17".equals(stack.getTag().getString("GunId"))),
                        "native starter weapon reached survivor inventory");
                h.assertTrue(!queued.client.read(room).blocked().isEmpty(),"active round read only");
                var ended = MapManagementService.forceEnd(server.createCommandSourceStack(),room,termination.generation(room));
                h.assertTrue(ended.outcome()==com.cdp.codpattern.app.match.runtime.termination.ForceEndCoordinator.Outcome.COMPLETED
                        && runtime.currentPhase()==ZombiesGamePhase.WAITING && !termination.hasLease(room),
                        "force end cleanup "+ended);
                h.assertTrue(player.blockPosition().equals(end.getPosition()),"survivor returned to the saved end point");
                h.assertTrue(level.isEmptyBlock(gate.areaFrom()) && level.getBlockState(surface).is(Blocks.STONE)
                        && placements.stream().allMatch(e -> ZombiesPurchasableBlockService.matches(level,e)),
                        "cleanup removes runtime barrier cells and preserves the static layout");
                // A completed round returns online survivors to the waiting room. Keep the occupied
                // guard in force until that survivor leaves through the regular membership service.
                var waiting = queued.client.read(room);
                h.assertTrue(runtime.getMapTeams().hasMembers() && waiting.blocked().equals("occupied"),
                        "waiting survivors keep deployment read-only "+waiting.blocked());
                var departure = ModeRoomInteractionService.leaveRoom(player);
                h.assertTrue(departure.success() && !runtime.getMapTeams().hasMembers(),
                        "last survivor must be able to leave the waiting room "+departure);
            } finally { leave(player); }
            try (var cleanup = new ZombiesWorkbench(h,ToolSource.MAIN_HAND)) {
                var current = cleanup.client.read(room);
                h.assertTrue(current.blocked().isEmpty(),"empty waiting room must be editable "+current.blocked());
                var cleared = cleanup.save(current,current.elements().stream().map(e -> clear(e.layer(),1)).toList());
                h.assertTrue(cleared.elements().isEmpty() && placements.stream().allMatch(e -> level.isEmptyBlock(e.pos())),
                        "remove all ten layers and seven managed blocks");
            }
            System.out.println("PASS ZOMBIES_NATIVE ten layers, seven managed facilities, startup, busy queue, reset and clear "+room);
        }
        h.succeed();
    }
    static Map<java.nio.file.Path,String> installShopRules(net.minecraft.server.MinecraftServer server, String name) throws Exception {
        var wall = ZombiesConfigPaths.zombiesMapWeaponWall(server,name);
        String sale = """
                {"schemaVersion":1,"refreshIntervalWaves":5,
                 "rarityPools":[{"rarityId":"common","initialWeight":100,"weightDeltaPerRefresh":0,
                   "minWeight":0,"maxWeight":100,"price":500,"guns":[{"gunId":"tacz:ak47","weight":1}]}]}
                """;
        Files.createDirectories(wall.getParent());
        Files.writeString(wall,sale);
        var mystery = ZombiesConfigPaths.zombiesMapMysteryBox(server,name);
        String lottery = """
                {"schemaVersion":1,"cost":950,"refreshIntervalWaves":5,
                 "rarityPools":[{"id":"common","initialWeight":100,"weightDeltaPerRefresh":0,
                   "minWeight":0,"maxWeight":100,"guns":[{"gunId":"tacz:glock_17","weight":1}]}]}
                """;
        Files.writeString(mystery,lottery);
        return Map.of(wall,sale,mystery,lottery);
    }

    static void installWave(net.minecraft.server.MinecraftServer server, String name) throws Exception {
        var waves = ZombiesConfigPaths.zombiesMapWaves(server,name);
        Files.createDirectories(waves);
        Files.writeString(waves.resolve("wave_001.json"),"""
                {"wave":1,"maxAlive":1,"mobs":[{"entity":"minecraft:zombie","count":1}]}
                """);
    }
}
