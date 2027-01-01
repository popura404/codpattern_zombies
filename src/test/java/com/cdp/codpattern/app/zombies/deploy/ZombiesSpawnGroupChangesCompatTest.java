package com.cdp.codpattern.app.zombies.deploy;

import com.cdp.codpattern.app.match.model.RoomId;
import com.cdp.codpattern.app.zombies.map.ZombiesMapObjects;
import com.cdp.codpattern.app.zombies.map.ZombiesMapSnapshot;
import com.cdp.codpattern.app.zombies.map.object.ZombiesBarrierData;
import com.cdp.codpattern.app.zombies.map.object.ZombiesSpawnGroupChanges;
import com.cdp.codpattern.app.zombies.map.object.ZombiesZombieSpawnData;
import com.cdp.codpattern.app.zombies.service.ZombiesActiveSpawnGroupService;
import com.cdp.codpattern.app.zombies.validation.ZombiesMapValidator;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;

import static com.cdp.codpattern.app.zombies.deploy.v2.ZombiesNativeEdits.*;
import static com.cdp.codpattern.app.match.deployment.api.DeploymentDescriptor.Action.*;
import java.util.List;
import java.util.Map;
import java.util.Set;

public final class ZombiesSpawnGroupChangesCompatTest {
    public static void main(String[] args) {
        var none = ZombiesSpawnGroupChanges.NONE;
        check(none.equals(new ZombiesSpawnGroupChanges(null,null)), "both missing lists must be no action");
        check(new ZombiesSpawnGroupChanges(Set.of(4,3,1,0),Set.of()).enable().stream().toList()
                .equals(List.of(0,1,3,4)), "stable sorted serialization");
        var overlapping = new ZombiesSpawnGroupChanges(Set.of(1,2),Set.of(2,3));
        check(!overlapping.valid() && overlapping.conflicts().equals(Set.of(2)), "overlap names conflicting groups");
        check(!new ZombiesSpawnGroupChanges(Set.of(-1),Set.of()).valid(),"negative group is invalid");
        var state = new ZombiesActiveSpawnGroupService();
        check(state.snapshot().equals(Set.of(0)), "initial group zero");
        state.apply(none);
        check(state.snapshot().equals(Set.of(0)), "empty action preserves groups");
        state.apply(new ZombiesSpawnGroupChanges(Set.of(1, 2), Set.of()));
        check(state.snapshot().equals(Set.of(0, 1, 2)), "enable only");
        state.apply(new ZombiesSpawnGroupChanges(Set.of(), Set.of(0, 2)));
        check(state.snapshot().equals(Set.of(1)), "disable only");
        state.apply(new ZombiesSpawnGroupChanges(Set.of(0, 3), Set.of(1)));
        check(state.snapshot().equals(Set.of(0, 3)), "reenable zero and disable old region");
        state.apply(new ZombiesSpawnGroupChanges(Set.of(), Set.of(0, 3)));
        check(state.snapshot().isEmpty(), "all disabled remains empty");
        state.resetToInitial();
        check(state.snapshot().equals(Set.of(0)), "new round resets");
    }

