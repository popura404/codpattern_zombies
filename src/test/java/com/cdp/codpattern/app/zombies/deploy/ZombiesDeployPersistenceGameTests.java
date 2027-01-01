package com.cdp.codpattern.app.zombies.deploy;

import com.cdp.codpattern.CodPatternConstants;
import com.cdp.codpattern.app.match.deployment.ToolSource;
import com.cdp.codpattern.app.match.deployment.api.*;
import com.cdp.codpattern.app.match.deployment.api.DeploymentData.Element;
import com.cdp.codpattern.app.match.deployment.api.DeploymentDelta.Edit;
import com.cdp.codpattern.compat.fpsmatch.map.zombies.ZombiesWorkbench;
import com.cdp.codpattern.config.zombies.ZombiesConfigPaths;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.nio.file.Files;
import java.util.*;

import static com.cdp.codpattern.app.match.deployment.api.DeploymentDescriptor.Action.*;
import static com.cdp.codpattern.compat.fpsmatch.map.zombies.ZombiesWorkbench.*;

@GameTestHolder(CodPatternConstants.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ZombiesDeployPersistenceGameTests {
    @GameTest(template = "empty", batch = "zombies_deploy", timeoutTicks = 200, required = true)
    public static void invalidMapsSaveAndHistorySurvivesSave(GameTestHelper helper) throws Exception {
        var origin = helper.absolutePos(new BlockPos(0,6,0));
        String name = "incomplete-" + UUID.randomUUID().toString().substring(0,8);
        try (var editor = new ZombiesWorkbench(helper,ToolSource.KEY)) {
            var room = editor.create(name,origin.offset(-2,-2,-2),origin.offset(3,12,3));
            var view = editor.client.read(room);
            var initial = element("initialSpawns","temporary",origin);
            var saved = editor.save(view,List.of(editor.place(initial)));
            var after = saved.elements().get(0);
            check(after.layer().equals(initial.layer()) && after.anchors().equals(initial.anchors())
                    && after.id().startsWith("survivor-"),"first save and projection");
            check(!provider().validator().isEmpty() && !saved.revision().equals(view.revision()),"incomplete map revision");
            var moved = anchored(after,"pos",origin.east());
            var changed = editor.save(saved,List.of(editor.place(after,moved)));
            var file = file(editor.level,room);
            String latest = Files.readString(file);
            check(!changed.revision().equals(saved.revision()) && !latest.contains("survivor-"),"anonymous saved position");
            check(reload(editor.level,room).initialSpawns().get(0).pos().equals(origin.east()),"selected layer on disk");
            try (var other = new ZombiesWorkbench(helper,ToolSource.MAIN_HAND)) {
                var outdated = other.submit(delta(saved,List.of(edit(DELETE,after))));
                check(outdated.error().equals("stale") && Files.readString(file).equals(latest),"old inverse rejected " + outdated);
                var current = other.client.read(room);
                var at = current.elements().get(0);
                var inverse = anchored(at,"pos",origin);
                var undone = other.save(current,List.of(other.place(at,inverse)));
                check(undone.elements().get(0).anchors().equals(after.anchors()),"inverse restores position");
                var back = undone.elements().get(0);
                var redone = other.save(undone,List.of(other.place(back,anchored(back,"pos",origin.east()))));
                check(redone.elements().get(0).anchors().equals(moved.anchors()) && Files.readString(file).equals(latest),
                        "repeat action restores last saved fields");
            }
            try (var reopened = new ZombiesWorkbench(helper,ToolSource.OFF_HAND)) {
                var current = reopened.client.read(room);
                var entry = current.elements().get(0);
                var malformed = reopened.submit(delta(current,List.of(edit(EDIT,change(entry,"group","bad")))));
                check(!malformed.success() && Files.readString(file).equals(latest),"malformed field cannot publish");
                var local = delta(current,List.of(edit(DELETE,entry)));
                check(local.edits().size()==1 && reopened.client.read(room).equals(current),"discard keeps last save");
                var unchanged = reopened.submit(delta(current,List.of()));
                check(Files.readString(file).equals(latest) && reopened.client.read(room).revision().equals(current.revision()),
                        "empty draft may not advance the baseline " + unchanged);
            }
        }
        helper.succeed();
    }

    @GameTest(template = "empty", batch = "zombies_deploy", timeoutTicks = 200, required = true)
    public static void linkedSpawnActionsUndoAndReload(GameTestHelper helper) throws Exception {
        String name = "linked-" + UUID.randomUUID().toString().substring(0,8);
        var origin = helper.absolutePos(new BlockPos(0,6,0));
        try (var editor = new ZombiesWorkbench(helper,ToolSource.MAIN_HAND)) {
            var room = editor.create(name,origin.offset(-2,-2,-2),origin.offset(4,30,4));
            var rulesFile = ZombiesConfigPaths.zombiesMapBarrierGroups(editor.player.server,name);
            Files.createDirectories(rulesFile.getParent());
            String rules = """
                    {"schemaVersion":2,"groups":{"10":{"entries":{"1":{"cost":100},"2":{"cost":150}},
                     "spawnGroupChanges":{"enable":[1,2],"disable":[0]},
                     "playerSpawnGroupChanges":{"enable":[1],"disable":[0]}},"20":{"entries":{"1":{"cost":250}}}}}
                    """;
            Files.writeString(rulesFile,rules);
            var view = editor.client.read(room);
            for (int i=0;i<5;i++) editor.prepareEmpty(origin.above(i*3));
            for (int i=0;i<2;i++) {
                var corner = origin.offset(0,15,1+i*2);
                editor.prepareEmpty(corner);
                editor.prepareEmpty(corner.east(2).above(2));
            }
            var edits = new ArrayList<Edit>();
            for (int i=0;i<3;i++) edits.add(editor.place(change(element("zombieSpawns","z"+i,origin.above(i*3)),"group",""+i)));
            for (int i=0;i<2;i++) edits.add(editor.place(change(element("initialSpawns","p"+i,origin.above(9+i*3)),"group",""+i)));
            for (int i=0;i<2;i++) {
                var pos = origin.offset(0,15,1+i*2);
                var door = change(element("barriers","linked-"+i,pos),"group","10");
                edits.add(editor.place(anchored(door,"areaTo",pos.east(2).above(2))));
            }
            for (var edit : edits) {
                for (var entry : edit.hits().entrySet()) {
                    var target = edit.value().anchors().get(entry.getKey());
                    var error = com.cdp.codpattern.app.match.deployment.DeploymentPicking.verify(editor.player,entry.getValue(),false);
                    check(error.isEmpty() && editor.level.isEmptyBlock(target),
                            "unobstructed "+edit.value().id()+" "+entry.getKey()+" "+error+" "+editor.level.getBlockState(target));
                }
            }
            var bound = editor.save(view,edits);
            var original = map(room).objects();
            var selected = door(bound);
            var moved = editor.save(bound,List.of(edit(EDIT,change(selected,"group","20"))));
            var parsed = com.cdp.codpattern.config.zombies.ZombiesBarrierGroupsConfig.parse(Files.readString(rulesFile),rulesFile);
            var resolved = parsed.resolveObjects(map(room).objects());
            check(resolved.barriers().get(0).spawnGroupChanges().referencedGroups().equals(Set.of(0,1,2))
                    && resolved.barriers().get(0).playerSpawnGroupChanges().referencedGroups().equals(Set.of(0,1))
                    && resolved.barriers().get(1).spawnGroupChanges().referencedGroups().isEmpty(),"one peer moved to empty rules");
            try (var other = new ZombiesWorkbench(helper,ToolSource.KEY)) {
                var undo = other.save(other.client.read(room),List.of(edit(EDIT,selected)));
                check(map(room).objects().equals(original),"one inverse restores every binding");
                var redo = other.save(undo,List.of(edit(EDIT,door(moved))));
                check(door(redo).equals(door(moved)) && parsed.resolveObjects(map(room).objects()).equals(resolved),
                        "redo restores published empty actions");
                try (var restore = new ZombiesWorkbench(helper,ToolSource.KEY)) {
                    restore.save(restore.client.read(room),List.of(edit(EDIT,selected)));
                }
                check(map(room).objects().equals(original) && parsed.resolveObjects(reload(editor.level,room))
                        .equals(parsed.resolveObjects(original)),"disk reload preserves entry references and group actions");
            }
            try (var invalid = new ZombiesWorkbench(helper,ToolSource.OFF_HAND)) {
                var current = invalid.client.read(room);
                var value = Files.readString(file(editor.level,room));
                for (var mismatch : List.of(change(selected,"entryId","0"),change(selected,"entryId","3"),
                        change(selected,"group","999"),change(selected,"blocksPlayersOnly","false"),
                        change(selected,"spawnGroupChanges","0")))
                    check(!invalid.submit(delta(current,List.of(edit(EDIT,mismatch)))).success(),"unsafe binding " + mismatch);
                check(Files.readString(file(editor.level,room)).equals(value) && rules.equals(Files.readString(rulesFile)),
                        "rule file is authoritative, rejected deltas never rewrite either file");
            }
        }
        helper.succeed();
    }

    private static Element door(DeploymentView view) {
        return view.elements().stream().filter(e -> e.id().equals("linked-1")).findFirst().orElseThrow();
    }

    private static void check(boolean value,String message) {
        if (!value) throw new AssertionError(message);
    }
}
