package com.cdp.codpattern.app.zombies.deploy;

import com.cdp.codpattern.app.match.deployment.api.DeploymentData.Element;
import com.cdp.codpattern.app.zombies.map.ZombiesMapObjects;
import com.cdp.codpattern.app.zombies.map.object.ZombiesInitialSpawnData;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.BlockPos;

import java.util.*;

import static com.cdp.codpattern.app.match.deployment.api.DeploymentDescriptor.Action.*;
import static com.cdp.codpattern.app.zombies.deploy.v2.ZombiesNativeEdits.*;

/** Exercises the actual batch reducer, Zombies writer and native codecs, including rejected edits. */
public final class ZombiesDeployObjectEditorCompatTest {
    private ZombiesDeployObjectEditorCompatTest() {}

    public static void main(String[] args) {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        runAll();
    }

    public static void runAll() {
        placementKeepsUnselectedObjects();
        initialSpawnsSupportGroupsAndPersistence();
        zombieSpawnsRetainIdentityAndOrientation();
        barrierAreaFieldsParseUpdateAndDuplicate();
        facilitiesPreservePlacementAndIdentity();
        ammoBoxPricesByWeaponLevelParseAndUpdateFromListField();
        restrictedFacilityFieldsAndPrices();
        powerSwitchSingleObjectCrudKeepsFieldValues();
        System.out.println("PASS Zombies ten native layers, edits, rejected input and codec round trips");
    }

    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static void placementKeepsUnselectedObjects() {
        var p = new BlockPos(1,64,1);
        for (String layer : List.of("initialSpawns","zombieSpawns","barriers","weaponWalls","ammoBoxes",
                "armorStations","sodaMachines","ultimateMachines","mysteryBoxes")) {
            var first = element(layer,"source",p);
            var next = element(layer,"new-object",p.east(6));
            if (layer.equals("barriers")) {
                first = move(first,"areaTo",p.above(2));
                next = move(next,"areaTo",p.east(6).above(2));
            }
            var one = update(encode(ZombiesMapObjects.EMPTY),edit(ADD,first));
            var before = one.getAsJsonArray(layer).get(0).deepCopy();
            var pair = update(one,edit(ADD,next));
            require(pair.getAsJsonArray(layer).size() == 2 && pair.getAsJsonArray(layer).get(0).equals(before)
                    && get(pair,layer,1).anchors().equals(next.anchors()),layer + " appends without replacing");
            if (layer.equals("barriers")) {
                var corner = move(next,"areaTo",p.east(7).above(3));
                var moved = update(pair,edit(MOVE,corner));
                require(get(moved,layer,0).equals(first) && get(moved,layer,1).equals(corner),
                        "only the chosen second corner changes");
            }
        }
        var power = change(element("powerSwitch","power-main",p),"cost","350");
        var doc = update(encode(ZombiesMapObjects.EMPTY),edit(ADD,power));
        var next = move(move(power,"pos",p.east(3)),"interactionPos",p.east(4));
        var wrong = secondWithId(next,"another");
        rejects(doc,edit(ADD,wrong));
        rejects(doc,edit(MOVE,wrong));
        require(get(update(doc,edit(MOVE,next)),"powerSwitch",0).equals(next),
                "only an identified switch moves and keeps its fields");
        System.out.println("PASS ZOMBIES_PLACEMENT append=9 power=identified-move barrier=areaTo");
    }

