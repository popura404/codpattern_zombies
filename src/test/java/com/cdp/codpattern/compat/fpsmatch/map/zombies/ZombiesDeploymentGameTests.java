package com.cdp.codpattern.compat.fpsmatch.map.zombies;

import com.cdp.codpattern.app.match.ModeModules;
import com.cdp.codpattern.app.match.deployment.DeploymentFacilities;
import com.cdp.codpattern.app.match.deployment.ToolSource;
import com.cdp.codpattern.network.map.DeploymentCommands;
import com.cdp.codpattern.network.map.DeploymentDeltaWire;
import static com.cdp.codpattern.compat.fpsmatch.map.zombies.ZombiesWorkbench.*;
import com.cdp.codpattern.app.match.deployment.api.*;
import com.cdp.codpattern.app.match.deployment.api.DeploymentData.Element;
import com.cdp.codpattern.app.match.deployment.api.DeploymentDelta.Edit;
import com.cdp.codpattern.app.match.deployment.api.DeploymentDelta.Key;
import com.cdp.codpattern.app.match.deployment.api.DeploymentDescriptor.Action;
import com.cdp.codpattern.app.match.management.EndTeleportService;
import com.cdp.codpattern.app.match.management.MapManagementJournal;
import com.cdp.codpattern.app.match.management.MapManagementService;
import com.cdp.codpattern.app.match.management.MapMutationService;
import com.cdp.codpattern.app.match.persistence.ModeMapMutationProvider;
import com.cdp.codpattern.app.match.persistence.ModeMapPersistenceRegistry;
import com.cdp.codpattern.app.match.model.RoomId;
import com.cdp.codpattern.app.match.persistence.MapDefinitionCodec;
import com.cdp.codpattern.compat.fpsmatch.data.zombies.ZombiesMapData.MapData;
import com.cdp.codpattern.config.storage.ServerMapStorage;
import com.google.gson.JsonParser;
import com.phasetranscrystal.fpsmatch.core.FPSMCore;
import com.phasetranscrystal.fpsmatch.core.data.AreaData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.*;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraftforge.gametest.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

@GameTestHolder("codpattern_termination")
@PrefixGameTestTemplate(false)
public final class ZombiesDeploymentGameTests {
    private static DeploymentProvider provider() { return ModeModules.catalog().deploymentProvider("zombies").orElseThrow(); }

