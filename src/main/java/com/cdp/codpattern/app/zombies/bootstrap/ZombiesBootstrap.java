package com.cdp.codpattern.app.zombies.bootstrap;

import com.cdp.codpattern.app.match.ModeModules;
import com.cdp.codpattern.app.zombies.ZombiesModeModule;
import com.cdp.codpattern.common.block.CodPatternBlockRegister;
import com.cdp.codpattern.common.sound.ZombiesSoundRegister;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.DistExecutor;

import java.util.concurrent.atomic.AtomicBoolean;

/** Addon-owned bootstrap callable directly by the current shim or a future addon entry point. */
public final class ZombiesBootstrap {
    private static final AtomicBoolean INSTALLED = new AtomicBoolean();

    private ZombiesBootstrap() {
    }

    public static void install(IEventBus modEventBus) {
        if (!INSTALLED.compareAndSet(false, true)) {
            return;
        }
        ModeModules.contribute(ZombiesModeModule.INSTANCE);
        DistExecutor.safeRunWhenOn(Dist.CLIENT, () -> ZombiesClientBootstrap::install);

        modEventBus.addListener(CodPatternBlockRegister::onBuildCreativeModeTabContents);
        CodPatternBlockRegister.BLOCKS.register(modEventBus);
        CodPatternBlockRegister.ITEMS.register(modEventBus);
        ZombiesSoundRegister.SOUNDS.register(modEventBus);
    }
}