    public static void initialSpawnsSupportGroupsAndPersistence() {
        var doc = encode(ZombiesMapObjects.EMPTY);
        String layer = "initialSpawns";
        for (int i = 0; i < 12; ++i) {
            var p = new BlockPos(i + 1,64,1);
            var point = change(element(layer,"p"+i,p),"group",Integer.toString(i/4));
            doc = update(doc,edit(ADD,point));
            var points = decode(doc).initialSpawns();
            require(points.size() == i + 1 && points.get(i).pos().equals(p) && points.get(i).group() == i/4,
                    "points across multiple groups");
            require(get(doc,layer,i).fields().equals(point.fields()),"selection reads current group");
        }
        var source = get(doc,layer,8);
        var duplicate = new Element("copy",layer,"global",Map.of("pos",new BlockPos(13,64,1)),0,0,source.fields());
        doc = update(doc,edit(ADD,duplicate));
        var selected = get(doc,layer,12);
        require(decode(doc).initialSpawns().size() == 13 && selected.fields().get("group").equals(List.of("2")),
                "copy retains group");
        doc = update(doc,edit(EDIT,change(selected,"group","7")));
        var objects = decode(doc);
        var last = objects.initialSpawns().get(12);
        require(last.group() == 7 && decode(encode(objects)).equals(objects),"group survives persistence");
        require(!doc.getAsJsonArray(layer).get(12).getAsJsonObject().has("objectId"),"anonymous survivor");
        var legacy = ZombiesInitialSpawnData.CODEC.encodeStart(JsonOps.INSTANCE,last).result().orElseThrow().getAsJsonObject();
        legacy.remove("group");
        var old = ZombiesInitialSpawnData.CODEC.parse(JsonOps.INSTANCE,legacy).result().orElseThrow();
        require(old.group() == 0 && new ZombiesInitialSpawnData(old.dimension(),old.pos(),old.yaw(),old.pitch()).group() == 0,
                "legacy JSON and constructor default to group zero");
        for (String bad : List.of("-1","1.5","invalid","","2147483648"))
            rejects(doc,edit(EDIT,change(selected,"group",bad)));
        for (String rule : List.of("playerSpawnGroupChanges","enablePlayerSpawnGroups","disablePlayerSpawnGroups"))
            rejects(doc,edit(ADD,change(element("barriers","door",BlockPos.ZERO),rule,"2")));
    }

    private static void zombieSpawnsRetainIdentityAndOrientation() {
        var empty = encode(ZombiesMapObjects.EMPTY);
        var point = change(change(element("zombieSpawns","east",BlockPos.ZERO),"group","4"),"weight","2.5");
        var rotated = new Element(point.id(),point.layer(),point.scope(),point.anchors(),105,-26,point.fields());
        var moved = move(rotated,"pos",BlockPos.ZERO.east());
        var doc = update(empty,edit(ADD,point),edit(ROTATE,rotated),edit(MOVE,moved));
        require(get(doc,point.layer(),0).equals(moved),"spawn identity, weight, group and orientation");
        rejects(doc,edit(EDIT,point));
        rejects(doc,edit(MOVE,change(moved,"group","1")));
        rejects(doc,edit(MOVE,move(moved,"pos",B.above())));
        rejects(doc,edit(ROTATE,new Element(moved.id(),moved.layer(),"global",moved.anchors(),0,91,moved.fields())));
        for (String bad : List.of("-1","NaN","Infinity","invalid"))
            rejects(doc,edit(EDIT,change(moved,"weight",bad)));
    }

    private static void barrierAreaFieldsParseUpdateAndDuplicate() {
        var p = new BlockPos(7,64,1);
        var barrier = change(change(change(element("barriers","gate",p),"group","3"),"entryId","5"),"name","West gate");
        barrier = move(move(barrier,"areaTo",p.above(3).east(4)),"interactionPos",p.north());
        var doc = update(encode(ZombiesMapObjects.EMPTY),edit(ADD,barrier));
        var first = decode(doc).barriers().get(0);
        require(first.areaFrom().equals(p) && first.areaTo().equals(p.above(3).east(4))
                && first.interactionPos().equals(p.north()) && first.group() == 3 && first.entryId() == 5
                && first.blocksPlayersOnly() && first.name().equals("West gate"),"barrier geometry and references");
        var second = new Element("copy","barriers","global",Map.of("areaFrom",p.south(4),
                "areaTo",p.south(4).above(3),"interactionPos",p.south(3)),0,0,barrier.fields());
        var changed = update(doc,edit(MOVE,move(barrier,"areaTo",p.above(2))),edit(ADD,second));
        require(get(changed,"barriers",1).equals(second) && decode(changed).barriers().get(0).areaTo().equals(p.above(2)),
                "moved and duplicated barrier");
        rejects(doc,edit(EDIT,change(barrier,"group","0")));
        rejects(doc,edit(EDIT,change(barrier,"entryId","-2")));
        rejects(doc,edit(EDIT,change(barrier,"blocksPlayersOnly","no")));
        rejects(doc,edit(EDIT,change(barrier,"name","x".repeat(129))));
        rejects(doc,edit(ADD,secondWithId(second,barrier.id())));
    }