    @GameTest(template = "empty", batch = "zombies_deployment")
    public static void nativeIdentityAndFacilities(GameTestHelper helper) {
        var provider = provider();
        var schema = provider.descriptor();
        helper.assertTrue(schema.layers().size() == 10 && provider.resources().orElseThrow().blocks().size() == 28,
                "All native layers and facilities");
        String name = "Z-QA";
        var room = RoomId.of("zombies", name);
        var document = JsonParser.parseString("""
                {"mapName":"Z-QA","levelName":"minecraft:overworld","extra":{"server":42},
                 "areaData":{"Position1":[0,0,0],"Position2":[5000,32,20],"unknown":true},
                 "initialSpawns":[{"dimension":"minecraft:overworld","pos":[1,2,3],"x":11},
                                  {"dimension":"minecraft:overworld","pos":[2,2,3],"x":22}],
                 "weaponWalls":[{"objectId":"wall","pos":[10,2,3],"dimension":"minecraft:overworld","unknown":12}],
                 "windows":[{"objectId":"hidden","dimension":"minecraft:overworld","areaFrom":[4,2,3],"extra":12}]}
                """).getAsJsonObject();
        var decode = provider.resources().orElseThrow().managementLayout().orElseThrow();
        var all = document.deepCopy();
        var kinds = List.of("ammoBoxes", "armorStations", "powerSwitch", "sodaMachines", "ultimateMachines", "mysteryBoxes");
        int index = 0;
        for (String kind : kinds) {
            var row = document.getAsJsonArray("weaponWalls").get(0).getAsJsonObject().deepCopy();
            row.addProperty("objectId", kind);
            row.addProperty("facing", "WEST");
            row.getAsJsonArray("pos").set(0, new com.google.gson.JsonPrimitive(10 + 2 * ++index));
            if (kind.equals("sodaMachines")) row.addProperty("buffId", "double_health");
            if (kind.equals("powerSwitch")) all.add(kind, row);
            else {
                var items = new com.google.gson.JsonArray();
                items.add(row);
                all.add(kind, items);
            }
        }
        var physical = decode.apply(all);
        helper.assertTrue(physical.size() == 7 && physical.stream().filter(placement -> placement.kind().endsWith("_west")).count() == 6
                        && physical.stream().anyMatch(placement -> placement.owner().equals("wall") && placement.kind().endsWith("_north")),
                "native layout covers seven facilities and normalizes old facings");
        all.getAsJsonObject("powerSwitch").addProperty("block", "minecraft:stone");
        boolean refused = false;
        try { decode.apply(all); }
        catch (IllegalArgumentException unknown) { refused = true; }
        helper.assertTrue(refused, "foreign power switch is not a registered facility");
        var data = MapDefinitionCodec.decode(MapData.CODEC, document);
        var map = new ZombiesMap(helper.getLevel(), name, data.areaData());
        try {
            map.applyObjects(data.objects());
            var context = new DeploymentReader.Context(room, "r1", data.levelName(), map);
            var elements = provider.reader().read(context);
            helper.assertTrue(elements.size() == 3, "two survivors and a wall without hidden windows");
            var base = new DeploymentWriter.Base(room, "r1", data.levelName(), document,
                    MapDefinitionCodec.encode(MapData.CODEC, data), elements);
            var old = elements.get(1);
            var moved = new Element(old.id(), old.layer(), old.scope(), Map.of("pos", new BlockPos(5,2,3)),
                    41, 2, old.fields());
            var wall = elements.get(2);
            var rotated = new Element(wall.id(), wall.layer(), wall.scope(), wall.anchors(), 0, 0,
                    Map.of("facing", List.of("east")));
            var candidate = new DeploymentWriter.Candidate(BlockPos.ZERO, new BlockPos(20,32,20),
                    List.of(moved,rotated), Set.of("initialSpawns","weaponWalls"), Set.of());
            var result = provider.writer().orElseThrow().prepare(base,candidate);
            var persisted = result.persisted();
            helper.assertTrue(persisted.getAsJsonArray("initialSpawns").get(0).getAsJsonObject().get("x").getAsInt()==22
                            && persisted.getAsJsonObject("areaData").has("unknown")
                            && persisted.getAsJsonArray("weaponWalls").toString().contains("unknown")
                            && document.get("windows").equals(persisted.get("windows"))
                            && document.get("extra").equals(persisted.get("extra")),
                    "opaque data follows survivor and durable IDs");
            var plan = provider.resources().orElseThrow().prepare(base,candidate,Map.of());
            helper.assertTrue(plan.before().get(0).kind().endsWith("_north") && plan.after().get(0).kind().endsWith("_east"),
                    "facing changes the host material");
            var validation = provider.validator().orElseThrow();
            var issues = validation.validate(result, candidate, DeploymentValidator.Purpose.SAVE);
            helper.assertTrue(issues.isEmpty(), "allow incomplete drafts " + issues);
            helper.assertTrue(!validation.validate(result, candidate, DeploymentValidator.Purpose.START).isEmpty(),
                    "incomplete drafts cannot start");
            var small = new DeploymentWriter.Candidate(new BlockPos(5,1,1), new BlockPos(20,32,20),
                    candidate.elements(), candidate.touchedLayers(), Set.of());
            var cropped = provider.writer().orElseThrow().prepare(base,small);
            helper.assertTrue(!validation.validate(cropped, small, DeploymentValidator.Purpose.SAVE).isEmpty(),
                    "range cannot discard hidden windows");
            var large = new ArrayList<Element>();
            for (int i=0; i<4096; ++i) large.add(new Element("wave-"+i,"zombieSpawns","global",
                    Map.of("pos", new BlockPos(i,4,5)),0,0,Map.of("group",List.of("0"),"weight",List.of("1"))));
            large.addAll(elements);
            var load = new DeploymentWriter.Candidate(BlockPos.ZERO,new BlockPos(5000,32,20),large,
                    Set.of("zombieSpawns"),Set.of());
            long start=System.nanoTime();
            var prepared=provider.writer().orElseThrow().prepare(base,load);
            long rendered=System.nanoTime();
            var errors=validation.validate(prepared,load,DeploymentValidator.Purpose.SAVE);
            long checked=System.nanoTime();
            helper.assertTrue(errors.isEmpty(), "4096 native zombie points");
            var max = new ArrayList<>(large);
            while (max.size() < 8192) {
                int i = max.size();
                max.add(element("zombieSpawns","high-"+i,new BlockPos(i % 4096,7,8)));
            }
            var layout = new DeploymentView(room,"r1",schema.fingerprint(),data.levelName(),
                    BlockPos.ZERO,new BlockPos(5000,32,20),"",max);
            var bytes = com.cdp.codpattern.network.map.DeploymentPayload.encode(layout);
            helper.assertTrue(com.cdp.codpattern.network.map.DeploymentPayload.decode(bytes).equals(layout),
                    "8192 native elements survive the bounded snapshot wire");
            var maximum = new DeploymentWriter.Candidate(layout.first(),layout.second(),layout.elements(),
                    Set.of("zombieSpawns"),Set.of());
            var written = provider.writer().orElseThrow().prepare(base, maximum);
            helper.assertTrue(validation.validate(written,maximum,DeploymentValidator.Purpose.SAVE).isEmpty()
                    && written.persisted().getAsJsonArray("zombieSpawns").size() == 8189,
                    "8192 elements are neither truncated nor reassigned");
            var extra = element("zombieSpawns","too-many",new BlockPos(4000,9,9));
            try {
                var insert = Edit.put(Action.ADD,schema.layer(extra.layer()),extra,Map.of());
                com.cdp.codpattern.app.match.deployment.DeploymentBatch.apply(schema,layout,delta(layout,List.of(insert)),
                        (layer,previous,edit) -> {});
                throw new AssertionError("8193 visible elements");
            } catch (com.cdp.codpattern.app.match.deployment.DeploymentBatch.Rejected rejected) {
                helper.assertTrue(rejected.problem().code().equals("too_large"),"specific element limit");
            }
            System.out.println("ZOMBIES_MAX_LAYOUT count=8192 bytes="+bytes.length+" refused=8193");
            System.out.println("ZOMBIES_PROFILE 4096 points writer_ms="+(rendered-start)/1e6+" validator_ms="+(checked-rendered)/1e6);
            helper.succeed();
        } finally {
            map.getMapTeams().retireCreatedScoreboardTeams();
        }
    }

