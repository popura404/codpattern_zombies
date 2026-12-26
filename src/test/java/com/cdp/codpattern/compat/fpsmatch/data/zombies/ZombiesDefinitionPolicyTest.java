package com.cdp.codpattern.compat.fpsmatch.data.zombies;

import com.cdp.codpattern.app.match.persistence.MapDefinitionCodec;
import com.cdp.codpattern.compat.fpsmatch.data.zombies.ZombiesMapData.MapData;
import com.google.gson.JsonParser;

@net.minecraftforge.gametest.GameTestHolder("codpattern_termination")
@net.minecraftforge.gametest.PrefixGameTestTemplate(false)
public final class ZombiesDefinitionPolicyTest {
    @net.minecraft.gametest.framework.GameTest(template = "empty", batch = "zombies_end_teleport")
    public static void extensions(net.minecraft.gametest.framework.GameTestHelper helper) {
        var base = JsonParser.parseString("""
            {"mapName":"Test","levelName":"minecraft:overworld","opaque":23,
             "areaData":{"Position1":[1,2,3],"Position2":[20,15,20],"extra":1},
             "initialSpawns":[{"dimension":"minecraft:overworld","tag":"keep","pos":[1,2,3]}],
             "weaponWalls":[{"dimension":"minecraft:overworld","objectId":"wall_1","pos":[1,2,4],"cost":99}],
             "windows":[{"dimension":"minecraft:overworld","objectId":"W","secret":true}],
             "ammoBoxes":[],
             "ultimateMachines":[{"dimension":"minecraft:overworld","objectId":"u",
                "levels":{"1":{"cost":2,"damageMultiplier":1.25,"opaque_nested":123}}}]}
            """).getAsJsonObject();
        var policy = ZombiesDefinitionPolicy.INSTANCE;
        policy.accept(base);
        var candidate = MapDefinitionCodec.encode(MapData.CODEC, MapDefinitionCodec.decode(MapData.CODEC, base));
        candidate.getAsJsonObject("areaData").getAsJsonArray("Position1").set(0, JsonParser.parseString("2"));
        candidate.getAsJsonArray("ultimateMachines").get(0).getAsJsonObject().getAsJsonObject("levels")
                .getAsJsonObject("1").addProperty("cost", 3);
        policy.preserveExtensions(base, candidate);
        var next = MapDefinitionCodec.encode(MapData.CODEC, MapDefinitionCodec.decode(MapData.CODEC, candidate));
        policy.preserveExtensions(candidate, next);
        if (!candidate.equals(next) || !candidate.has("opaque") || !candidate.getAsJsonObject("areaData").has("extra")
                || !candidate.getAsJsonArray("ultimateMachines").toString().contains("opaque_nested"))
            throw new AssertionError(candidate);
        for (var field : new String[]{"ammoBoxes","weaponWalls","windows","initialSpawns"})
            if (!base.get(field).equals(candidate.get(field))) throw new AssertionError(field);
        for (String bad : new String[]{"[]", "[3,4]", "true", "[1,2,3.2]"}) {
            var corrupt = base.deepCopy();
            corrupt.getAsJsonArray("initialSpawns").get(0).getAsJsonObject().add("pos", JsonParser.parseString(bad));
            try { policy.accept(corrupt); throw new AssertionError(bad); }
            catch (RuntimeException expected) {}
        }
        helper.succeed();
        System.out.println("PASS Zombies nested extensions, hidden windows, empty arrays, malformed coordinates");
    }
}