    private static Element secondWithId(Element source, String id) {
        return new Element(id,source.layer(),source.scope(),source.anchors(),source.yaw(),source.pitch(),source.fields());
    }

    private static void facilitiesPreservePlacementAndIdentity() {
        for (String layer : List.of("weaponWalls","ammoBoxes","armorStations","sodaMachines",
                "ultimateMachines","mysteryBoxes","powerSwitch")) {
            var p = new BlockPos(1,64,2);
            var original = move(element(layer,"a",p),"interactionPos",p.north());
            var doc = update(encode(ZombiesMapObjects.EMPTY),edit(ADD,original));
            var row = layer.equals("powerSwitch") ? doc.getAsJsonObject(layer) : doc.getAsJsonArray(layer).get(0).getAsJsonObject();
            row.addProperty("futureConfig","retained");
            for (String direction : List.of("east","south","west","north")) {
                var next = change(original,"facing",direction);
                doc = update(doc,edit(EDIT,next));
                require(get(doc,layer,0).equals(next) && get(encode(decode(doc)),layer,0).equals(next),
                        layer + " direction, position and interaction anchor");
                require(doc.toString().contains("futureConfig"),"unknown metadata");
                if (!layer.equals("powerSwitch")) {
                    var copy = move(move(secondWithId(next,"b"),"pos",p.east(4)),"interactionPos",p.east(5));
                    var pair = update(doc,edit(ADD,copy));
                    require(get(pair,layer,0).equals(next) && get(pair,layer,1).equals(copy),"copy keeps fields with unique ID");
                    rejects(pair,edit(ADD,copy));
                    rejects(pair,clear(layer,1));
                    require(update(pair,edit(DELETE,copy)).equals(doc),"delete just the copy");
                    require(view(update(pair,clear(layer,2))).elements().isEmpty(),"clear scoped count");
                    rejects(doc,edit(DELETE,copy));
                }
            }
            for (String invalid : List.of("up","down","","90","diagonal"," EAST "))
                rejects(doc,edit(EDIT,change(original,"facing",invalid)));
            require(update(doc,edit(REPAIR,original)).equals(doc),"repair retains stored values");
            var shifted = move(original,"pos",p.west(2));
            require(get(update(doc,edit(MOVE,shifted)),layer,0).equals(shifted),"independent interaction position");
        }
    }

    private static void ammoBoxPricesByWeaponLevelParseAndUpdateFromListField() {
        var item = element("ammoBoxes","ammo",BlockPos.ZERO);
        String field = "pricesByWeaponLevel";
        var doc = update(encode(ZombiesMapObjects.EMPTY),edit(ADD,change(item,field,"1","5","3","0")));
        require(decode(doc).ammoBoxes().get(0).pricesByWeaponLevel().equals(Map.of("1",5,"3",0)),"ammo prices");
        var entries = new ArrayList<String>();
        for (int i = 1; i <= 64; ++i) Collections.addAll(entries,Integer.toString(i),Integer.toString(i*2));
        var full = update(doc,edit(EDIT,change(item,field,entries.toArray(String[]::new))));
        var prices = decode(full).ammoBoxes().get(0).pricesByWeaponLevel();
        require(prices.size() == 64 && prices.get("64") == 128,"64 full price rows");
        Collections.addAll(entries,"65","0");
        rejects(full,edit(EDIT,change(item,field,entries.toArray(String[]::new))));
        for (String bad : List.of("0","-1","01","+1","x","1.5","2147483648",""))
            rejects(full,edit(EDIT,change(item,field,bad,"50")));
        for (String bad : List.of("-1","x","10.1","2147483648",""))
            rejects(full,edit(EDIT,change(item,field,"1",bad)));
        rejects(doc,edit(EDIT,change(item,field,"1","1","1","2")));
        rejects(doc,edit(EDIT,change(item,field,"1")));
        require(decode(update(full,edit(EDIT,item))).ammoBoxes().get(0).pricesByWeaponLevel().isEmpty(),"clear price table");
    }

