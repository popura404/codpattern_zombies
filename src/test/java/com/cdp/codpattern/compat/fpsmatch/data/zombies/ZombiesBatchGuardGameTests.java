package com.cdp.codpattern.compat.fpsmatch.data.zombies;

import com.cdp.codpattern.compat.fpsmatch.map.zombies.ZombiesMap;
import com.cdp.codpattern.config.storage.ServerMapStorage;
import com.google.gson.JsonParser;
import com.phasetranscrystal.fpsmatch.core.FPSMCore;
import com.phasetranscrystal.fpsmatch.core.data.AreaData;
import com.phasetranscrystal.fpsmatch.core.data.SpawnPointData;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.nio.file.Files;
import java.util.UUID;

public final class ZombiesBatchGuardGameTests {
    private ZombiesBatchGuardGameTests() {}

    @GameTestHolder("codpattern_termination")
    @PrefixGameTestTemplate(false)
    public static final class Candidate {
        @GameTest(template = "empty", batch = "zombies_batch_guard", timeoutTicks = 200)
        public static void candidatePreservesExternalExit(GameTestHelper helper) throws Exception {
            verify(helper, "\n\t");
        }
    }

    @GameTestHolder("codpattern")
    @PrefixGameTestTemplate(false)
    public static final class DefaultGroup {
        @GameTest(template = "empty", batch = "zombies_batch_guard", timeoutTicks = 200)
        public static void batchSavesPreserveExternalExitBytes(GameTestHelper helper) throws Exception {
            verify(helper, " ");
        }
    }

    private static void verify(GameTestHelper helper, String indentation) throws Exception {
        var level = helper.getLevel();
        var core = FPSMCore.getInstance();
        var manager = core.getFPSMDataManager();
        var name = "bulk-" + UUID.randomUUID().toString().substring(0, 8);
        var map = new ZombiesMap(level, name, new AreaData(BlockPos.ZERO, new BlockPos(8, 8, 8)));
        var provider = ZombiesMapData.persistenceProvider();
        core.registerMap("zombies", map);
        try {
            map.setMatchEndTeleportPoint(new SpawnPointData(level.dimension(), new BlockPos(2, 3, 4), 0, 0));
            provider.save(map, manager);
            var file = ServerMapStorage.get(level.getServer()).paths().map("zombies", name).resolve("map.json");
            var changed = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            changed.getAsJsonObject("endtp").add("Position", JsonParser.parseString("[7,5,6]"));
            changed.getAsJsonObject("endtp").addProperty("external", "keep");
            String expected = "  " + changed + "\n";
            Files.writeString(file, expected);
            var conflict = manager.saveAll();
            helper.assertTrue(conflict.failures().stream().anyMatch(f -> name.equals(f.map())),
                    "external endpoint change must be reported against its map");
            helper.assertTrue(expected.equals(Files.readString(file)), "batch must leave changed disk bytes intact");

            map.setMatchEndTeleportPoint(new SpawnPointData(level.dimension(), new BlockPos(1, 4, 7), 30, 0));
            provider.save(map, manager);
            var explicit = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
            var exit = explicit.getAsJsonObject("endtp");
            helper.assertTrue(exit.get("Position").equals(JsonParser.parseString("[1,4,7]"))
                    && "keep".equals(exit.get("external").getAsString()), "single saves must still update opaque exits");
            String formatted = indentation + explicit + "\n";
            Files.writeString(file, formatted);
            helper.assertTrue(manager.saveAll().failures().stream().noneMatch(f -> name.equals(f.map())),
                    "matching definitions should pass batch verification");
            helper.assertTrue(formatted.equals(Files.readString(file)),
                    "candidate should skip rewriting a matching disk definition");
            helper.succeed();
        } finally {
            core.unregisterMap(map);
            map.getMapTeams().retireCreatedScoreboardTeams();
        }
    }
}