    @GameTest(template = "empty", batch = "zombies_publication", timeoutTicks = 300)
    public static void publishAndRejectStale(GameTestHelper helper) throws Exception {
        publishFacility(helper, false);
    }

    @GameTest(template = "empty", batch = "zombies_recovery", timeoutTicks = 300)
    public static void managedFacilityArchiveRecovery(GameTestHelper helper) throws Exception {
        if ("resume".equals(System.getProperty("codpattern.zombies.archiveStage"))) {
            verifyRestart(helper);
            return;
        }
        publishFacility(helper, true);
    }

    private static void publishFacility(GameTestHelper helper, boolean recovery) throws Exception {
        var level = helper.getLevel();
        var room = RoomId.of("zombies","Z-Publish-" + UUID.randomUUID().toString().substring(0,6));
        // Keep the restart probe outside the empty structure that GameTest clears on each launch.
        int z = recovery && "stage".equals(System.getProperty("codpattern.zombies.archiveStage")) ? 12 : 1;
        var p = helper.absolutePos(new BlockPos(1,2,z));
        var map = new ZombiesMap(level, room.mapName(), new AreaData(p.offset(-4,-2,-4), p.offset(8,8,8)));
        EndTeleportService.registerAndSaveNew(level.getServer(), map);
        for (Direction d : Direction.values()) level.setBlockAndUpdate(p.relative(d), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(p, Blocks.AIR.defaultBlockState());
        try (var editor = new ZombiesWorkbench(helper,ToolSource.MAIN_HAND);
             var other = new ZombiesWorkbench(helper,ToolSource.OFF_HAND)) {
            var view = editor.client.read(room);
            helper.assertTrue(view.blocked().isEmpty() && view.equals(other.client.read(room)), "same edit baseline " + view.blocked());
            var wall = change(element("weaponWalls","wall-test",p),"facing","east");
            var batch = delta(view, List.of(editor.place(wall)));
            var op = UUID.randomUUID();
            var race = UUID.randomUUID();
            var bytes = DeploymentDeltaWire.encode(batch);
            long seq = editor.client.submit("save",op,bytes);
            long seq2 = other.client.submit("save",race,bytes);
            helper.assertTrue("queued".equals(editor.client.receipt(op,seq).error())
                            && "queued".equals(other.client.receipt(race,seq2).error()),"both editors queued");
            editor.client.flush();
            var result = editor.client.receipt(op,seq);
            if (!result.success()) throw new AssertionError("publication " + result + " " + editor.client.problems(op));
            helper.assertTrue(level.getBlockState(p).getValue(BlockStateProperties.HORIZONTAL_FACING)==Direction.EAST,
                    "host placed facility");
            helper.assertTrue(editor.client.save(op,batch).equals(result),"duplicate receipt");
            helper.assertTrue("replay".equals(editor.client.save(op,delta(view,List.of())).error()),"same operation different payload");
            other.client.flush();
            var stale = other.client.receipt(race,seq2);
            helper.assertTrue("stale".equals(stale.error()), "other editor stale " + stale);
            var actual = map(room);
            var file = ServerMapStorage.get(level.getServer()).paths().map("zombies",room.mapName()).resolve("map.json");
            var value = MapDefinitionCodec.decode(MapData.CODEC,JsonParser.parseString(Files.readString(file)).getAsJsonObject());
            helper.assertTrue(actual!=map && actual.objects().equals(value.objects()) &&
                    actual.objects().weaponWalls().size()==1, "published runtime equals persisted");
            if (recovery) {
                exerciseArchiveRecovery(helper, actual, room, p, false);
                if ("stage".equals(System.getProperty("codpattern.zombies.archiveStage")))
                    stageReplacedArchive(helper,p.east(5));
            } else {
                var current = editor.client.read(room);
                var stack = editor.player.getMainHandItem();
                stack.getOrCreateTag().putString("old-extra","keep");
                var rotated = change(current.elements().get(0),"facing","south");
                var rotation = editor.submit(delta(current,List.of(edit(Action.EDIT,rotated))));
                helper.assertTrue(rotation.success() && level.getBlockState(p).getValue(BlockStateProperties.HORIZONTAL_FACING)==Direction.SOUTH,
                        "rotate owned facility " + rotation);
                helper.assertTrue(stack.getTag().getString("old-extra").equals("keep"),"unrelated tool NBT is preserved");
                exerciseFacilityManagement(helper,room,p);
            }
        }
        System.out.println("PASS ZOMBIES_CONCURRENT two queued admins, replay, conflict, management recovery=" + recovery);
        helper.succeed();
    }

    private static void exerciseFacilityManagement(GameTestHelper helper, RoomId room, BlockPos pos)
            throws Exception {
        var level = helper.getLevel();
        var server = level.getServer();
        var storage = ServerMapStorage.get(server);
        var root = storage.paths().map("zombies", room.mapName());
        var target = RoomId.of("zombies", room.mapName() + "-new");
        var destination = storage.paths().map("zombies", target.mapName());
        var sourceManifest = root.resolve("deployment/owned.json");
        var text = Files.readString(sourceManifest);
        var facility = level.getBlockState(pos);
        var detail = MapManagementService.detail(server, room).orElseThrow();
        helper.assertTrue(detail.summary().canRename() && detail.summary().canDelete(),
                "managed room available " + detail.summary());
        var bad = JsonParser.parseString(text).getAsJsonObject();
        bad.getAsJsonObject("manifest").getAsJsonObject("room").addProperty("mapName", target.mapName());
        Files.writeString(sourceManifest, bad.toString());
        var conflict = MapMutationService.rename(server, room, MapManagementService.revision(server, room), target.mapName());
        helper.assertTrue(conflict.outcome() == MapMutationService.Outcome.FAILED && !Files.exists(destination)
                        && Files.readString(sourceManifest).equals(bad.toString()) && level.getBlockState(pos).equals(facility),
                "stale ownership must not be rebound " + conflict);
        Files.writeString(sourceManifest, text);
        var rules = root.resolve("deployment/other.json");
        Files.writeString(rules, "{\"external\":98}");
        var original = JsonParser.parseString(Files.readString(root.resolve("map.json"))).getAsJsonObject();
        original.getAsJsonArray("weaponWalls").get(0).getAsJsonObject().addProperty("extension", 17);
        Files.writeString(root.resolve("map.json"), original.toString());
        recoverInterruptedRename(helper,room,target,pos,root,destination);
        var renamed = MapMutationService.rename(server, room, MapManagementService.revision(server, room), target.mapName());
        helper.assertTrue(renamed.outcome() == MapMutationService.Outcome.RENAMED && !Files.exists(root)
                        && Files.readString(destination.resolve("deployment/other.json")).equals("{\"external\":98}")
                        && level.getBlockState(pos).equals(facility), "rename retains the world and unrelated files " + renamed);
        var data = JsonParser.parseString(Files.readString(destination.resolve("map.json"))).getAsJsonObject();
        var manifest = JsonParser.parseString(Files.readString(destination.resolve("deployment/owned.json")))
                .getAsJsonObject().getAsJsonObject("manifest");
        helper.assertTrue(manifest.getAsJsonObject("room").get("mapName").getAsString().equals(target.mapName())
                        && manifest.getAsJsonArray("claims").equals(JsonParser.parseString(text).getAsJsonObject()
                                .getAsJsonObject("manifest").getAsJsonArray("claims"))
                        && data.getAsJsonArray("weaponWalls").equals(original.getAsJsonArray("weaponWalls")),
                "renamed ownership preserves native IDs and opaque fields");
        String revision = MapManagementService.revision(server, target);
        level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
        var denied = MapMutationService.delete(server, target, revision);
        helper.assertTrue(denied.outcome() == MapMutationService.Outcome.FAILED && level.getBlockState(pos).is(Blocks.STONE)
                        && revision.equals(MapManagementService.revision(server, target)),
                "delete leaves third-party edits untouched " + denied);
        level.setBlockAndUpdate(pos, facility);
        var replay = MapMutationService.delete(server,target,revision);
        helper.assertTrue(replay.outcome()==MapMutationService.Outcome.FAILED && level.getBlockState(pos).equals(facility)
                && revision.equals(MapManagementService.revision(server,target)),"a same-image replacement is still foreign");
        // Only the fixture owner removes the replacement. Rebuild the missing block through the authorized workbench.
        level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());
        try (var operator = new ZombiesWorkbench(helper,ToolSource.KEY)) {
            var view = operator.client.read(target);
            var wall = view.elements().stream().filter(e -> e.layer().equals("weaponWalls")).findFirst().orElseThrow();
            var repaired = operator.save(view,List.of(edit(Action.REPAIR,wall)));
            helper.assertTrue(level.getBlockState(pos).equals(facility) && reload(level,target).equals(map(target).objects()),
                    "explicit repair reestablishes the registered facility");
            revision = repaired.revision();
        }
        var removed = MapMutationService.delete(server, target, revision);
        helper.assertTrue(removed.outcome() == MapMutationService.Outcome.DELETED
                        && !Files.exists(destination) && level.getBlockState(pos).isAir()
                        && FPSMCore.getInstance().getMapByTypeWithName("zombies", target.mapName()).isEmpty()
                        && !storage.blocked("zombies"),
                "archive clears the exact owned image " + removed);
    }