    private static void restrictedFacilityFieldsAndPrices() {
        var empty = encode(ZombiesMapObjects.EMPTY);
        var armor = change(element("armorStations","armor",BlockPos.ZERO),"buyCost","325");
        for (int level = 1; level <= 3; ++level) {
            var changed = change(armor,"armorLevel",""+level);
            var station = decode(update(empty,edit(ADD,changed))).armorStations().get(0);
            require(station.armorLevel() == level && station.buyCost() == 325,"armor values");
        }
        for (String bad : List.of("0","4","-1","2.5",""))
            rejects(empty,edit(ADD,change(armor,"armorLevel",bad)));
        rejects(empty,edit(ADD,change(armor,"buyCost","-1")));
        var soda = change(change(element("sodaMachines","s",BlockPos.ZERO),"requiresPower","false"),"cost","200");
        for (String buff : List.of("double_health","speed_boost","reactive_explosion","double_ammo",
                "score_multiplier","headshot_damage")) {
            var next = change(soda,"buffId",buff);
            var saved = decode(update(empty,edit(ADD,next))).sodaMachines().get(0);
            require(!saved.requiresPower() && saved.cost() == 200 && saved.buffId().equals(buff),"soda values");
        }
        rejects(empty,edit(ADD,change(soda,"buffId","unknown")));
        rejects(empty,edit(ADD,change(soda,"cost","-1")));
        var upgrade = change(element("ultimateMachines","u",BlockPos.ZERO),"requiresPower","false");
        require(!decode(update(empty,edit(ADD,upgrade))).ultimateMachines().get(0).requiresPower(),"upgrade power flag");
        for (var entry : Map.of("weaponWalls",List.of("weaponId","weaponPool","cost","weaponLevel","buyCost","ammoCost"),
                "ultimateMachines",List.of("levels","maxUpgradeLevel","damageMultiplier","cost"),
                "armorStations",List.of("damageTakenMultiplier"), "powerSwitch",List.of("block"),
                "mysteryBoxes",List.of("cost","weaponPool")).entrySet()) {
            var item = element(entry.getKey(),"old",BlockPos.ZERO);
            var doc = update(empty,edit(ADD,item));
            for (String field : entry.getValue()) {
                require(!get(doc,item.layer(),0).fields().containsKey(field),"private field " + field);
                rejects(doc,edit(EDIT,change(item,field,"1")));
            }
        }
    }

    private static void powerSwitchSingleObjectCrudKeepsFieldValues() {
        var power = change(element("powerSwitch","switch",BlockPos.ZERO),"cost","1000");
        var doc = update(encode(ZombiesMapObjects.EMPTY),edit(ADD,power));
        require(decode(doc).powerSwitch().orElseThrow().cost() == 1000,"power price");
        rejects(doc,edit(ADD,secondWithId(power,"second")));
        rejects(doc,edit(EDIT,change(power,"cost","-1")));
        var edited = update(doc,edit(EDIT,change(power,"cost","0")));
        require(decode(edited).powerSwitch().orElseThrow().cost() == 0,"free switch");
        require(!update(edited,edit(DELETE,power)).has("powerSwitch") && !update(edited,clear("powerSwitch",1)).has("powerSwitch"),
                "remove optional singleton, no null row");
    }
}
