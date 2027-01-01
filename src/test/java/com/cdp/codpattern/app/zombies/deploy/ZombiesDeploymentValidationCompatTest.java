package com.cdp.codpattern.app.zombies.deploy;

import com.cdp.codpattern.app.zombies.map.ZombiesMapObjects;
import com.cdp.codpattern.app.zombies.validation.ZombiesObjectOccupancy;
import com.cdp.codpattern.app.match.deployment.api.DeploymentValidator.Issue;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import net.minecraft.core.BlockPos;

import java.util.List;

import static com.cdp.codpattern.app.zombies.deploy.v2.ZombiesNativeEdits.*;
import static com.cdp.codpattern.app.match.deployment.api.DeploymentDescriptor.Action.*;
import static com.cdp.codpattern.app.match.deployment.api.DeploymentValidator.Purpose.*;

/** Targets are stable IDs and field names. Hidden legacy windows are checked, never projected. */
public final class ZombiesDeploymentValidationCompatTest {
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        stableIssueRouting();
        var empty = encode(ZombiesMapObjects.EMPTY);
        require(issues(empty,SAVE).isEmpty() && !issues(empty,START).isEmpty(),"unfinished maps save but cannot start");
        var first = element("initialSpawns","p",BlockPos.ZERO);
        var second = element("zombieSpawns","s",BlockPos.ZERO);
        var doc = update(empty,edit(ADD,first),edit(ADD,second));
        require(target(issues(doc,SAVE),"s","pos"),"spawn position target");
        var wall = element("weaponWalls","w",BlockPos.ZERO);
        var one = update(empty,edit(ADD,wall));
        require(issues(one,SAVE).isEmpty(),"same-object anchor overlap");
        for (String layer : List.of("ammoBoxes","armorStations","powerSwitch","sodaMachines","ultimateMachines","mysteryBoxes")) {
            var facility = element(layer,"f",BlockPos.ZERO.east());
            for (String anchor : List.of("pos","interactionPos")) {
                var overlap = update(one,edit(ADD,move(facility,anchor,BlockPos.ZERO)));
                require(target(issues(overlap,SAVE),"f",anchor),layer + " " + anchor);
            }
        }
        var plane = move(element("barriers","gate",BlockPos.ZERO.west()),"areaTo",BlockPos.ZERO.east().above(2));
        var intersect = update(one,edit(ADD,plane));
        require(target(issues(intersect,SAVE),"w","pos"),"barrier interior cannot contain a facility");
        var door = update(empty,edit(ADD,plane));
        require(issues(door,SAVE).stream().anyMatch(i -> i.translationKey().endsWith(".binding")),
                "missing rules must be a concrete binding error");
        require(issues(door,SAVE).size()==1 && "group".equals(issues(door,SAVE).get(0).field()),
                "missing group must not produce a geometry error for a valid plane");
        var point = new BlockPos(10,91,17);
        var flat = move(move(element("barriers","flat",point),"areaTo",point.east()),"interactionPos",point.south());
        var problems = issues(update(empty,edit(ADD,flat)),SAVE);
        require(problems.size()==2
                        && problems.stream().anyMatch(i -> i.translationKey().endsWith(".binding")
                            && i.element().equals("flat") && i.field().equals("group") && i.args().equals(List.of("2")))
                        && problems.stream().anyMatch(i -> i.translationKey().endsWith(".barrier_height")
                            && i.element().equals("flat") && i.field().equals("areaTo") && i.args().equals(List.of("2","8"))),
                "one-block-high barrier has exactly two independent problems "+problems);
        var high = move(flat,"areaTo",point.east().above());
        var validPlane = issues(update(empty,edit(ADD,high)),SAVE);
        require(validPlane.size()==1 && validPlane.get(0).translationKey().endsWith(".binding"),
                "correcting height leaves only the missing binding "+validPlane);
        var diagonal = move(flat,"areaTo",point.east().above().south());
        var invalidPlane = issues(update(empty,edit(ADD,diagonal)),SAVE);
        require(invalidPlane.size()==2 && invalidPlane.stream().anyMatch(i -> i.translationKey().endsWith(".barrier_plane")),
                "invalid plane cannot produce an invented occupancy collision "+invalidPlane);
        var oversize = move(flat,"areaTo",point.east(32).above(7));
        var tooLong = issues(update(empty,edit(ADD,oversize)),SAVE);
        require(tooLong.size()==2 && tooLong.stream().anyMatch(i -> i.translationKey().endsWith(".barrier_length")
                        && i.args().equals(List.of("32"))),"cell and width errors must not duplicate each other "+tooLong);
        var bad = change(plane,"blocksPlayersOnly","false");
        require(issues(update(empty,edit(ADD,bad)),SAVE).stream().anyMatch(i -> i.args().contains("map.invalid_barrier")),
                "player-only flag is required");
        for (var end : List.of(BlockPos.ZERO.south(),BlockPos.ZERO.east(31),BlockPos.ZERO.above(8)))
            require(ZombiesObjectOccupancy.hasOccupiedPositionConflict(decode(update(empty,edit(ADD,move(plane,"areaTo",end))))),
                    "invalid plane must be bounded before scanning");
        var limit = new BlockPos(Integer.MAX_VALUE,0,0);
        var overflow = limit.offset(-31,7,0);
        require(com.cdp.codpattern.app.zombies.service.ZombiesBarrierBlockRuntimeService.wallCells(limit,overflow)
                .size()==256,"maximum inclusive integer boundary");
        require(com.cdp.codpattern.app.zombies.service.ZombiesBarrierBlockRuntimeService.wallCells(
                new BlockPos(Integer.MIN_VALUE,0,0),limit).isEmpty(),"no wrapped enumeration");
        var cells = encode(ZombiesMapObjects.EMPTY);
        for (int i=0; i<9; ++i) {
            var start = new BlockPos(0,16,i);
            var gate = move(element("barriers",i == 0 ? "barrier" : "g"+i,start),"areaTo",start.offset(31,7,0));
            cells = update(cells,edit(ADD,gate));
            require(ZombiesObjectOccupancy.hasOccupiedPositionConflict(decode(cells))==(i==8),"2048 cell budget");
        }
        require(issues(cells,SAVE).stream().anyMatch(i -> i.args().contains("map.invalid_barrier")
                && i.element().isEmpty() && i.field().isEmpty()),"room limit is not an individual barrier problem");
        var raw = new JsonObject();
        raw.addProperty("objectId","hidden");
        raw.addProperty("dimension","minecraft:overworld");
        var windows = new JsonArray();
        windows.add(raw);
        one.add("windows",windows);
        require(view(one).elements().size()==1 && update(one,edit(EDIT,change(wall,"facing","east")))
                .get("windows").equals(windows),"hidden windows preserved");
        rejects(one,edit(ADD,element("ammoBoxes","hidden",BlockPos.ZERO.east())));
        raw.addProperty("dimension","minecraft:the_nether");
        require(issues(one,SAVE).stream().anyMatch(i -> i.args().contains("map.hidden_window") && i.element().isEmpty() && i.field().isEmpty()),
                "hidden dimension errors remain map scoped");
        var outside = new JsonArray();
        outside.add(65); outside.add(0); outside.add(0);
        raw.addProperty("dimension","minecraft:overworld");
        for (String anchor : List.of("areaFrom","areaTo","interactionPos")) {
            raw.add(anchor,outside);
            require(issues(one,SAVE).stream().anyMatch(i -> i.args().contains("map.hidden_window")),"hidden " + anchor);
            raw.remove(anchor);
        }
        System.out.println("PASS V2 target IDs, references, plane geometry, shared occupancy, windows and map-scoped issues");
    }

    private static void stableIssueRouting() {
        var empty = encode(ZombiesMapObjects.EMPTY);
        var p = new BlockPos(1,64,1);
        var first = move(element("barriers","lead",p),"areaTo",p.east().above());
        var last = move(element("barriers","barrier-1",p.south(4)),"areaTo",p.south(4).east().above());
        var both = update(empty,edit(ADD,first),edit(ADD,last));
        var shifted = update(both,edit(DELETE,first));
        var binding = issues(shifted,SAVE);
        require(get(shifted,"barriers",0).id().equals(last.id()) && binding.size() == 1
                        && binding.get(0).translationKey().endsWith(".binding")
                        && binding.get(0).element().equals(last.id()) && binding.get(0).field().equals("group"),
                "a shifted row keeps its own problem target " + binding);
        rejects(shifted,edit(MOVE,move(first,"areaTo",p.above(3))));
        var power = element("powerSwitch","power-main",p.east(8));
        var legacy = update(shifted,edit(ADD,power));
        legacy.getAsJsonObject("powerSwitch").addProperty("block","minecraft:stone");
        var errors = issues(legacy,SAVE);
        require(errors.stream().anyMatch(i -> i.args().contains("map.invalid_power_switch")
                        && i.element().equals(power.id())), "native switch error targets the switch " + errors);

        // Native map subjects include power_switch, spawn.INITIAL and zombie_spawn.group_0.
        // Those names can also occur as ordinary object IDs in legacy files.
        var collisions = update(empty,edit(ADD,element("weaponWalls","endtp",p)),
                edit(ADD,element("weaponWalls","INITIAL",p.east(4))),
                edit(ADD,element("weaponWalls","group_0",p.east(8))),
                edit(ADD,element("weaponWalls","power_switch",p.east(12))),
                edit(ADD,change(element("sodaMachines","soda",p.east(16)),"requiresPower","true")));
        var missing = issues(collisions,START);
        require(missing.stream().noneMatch(i -> i.args().contains("map.missing_endtp")),
                "the native profile does not require an end point");
        for (String rule : List.of("map.missing_power_switch","map.missing_initial_spawn","map.missing_group_0_zombie_spawn")) {
            var matched = missing.stream().filter(i -> i.args().contains(rule)).toList();
            require(matched.size() == 1 && matched.get(0).element().isEmpty() && matched.get(0).field().isEmpty(),
                    "map issues must not target unrelated objects " + missing);
        }
        System.out.println("PASS ZOMBIES_TARGETS shifted=barrier-1 native=power-main map=power_switch,INITIAL,group_0");
    }

    private static boolean target(List<Issue> issues, String id, String field) {
        return issues.stream().anyMatch(i -> i.translationKey().endsWith(".occupied")
                && i.element().equals(id) && i.field().equals(field));
    }
}
