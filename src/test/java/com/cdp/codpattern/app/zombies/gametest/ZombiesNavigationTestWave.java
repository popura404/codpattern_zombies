package com.cdp.codpattern.app.zombies.gametest;

import com.cdp.codpattern.app.zombies.map.ZombiesMapObjects;
import com.cdp.codpattern.app.zombies.map.object.ZombiesZombieSpawnData;
import com.cdp.codpattern.app.zombies.model.ZombiesWaveDefinition;
import com.cdp.codpattern.app.zombies.runtime.ZombiesWaveRuntimeState;
import com.cdp.codpattern.config.zombies.ZombiesRulesConfig;
import com.google.gson.Gson;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.Mob;

import java.util.List;
import java.util.Optional;
import java.util.Set;

/** All pursuers belong to a single wave and remain subject to the live mob budget. */
final class ZombiesNavigationTestWave {
    private ZombiesNavigationTestWave() { }

    static void spawn(GameTestHelper helper, ZombiesNavigationGameTests.Fixture fixture, BlockPos[] spawns,
                      ZombiesWaveRuntimeState state, List<Mob> mobs) {
        var wave = new Gson().fromJson("""
                {"wave":1,"maxAlive":%d,"mobs":[{"entity":"minecraft:zombie","count":%d}]}
                """.formatted(spawns.length, spawns.length), ZombiesWaveDefinition.class);
        wave.attachSource(null, 1, true);
        wave.applyDefaults(new ZombiesRulesConfig.Defaults());
        state.prepareTargetWave(1);
        state.beginTargetWave(wave);
        for (int i = 0; i < spawns.length; i++) {
            var point = new ZombiesZombieSpawnData("pursuit-" + i, 0, 1, helper.getLevel().dimension(),
                    helper.absolutePos(spawns[i]), 0, 0);
            var objects = new ZombiesMapObjects(List.of(), List.of(point), List.of(), List.of(), List.of(),
                    List.of(), Optional.empty(), List.of(), List.of(), List.of(), List.of());
            var spawn = fixture.spawnService.spawnNext(fixture.roomId(), helper.getLevel(), objects, state, wave, Set.of(0));
            helper.assertTrue(spawn.spawned(), "group spawn " + i + " failed: " + spawn);
            Mob mob = spawn.entity().orElseThrow();
            mobs.add(mob);
            mob.getRandom().setSeed(ZombiesNavigationTestReport.SEED + i);
        }
    }
}
