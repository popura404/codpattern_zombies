package com.cdp.codpattern.compat.fpsmatch.map.zombies;

import com.cdp.codpattern.app.match.ModeModules;
import com.cdp.codpattern.app.match.deployment.DeploymentResult;
import com.cdp.codpattern.app.match.deployment.api.*;
import com.cdp.codpattern.app.match.deployment.api.DeploymentData.Element;
import com.cdp.codpattern.app.match.deployment.api.DeploymentDelta.Edit;
import com.cdp.codpattern.app.match.deployment.api.DeploymentDelta.Key;
import com.cdp.codpattern.app.match.deployment.api.DeploymentDescriptor.Action;
import com.cdp.codpattern.app.match.management.EndTeleportService;
import com.cdp.codpattern.app.match.model.RoomId;
import com.cdp.codpattern.app.match.persistence.MapDefinitionCodec;
import com.cdp.codpattern.app.zombies.bootstrap.ZombiesItemRegister;
import com.cdp.codpattern.app.zombies.deploy.*;
import com.phasetranscrystal.fpsmatch.common.item.zombies.ZombiesDeployTool;
import com.phasetranscrystal.fpsmatch.common.item.tool.ToolInteractionHit;
import com.cdp.codpattern.compat.fpsmatch.data.zombies.ZombiesMapData.MapData;
import com.cdp.codpattern.config.storage.ServerMapStorage;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.phasetranscrystal.fpsmatch.core.FPSMCore;
import com.phasetranscrystal.fpsmatch.core.data.AreaData;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.*;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraftforge.gametest.*;

import java.nio.file.Files;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;

