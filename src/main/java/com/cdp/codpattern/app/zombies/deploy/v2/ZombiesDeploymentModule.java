package com.cdp.codpattern.app.zombies.deploy.v2;

import com.cdp.codpattern.app.match.deployment.api.DeploymentProvider;
import com.cdp.codpattern.app.zombies.ZombiesModeModule;

import java.util.List;

public final class ZombiesDeploymentModule extends ZombiesModeModule {
    @Override public List<DeploymentProvider> deploymentProviders() { return List.of(ZombiesDeployment.INSTANCE); }
    @Override public com.cdp.codpattern.app.zombies.deploy.ZombiesToolBridge deploymentTool() {
        return ZombiesBoundTool.INSTANCE;
    }
    @Override public boolean openDeployment() { return ZombiesFacilityComponent.open(); }
    @Override public void installClient() { ZombiesFacilityComponent.install(); }
}