    /** Interrupt a real journal between the source move and the catalog swap, then recover twice. */
    private static void recoverInterruptedRename(GameTestHelper helper, RoomId room, RoomId target, BlockPos pos,
                                                 Path root, Path destination) throws java.io.IOException {
        var level = helper.getLevel();
        var server = level.getServer();
        var storage = ServerMapStorage.get(server);
        var original = map(room);
        var provider = (ModeMapMutationProvider) ModeMapPersistenceRegistry.find(room.gameType()).orElseThrow();
        var files = new LinkedHashMap<String,byte[]>();
        try (var walk = Files.walk(root)) {
            for (Path p : walk.filter(Files::isRegularFile).sorted().toList())
                files.put(root.relativize(p).toString(),Files.readAllBytes(p));
        }
        var layout = DeploymentFacilities.prepare(level,room,target,root,provider.captureDefinition(original));
        var journal = new MapManagementJournal(server,storage);
        var op = journal.prepareRename(room.gameType(),room.mapName(),target.mapName(),List.copyOf(files.keySet()),
                original.getMapTeams().createdScoreboardTeamNames(),layout.approval());
        var staged = journal.createRenameDestination(op);
        var backup = Path.of(op.backup).toAbsolutePath().normalize();
        helper.assertTrue(staged.equals(destination) && !staged.equals(root)
                        && backup.startsWith(storage.paths().metadata().toAbsolutePath().normalize())
                        && Files.notExists(backup),"isolated reservation before simulated rename");
        for (var file : files.keySet()) {
            var path = staged.resolve(file);
            Files.createDirectories(path.getParent());
            Files.copy(root.resolve(file),path);
        }
        var data = JsonParser.parseString(Files.readString(root.resolve("map.json"))).getAsJsonObject();
        Files.writeString(staged.resolve("map.json"),MapDefinitionCodec.withName(data,target.mapName()).toString());
        layout.stage(staged);
        var block = level.getBlockState(pos);
        Files.createDirectories(backup.getParent());
        Files.move(root,backup);
        DeploymentFacilities.verifyRename(server,room,target,backup,staged,layout.approval());
        helper.assertTrue(journal.read(op).state.equals("PREPARED") && Files.notExists(root),
                "interrupt only after the rename and ownership images are staged");
        for (int attempt=0;attempt<2;attempt++) {
            new MapManagementJournal(server,storage).recoverAll();
            helper.assertTrue(!storage.blocked("zombies") && Files.notExists(backup) && Files.notExists(destination)
                    && Files.notExists(storage.paths().metadata().resolve("management/"+op.id+".json"))
                    && map(room)==original && FPSMCore.getInstance().getMapByTypeWithName("zombies",target.mapName()).isEmpty()
                    && level.getBlockState(pos).equals(block),"PREPARED rename restores the source identity");
            for (var file : files.entrySet()) {
                helper.assertTrue(Arrays.equals(file.getValue(),Files.readAllBytes(root.resolve(file.getKey()))),
                        "rollback restores the exact source bytes "+file.getKey());
            }
        }
        System.out.println("PASS ZOMBIES_RENAME_PREPARED "+op.id+" files="+files.size()+" recoveries=2");
    }