@GameTestHolder("codpattern_termination")
@PrefixGameTestTemplate(false)
public final class ZombiesDeploymentGameTests {
    private static final ResourceLocation TOOL = ResourceLocation.parse("codpattern_zombies:deploy");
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
            System.out.println("ZOMBIES_PROFILE 4096 points writer_ms="+(rendered-start)/1e6+" validator_ms="+(checked-rendered)/1e6);
            helper.succeed();
        } finally {
            map.getMapTeams().retireCreatedScoreboardTeams();
        }
    }

    private static ServerPlayer admin(GameTestHelper helper) {
        var level = helper.getLevel();
        var player = new ServerPlayer(level.getServer(),level,new GameProfile(UUID.randomUUID(),"qa-zombies")) {
            @Override public boolean hasPermissions(int n) { return n <= 2; }
        };
        ZombiesTestPlayers.connect(player);
        player.setItemInHand(InteractionHand.MAIN_HAND,new ItemStack(ZombiesItemRegister.ZOMBIES_DEPLOY_TOOL.get()));
        return player;
    }

    @GameTest(template = "empty", batch = "zombies_publication", timeoutTicks = 300)
    public static void publishAndRejectStale(GameTestHelper helper) throws Exception {
        var level = helper.getLevel();
        var room = RoomId.of("zombies","Z-Publish-" + UUID.randomUUID().toString().substring(0,6));
        var p = helper.absolutePos(new BlockPos(1,2,1));
        var map = new ZombiesMap(level, room.mapName(), new AreaData(p.offset(-4,-2,-4), p.offset(8,8,8)));
        EndTeleportService.registerAndSaveNew(level.getServer(), map);
        var editor = admin(helper);
        var other = admin(helper);
        editor.moveTo(p.getX() + 3.5, p.getY(), p.getZ() + .5,0,0);
        level.addNewPlayer(editor);
        var a = DeploymentAccess.open(editor, TOOL, InteractionHand.MAIN_HAND).orElseThrow();
        var b = DeploymentAccess.open(other, TOOL, InteractionHand.MAIN_HAND).orElseThrow();
        var view = DeploymentAccess.read(editor,a,room);
        helper.assertTrue(view.blocked().isEmpty() && view.equals(DeploymentAccess.read(other,b,room)), "same edit baseline " + view.blocked());
        for (Direction d : Direction.values()) level.setBlockAndUpdate(p.relative(d), Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(p, Blocks.AIR.defaultBlockState());
        var layer = provider().descriptor().layer("weaponWalls");
        var wall = new Element("wall-test",layer.id(),"global",Map.of("pos",p,"interactionPos",p),0,0,
                Map.of("facing",List.of("east")));
        var proofs = new HashMap<String, UUID>();
        for (String key : layer.anchors().keySet())
            proofs.put(key, DeploymentAccess.toolPoint(editor,a,room,layer.id(),key,p).proof());
        var add = new Edit(Action.ADD,Key.of(layer,wall),wall,"",-1,Map.of(),proofs);
        var batch = new DeploymentDelta(room,view.revision(),view.fingerprint(),null,List.of(add));
        var op = UUID.randomUUID();
        var answer = new AtomicReference<DeploymentResult>();
        var stale = new AtomicReference<DeploymentResult>();
        var submitted = DeploymentAccess.save(editor,a,op,batch,answer::set);
        helper.assertTrue("queued".equals(submitted.error()), "queued " + submitted.error());
        helper.runAfterDelay(8, () -> {
            var result = answer.get();
            helper.assertTrue(result != null && result.success(), "published " + result + " " + DeploymentAccess.problems(editor,a,op));
            helper.assertTrue(level.getBlockState(p).getValue(BlockStateProperties.HORIZONTAL_FACING)==Direction.EAST,
                    "host placed facility");
            helper.assertTrue(DeploymentAccess.save(editor,a,op,batch).equals(result),"duplicate receipt");
            var empty = new DeploymentDelta(room,view.revision(),view.fingerprint(),null,List.of());
            DeploymentAccess.save(other,b,UUID.randomUUID(),empty,stale::set);
        });
        helper.runAfterDelay(18, () -> {
            try {
                helper.assertTrue(stale.get()!=null && "stale".equals(stale.get().error()), "other editor stale " + stale.get());
                var actual = (ZombiesMap) FPSMCore.getInstance().getMapByTypeWithName("zombies",room.mapName()).orElseThrow();
                var file = ServerMapStorage.get(level.getServer()).paths().map("zombies",room.mapName()).resolve("map.json");
                var value = MapDefinitionCodec.decode(MapData.CODEC,JsonParser.parseString(Files.readString(file)).getAsJsonObject());
                helper.assertTrue(actual!=map && actual.objects().equals(value.objects()) &&
                        actual.objects().weaponWalls().size()==1, "published runtime equals persisted");
                DeploymentAccess.close(editor,a);
                DeploymentAccess.close(other,b);
                exerciseDedicatedTool(helper,editor,room,p);
            } catch (java.io.IOException failure) {
                throw new IllegalStateException(failure);
            }
        });
    }

    private static void exerciseDedicatedTool(GameTestHelper helper, ServerPlayer editor, RoomId room, BlockPos pos) {
        var stack = editor.getMainHandItem();
        stack.getOrCreateTag().putString("old-extra","keep");
        var service = ZombiesDeployToolService.instance();
        var draft = new ZombiesDeployDraft(room.mapName(), ZombiesDeployFieldSchema.WEAPON_WALL,
                0,ZombiesDeployFieldSchema.PROFILE_MVP3,Map.of());
        service.snapshot(editor,stack,draft,"","ok","");
        var staged = service.setField(editor,stack,draft,"facing","south");
        helper.assertTrue(staged.success(),"stage rotation " + staged.code());
        var answer = new AtomicReference<ZombiesDeployServiceResult<ZombiesDeploySnapshot>>();
        var queued = service.submit(editor, stack, ZombiesDeployTool.getDraft(stack),false,answer::set);
        helper.assertTrue(queued.code().equals("queued") && !queued.success() && service.pending(editor),
                "bound tool uses receipt " + queued.code());
        helper.runAfterDelay(7, () -> {
            var saved = answer.get();
            helper.assertTrue(saved!=null && saved.success() && !service.pending(editor),
                    "dedicated tool receipt " + (saved == null ? "none" : saved.code()));
            helper.assertTrue(helper.getLevel().getBlockState(pos).getValue(BlockStateProperties.HORIZONTAL_FACING)==Direction.SOUTH,
                    "dedicated tool rotates owned facility");
            helper.assertTrue(stack.getTag().getString("old-extra").equals("keep"),"legacy tool NBT");
            var result = service.submit(editor,stack,draft.withMapDraft("fake",BlockPos.ZERO,new BlockPos(3,3,3)),
                    true, ignored -> {});
            helper.assertTrue(!result.success() && result.code().equals("capture"), "forged corners rejected");
            var bridge = com.cdp.codpattern.app.zombies.ZombiesModeModule.INSTANCE.deploymentTool();
            var first = pos.offset(-2,0,-2);
            var second = pos.offset(2,3,2);
            for (var corner : List.of(first,second)) {
                helper.getLevel().setBlockAndUpdate(corner,Blocks.STONE.defaultBlockState());
                helper.getLevel().setBlockAndUpdate(corner.above(),Blocks.AIR.defaultBlockState());
                helper.getLevel().setBlockAndUpdate(corner.above(2),Blocks.AIR.defaultBlockState());
                editor.moveTo(corner.getX()+.5,corner.getY()+1,corner.getZ()+.5,0,90);
                var captured = bridge.capture(editor,stack,ToolInteractionHit.fromClicked(corner,Direction.UP),
                        first.equals(corner));
                helper.assertTrue(corner.equals(captured),"authoritative corner");
            }
            var name = "Z-Created-" + UUID.randomUUID().toString().substring(0,6);
            var request = ZombiesDeployDraft.empty().withMapDraft(name,first,second);
            answer.set(null);
            var creating = service.submit(editor,stack,request,true,answer::set);
            helper.assertTrue(creating.code().equals("queued"),"bound creation " + creating.code());
            helper.runAfterDelay(8,() -> {
                var receipt = answer.get();
                helper.assertTrue(receipt != null && receipt.success() &&
                        FPSMCore.getInstance().getMapByTypeWithName("zombies",name).isPresent(),
                        "map created through host queue " + (receipt == null ? "none" : receipt.code()));
                service.clear(editor);
                helper.getLevel().removePlayerImmediately(editor, Entity.RemovalReason.DISCARDED);
                helper.succeed();
            });
        });
    }
}
