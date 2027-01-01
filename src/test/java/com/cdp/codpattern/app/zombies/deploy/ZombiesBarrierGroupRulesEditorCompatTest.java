package com.cdp.codpattern.app.zombies.deploy;

import com.cdp.codpattern.app.match.model.RoomId;
import com.cdp.codpattern.app.zombies.map.ZombiesMapObjects;
import com.cdp.codpattern.app.zombies.map.ZombiesMapSnapshot;
import com.cdp.codpattern.app.zombies.map.object.*;
import com.cdp.codpattern.config.zombies.ZombiesBarrierGroupsConfig;
import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import static com.cdp.codpattern.app.zombies.deploy.v2.ZombiesNativeEdits.*;
import static com.cdp.codpattern.app.match.deployment.api.DeploymentDescriptor.Action.*;
import java.nio.file.*;
import java.util.*;

public final class ZombiesBarrierGroupRulesEditorCompatTest {
    private static final Path WORKSPACE=Path.of(System.getProperty("codpattern.test.workspace", ".")).toAbsolutePath();
    private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    public static void main(String[] args)throws Exception{
        net.minecraft.SharedConstants.tryDetectVersion();net.minecraft.server.Bootstrap.bootStrap();
        var layer = SCHEMA.layer("barriers");
        var keys=layer.fields().stream().map(f -> f.id()).toList();
        check(keys.containsAll(List.of("group","entryId","name","blocksPlayersOnly"))
                && layer.anchors().keySet().equals(Set.of("areaFrom","areaTo","interactionPos")),"binding and geometry inputs");
        for(String key:List.of("cost","requiredItem","enableSpawnGroups","disableSpawnGroups"))check(!keys.contains(key),"policy input exposed: "+key);
        check(element("barriers","id",BlockPos.ZERO).fields().get("entryId").equals(List.of("1")),"new object default entry 1");
        var legacy=new ZombiesBarrierData("a","A",10,123,true,Level.OVERWORLD,BlockPos.ZERO,BlockPos.ZERO.above(),BlockPos.ZERO,"minecraft:diamond",new ZombiesSpawnGroupChanges(Set.of(99),Set.of()));
        var peer=new ZombiesBarrierData("b","B",10,456,true,Level.OVERWORLD,new BlockPos(3,0,0),new BlockPos(3,1,0),new BlockPos(3,0,0),"",ZombiesSpawnGroupChanges.NONE,2);
        var spawns=List.of(new ZombiesZombieSpawnData("s0",0,1,Level.OVERWORLD,BlockPos.ZERO,0,0),new ZombiesZombieSpawnData("s2",2,1,Level.OVERWORLD,BlockPos.ZERO,0,0));
        var objects=new ZombiesMapObjects(List.of(),spawns,List.of(legacy,peer),List.of(),List.of(),List.of(),Optional.empty(),List.of(),List.of(),List.of(),List.of());
        var base = encode(objects);
        var selected = get(base,"barriers",0);
        check(selected.id().equals("a") && selected.fields().get("entryId").equals(List.of("0"))
                && !selected.fields().containsKey("requiredItem"),"legacy selection remains unselected");
        for(String blocked:List.of("cost","requiredItem","enableSpawnGroups","disableSpawnGroups","spawnGroupChanges"))
            rejects(base, edit(EDIT, change(selected,blocked,"0")));
        var renamed = change(selected,"name","Renamed");
        var unselected = update(base,edit(EDIT,renamed));
        check(decode(unselected).barriers().get(0).entryId()==0,"unselected geometry editable");
        var bound = change(renamed,"entryId","2");
        var changed = update(base,edit(EDIT,bound));
        var first = decode(changed).barriers().get(0);
        check(first.entryId()==2 && first.group()==10,"store selected entry");
        check(first.requiredItem().isEmpty() && !changed.getAsJsonArray("barriers").get(0).getAsJsonObject().has("cost"),
                "no authoritative object policy");
        check(base.getAsJsonArray("barriers").get(1).equals(changed.getAsJsonArray("barriers").get(1)),"no peer policy rewrites");
        var copy = new com.cdp.codpattern.app.match.deployment.api.DeploymentData.Element("copy","barriers","global",
                element("barriers","copy",new BlockPos(8,1,0)).anchors(),0,0,bound.fields());
        var copied = update(changed,edit(ADD,copy));
        var third = decode(copied).barriers().get(2);
        check(third.entryId()==2 && third.group()==10 && !third.objectId().equals("a"),"copy binding with unique identity");
        var undo = update(changed,edit(EDIT,selected));
        check(decode(undo).barriers().get(0).entryId()==0,"undo restores 0");
        check(get(undo,"barriers",0).fields().get("entryId").equals(List.of("0")),"undo fields reflect binding");
        check(update(undo,edit(EDIT,bound)).equals(changed),"redo restores 2");
        var withoutCopy = update(copied,edit(DELETE,copy));
        check(withoutCopy.equals(changed),"undo duplication");
        var redone = decode(update(withoutCopy,edit(ADD,copy)));
        check(redone.barriers().get(2).entryId()==2,"redo duplicate binding");
        var encoded=ZombiesMapObjects.CODEC.codec().encodeStart(JsonOps.INSTANCE,redone).result().orElseThrow();
        var decoded=ZombiesMapObjects.CODEC.codec().parse(JsonOps.INSTANCE,encoded).result().orElseThrow();
        check(decoded.barriers().stream().allMatch(b->b.group()==10 && b.entryId()==2),"save/reload bindings");
        var rulePath=WORKSPACE.resolve("doc/examples/barrier_groups.example.json");
        var rules=ZombiesBarrierGroupsConfig.parse(Files.readString(rulePath),rulePath);
        var moved = decode(update(changed,edit(EDIT,change(bound,"group","20"))));
        check(moved.barriers().get(0).entryId()==2,"changing group never auto-selects another entry");
        check(rules.bindingIssues(moved.barriers(),spawns).stream().anyMatch(i->i.code().key().equals("map.missing_barrier_entry_rules")),"unknown pair blocks startup");
        check(rules.rule(10,1).orElseThrow().cost() == 1000 && rules.rule(10,2).orElseThrow().cost() == 0,
                "summary resolves the exact group/entry pair");
        var mixed=new ZombiesMapObjects(List.of(),spawns,List.of(legacy.withEntryId(1),peer),List.of(),List.of(),List.of(),Optional.empty(),List.of(),List.of(),List.of(),List.of());
        var snapshot=ZombiesMapSnapshot.fromMapObjects(RoomId.of("zombies","entry-snapshot"),"entry-snapshot",false,rules.resolveObjects(mixed));
        check(snapshot.barriers().get(0).cost()==1000 && snapshot.barriers().get(1).cost()==0 && snapshot.barriers().get(1).entryId()==2,"distinct entry prices in snapshot");
        var report=new com.cdp.codpattern.app.zombies.validation.ZombiesMapValidator(com.cdp.codpattern.app.zombies.validation.ZombiesMapValidationProfile.MVP3_FULL_INITIAL).validate(snapshot);
        check(report.issues().stream().noneMatch(i->i.message().contains("cost") && i.message().contains("differs")),"different entry prices not rejected");
        Path basePath=WORKSPACE.resolve("src/main/java/com/cdp/codpattern");
        String validator=Files.readString(basePath.resolve("app/zombies/validation/ZombiesMapValidator.java"));check(!validator.contains("addBarrierGroupPriceIssues("),"old equal-price constraint removed");
        String service=Files.readString(basePath.resolve("app/zombies/deploy/v2/ZombiesEdit.java"));
        check(service.contains("rules.bindingIssues(") && !service.contains("code.startsWith(\"map.missing_\")"),
                "check bindings on incremental saves as well as startup");
        String map=Files.readString(basePath.resolve("compat/fpsmatch/map/zombies/ZombiesMap.java"));
        check(map.contains("this::runtimeBarrierGroupRules") && map.contains("if (objectsFrozen) return frozenBarrierGroupRules;") && map.contains("frozenObjects = frozenBarrierGroupRules.resolveObjects(objects);"),"frozen rules for live checks and previews");
        String interaction=Files.readString(basePath.resolve("app/zombies/service/ZombiesObjectInteractionService.java"));check(interaction.contains("result.value().orElseThrow().entryId()"),"receipt entry reaches message");
        for(String lang:List.of("zh_cn","zh_tw","en_us","ja_jp")){
            var json=JsonParser.parseString(Files.readString(WORKSPACE.resolve("src/main/resources/assets/codpattern_zombies/lang").resolve(lang+".json"))).getAsJsonObject();
            check(json.has("deployment.codpattern_zombies.zombies.entryId") && json.has("deployment.codpattern_zombies.zombies.error.binding") && json.has("hud.codpattern.zombies.barrier.entry_item"),"localization: "+lang);
        }
        System.out.println("PASS V2_EDITOR: bindings, legacy 0, forbidden edits, copy, inverse and forward edits, serialization, pair summaries and frozen-state wiring");
    }
}