    private static final Path RESTART_PROOF = Path.of("zombies-archive-test.properties");
    private static final Path REPLACED_PROOF = Path.of("zombies-archive-replaced.properties");

    /** Keep the clean archive independent from the one challenged by a matching foreign replacement. */
    private static void stageReplacedArchive(GameTestHelper helper, BlockPos pos) throws Exception {
        var level = helper.getLevel();
        var room = RoomId.of("zombies","Z-Replaced-"+UUID.randomUUID().toString().substring(0,6));
        var source = new ZombiesMap(level,room.mapName(),new AreaData(pos.offset(-2,-2,-2),pos.offset(3,3,3)));
        EndTeleportService.registerAndSaveNew(level.getServer(),source);
        for (Direction d : Direction.values()) level.setBlockAndUpdate(pos.relative(d),Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState());
        try (var editor = new ZombiesWorkbench(helper,ToolSource.KEY)) {
            var opened = editor.client.read(room);
            var wall = change(element("weaponWalls","replacement-test",pos),"facing","west");
            editor.save(opened,List.of(editor.place(wall)));
        }
        exerciseArchiveRecovery(helper,map(room),room,pos,true);
    }

    private record ArchiveEvidence(RoomId room, UUID id, BlockPos pos) {}

    private static ArchiveEvidence readArchiveEvidence(GameTestHelper helper, Path record) throws java.io.IOException {
        var proof = new Properties();
        try (var stream = Files.newInputStream(record)) { proof.load(stream); }
        var storage = ServerMapStorage.get(helper.getLevel().getServer());
        var manifest = Path.of(proof.getProperty("manifest"));
        helper.assertTrue(manifest.startsWith(storage.paths().metadata().resolve("trash"))
                        && proof.getProperty("digest").equals(com.cdp.codpattern.config.storage.StorageFiles.digest(manifest)),
                "restart requires the same verified archive "+record);
        return new ArchiveEvidence(RoomId.of("zombies",proof.getProperty("room")),
                UUID.fromString(proof.getProperty("id")),BlockPos.of(Long.parseLong(proof.getProperty("pos"))));
    }