    public static void runRuntime() {
        main(new String[0]);
        var base = encode(ZombiesMapObjects.EMPTY);
        var a = change(element("barriers","door-a",new BlockPos(5,64,0)),"group","10");
        rejects(base,edit(ADD,change(a,"enableSpawnGroups","3")));
        rejects(base,edit(ADD,change(a,"disableSpawnGroups","0;2")));
        var b = change(element("barriers","door-b",new BlockPos(6,64,0)),"group","10");
        var first = update(base,edit(ADD,a));
        check(decode(first).barriers().get(0).group()==10, "first binding parses");
        var pair = update(first,edit(ADD,b));
        var second = decode(pair);
        check(second.barriers().size()==2, "linked binding parses");
        var rules = com.cdp.codpattern.config.zombies.ZombiesBarrierGroupsConfig.parse("""
            {"schemaVersion":2,"groups":{"10":{"entries":{"1":{"cost":100}},
             "spawnGroupChanges":{"enable":[3],"disable":[0,2]}},"20":{"entries":{"1":{"cost":300}}}}}
            """,java.nio.file.Path.of("barrier_groups.json"));
        var changes = new ZombiesSpawnGroupChanges(Set.of(3),Set.of(0,2));
        var resolved = rules.resolveObjects(second);
        check(resolved.barriers().stream().allMatch(barrier -> barrier.spawnGroupChanges().equals(changes)),
                "one rule defines both peers");
        var moved = update(pair,edit(EDIT,change(b,"group","20")));
        check(rules.resolveObjects(decode(moved)).barriers().get(0).spawnGroupChanges().equals(changes),
                "moving a peer leaves its original group intact");
        var copied = update(moved,edit(ADD,change(element("barriers","door-c",new BlockPos(7,64,0)),"group","20")));
        check(decode(copied).barriers().get(2).entryId()==1, "copy preserves binding");
        var codec = ZombiesMapObjects.CODEC.codec();
        var json = codec.encodeStart(JsonOps.INSTANCE, second).result().orElseThrow();
        check(!json.toString().contains("spawnGroupChanges") && rules.resolveObjects(
                codec.parse(JsonOps.INSTANCE,json).result().orElseThrow()).equals(resolved), "reload resolves linked actions");
        var barrierJson = ZombiesBarrierData.CODEC.encodeStart(JsonOps.INSTANCE, second.barriers().get(0)).result().orElseThrow().getAsJsonObject();
        barrierJson.remove("spawnGroupChanges");
        check(ZombiesBarrierData.CODEC.parse(JsonOps.INSTANCE, barrierJson).result().orElseThrow().spawnGroupChanges().equals(ZombiesSpawnGroupChanges.NONE),
                "missing actions never imply same-number activation");
        var spawn = new ZombiesZombieSpawnData("s", 0, 1, Level.OVERWORLD, BlockPos.ZERO, 0, 0);
        var spawnJson = ZombiesZombieSpawnData.CODEC.encodeStart(JsonOps.INSTANCE, spawn).result().orElseThrow().getAsJsonObject();
        spawnJson.remove("group");
        check(ZombiesZombieSpawnData.CODEC.parse(JsonOps.INSTANCE, spawnJson).result().orElseThrow().group() == 0, "default spawn group zero");
        var snapshot = ZombiesMapSnapshot.fromMapObjects(RoomId.of("zombies", "group-validation"), "group-validation", false, resolved);
        check(snapshot.barriers().get(0).spawnGroupChanges().equals(changes), "validation snapshot retains actions");
        var report = new ZombiesMapValidator().validate(snapshot);
        check(report.issues().stream().anyMatch(issue -> issue.code().key().equals("map.unknown_spawn_group")), "unknown targets are reported by map validation");
        var spawns = java.util.stream.IntStream.rangeClosed(0, 3)
                .mapToObj(group -> new ZombiesZombieSpawnData("spawn-" + group, group, group == 2 ? 0 : 1,
                        Level.OVERWORLD, new BlockPos(group, 64, 0), 0, 0)).toList();
        var validObjects = new ZombiesMapObjects(List.of(new com.cdp.codpattern.app.zombies.map.object.ZombiesInitialSpawnData(
                Level.OVERWORLD, new BlockPos(8, 64, 0), 0, 0)), spawns, resolved.barriers(),
                List.of(), List.of(), List.of(), java.util.Optional.empty(), List.of(), List.of(), List.of(), List.of());
        var validReport = new ZombiesMapValidator().validate(ZombiesMapSnapshot.fromMapObjects(
                RoomId.of("zombies", "valid-groups"), "valid-groups", false, validObjects));
        check(validReport.valid(), "link group 10 may reference spawn groups 0, 2, 3 without same-number spawns");
        check(validReport.issues().stream().anyMatch(issue -> issue.code().key().equals("map.spawn_group_without_usable_spawn")), "zero-weight target warns");
        check(validReport.issues().stream().anyMatch(issue -> issue.code().key().equals("map.spawn_group_never_enabled")), "unreachable noninitial group warns");
        var inconsistent = new java.util.ArrayList<>(validObjects.barriers());
        inconsistent.set(1, inconsistent.get(1).withSpawnGroupChanges(ZombiesSpawnGroupChanges.NONE));
        var inconsistentObjects = new ZombiesMapObjects(validObjects.initialSpawns(), spawns, inconsistent,
                List.of(), List.of(), List.of(), java.util.Optional.empty(), List.of(), List.of(), List.of(), List.of());
        var inconsistentReport = new ZombiesMapValidator().validate(ZombiesMapSnapshot.fromMapObjects(
                RoomId.of("zombies", "inconsistent"), "inconsistent", false, inconsistentObjects));
        check(inconsistentReport.issues().stream().anyMatch(issue -> issue.code().key().equals("map.invalid_spawn_group_changes")), "manual inconsistent peer config fails validation");

    }

    private static void check(boolean condition, String message) { if (!condition) { throw new AssertionError(message); } }
}