    /** Both committed decisions must be resolved by the server's startup recovery, including a second cold boot. */
    private static void verifyRestart(GameTestHelper helper) throws java.io.IOException {
        var clean = readArchiveEvidence(helper,RESTART_PROOF);
        var replaced = readArchiveEvidence(helper,REPLACED_PROOF);
        helper.assertTrue(!clean.id().equals(replaced.id()) && !clean.room().equals(replaced.room())
                && !clean.pos().equals(replaced.pos()),"independent archive decisions");
        var storage = ServerMapStorage.get(helper.getLevel().getServer());
        helper.succeedWhen(() -> {
            for (var probe : List.of(clean,replaced)) {
                var room = probe.room();
                var source = storage.paths().map(room.gameType(),room.mapName());
                helper.assertTrue(!storage.blocked("zombies")
                                && !Files.exists(storage.paths().metadata().resolve("management/"+probe.id()+".json"))
                                && !Files.exists(source)
                                && FPSMCore.getInstance().getMapByTypeWithName(room.gameType(),room.mapName()).isEmpty()
                                && helper.getLevel().getBlockState(probe.pos()).isAir(),
                        "restart must complete journal, release hold and clear archived facility "+room);
            }
            for (var probe : List.of(clean,replaced))
                System.out.println("ZOMBIES_ARCHIVE_RESUMED "+probe.id()+" "+probe.room()+" "+probe.pos());
        });
    }

    private static void exerciseArchiveRecovery(GameTestHelper helper, ZombiesMap map, RoomId room, BlockPos pos,
                                                boolean replacementProbe) throws java.io.IOException {
        var level = helper.getLevel();
        var server = level.getServer();
        var storage = ServerMapStorage.get(server);
        var root = storage.paths().map("zombies", room.mapName());
        var manifest = root.resolve("deployment/owned.json");
        var original = Files.readString(manifest);
        var image = level.getBlockState(pos);
        var provider = (ModeMapMutationProvider) ModeMapPersistenceRegistry.find(room.gameType()).orElseThrow();
        var journal = new MapManagementJournal(server, storage);
        var approval = DeploymentFacilities.prepare(level, room, null, root, provider.captureDefinition(map)).approval();
        // PREPARED is exercised before staging the first COMMITTED record. Running global recovery
        // in the second fixture would prematurely finish the independent clean record.
        for (boolean commit : replacementProbe ? new boolean[]{true} : new boolean[]{false,true}) {
            var receipt = storage.migration().prepareArchive(room.gameType(), room.mapName());
            var archive = java.nio.file.Path.of(receipt.target());
            var op = journal.prepareDelete(room.gameType(), room.mapName(), receipt,
                    map.getMapTeams().createdScoreboardTeamNames(), null, approval);
            storage.migration().archive(receipt);
            if (commit) {
                helper.assertTrue(FPSMCore.getInstance().unregisterMap(map), "unregister before commit");
                journal.commit(op);
                provider.retire(map);
                helper.assertTrue(level.getBlockState(pos).equals(image), "no world edits before journal recovery");
                boolean stage = "stage".equals(System.getProperty("codpattern.zombies.archiveStage"));
                if (!stage || replacementProbe) {
                    // A substituted block after the decision must not be accepted as the old or new image.
                    level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState());
                    boolean rejected = false;
                    try { journal.finishCommitted(journal.read(op)); }
                    catch (java.io.IOException changed) { rejected = true; }
                    helper.assertTrue(rejected && level.getBlockState(pos).is(Blocks.STONE)
                                    && journal.read(op).state.equals("COMMITTED"), "preserve unresolved committed record");
                    level.setBlockAndUpdate(pos, image);
                    boolean replacementRejected = false;
                    try { journal.finishCommitted(journal.read(op)); }
                    catch (java.io.IOException changed) { replacementRejected = true; }
                    helper.assertTrue(replacementRejected && level.getBlockState(pos).equals(image)
                                    && journal.read(op).state.equals("COMMITTED"),
                            "matching replacement cannot impersonate a managed block during committed recovery");
                    // The foreign owner takes the replacement away. Recovery now sees the committed air image.
                    helper.assertTrue(level.setBlockAndUpdate(pos,Blocks.AIR.defaultBlockState())
                            && journal.read(op).state.equals("COMMITTED") && level.isEmptyBlock(pos),
                            "owner cleared the replacement without altering the pending decision");
                    System.out.println("PASS ZOMBIES_ARCHIVE_REPLACED pending="+op.id+" denied=stone+replay owner=air");
                }
                if (stage) {
                    var proof = new java.util.Properties();
                    proof.setProperty("room", room.mapName());
                    proof.setProperty("id", op.id);
                    proof.setProperty("manifest", archive.resolve("deployment/owned.json").toString());
                    proof.setProperty("digest", approval.source());
                    proof.setProperty("pos", Long.toString(pos.asLong()));
                    try (var stream = Files.newOutputStream(replacementProbe ? REPLACED_PROOF : RESTART_PROOF, java.nio.file.StandardOpenOption.CREATE_NEW)) {
                        proof.store(stream, "Isolated GameTest probe");
                    }
                    System.out.println("ZOMBIES_ARCHIVE_STAGED " + op.id + " " + room + " " + pos + " " + level.getBlockState(pos));
                    return;
                }
            }
            new MapManagementJournal(server, storage).recoverAll();
            helper.assertTrue(!storage.blocked("zombies")
                            && !Files.exists(storage.paths().metadata().resolve("management/" + op.id + ".json")),
                    "restart path releases managed identity and journal");
            if (commit) {
                helper.assertTrue(!Files.exists(root) && Files.readString(archive.resolve("deployment/owned.json")).equals(original)
                                && level.getBlockState(pos).isAir(), "committed recovery removes owned facility after archive");
            } else {
                helper.assertTrue(Files.readString(manifest).equals(original) && !Files.exists(archive)
                                && level.getBlockState(pos).equals(image), "prepared recovery restores identity and image");
            }
        }
        new MapManagementJournal(server, storage).recoverAll();
        helper.assertTrue(level.getBlockState(pos).isAir() && !storage.blocked("zombies"), "second recovery is idempotent");
    }
}
