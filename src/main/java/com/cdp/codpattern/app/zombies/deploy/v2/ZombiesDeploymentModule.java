package com.cdp.codpattern.app.zombies.deploy.v2;

import com.cdp.codpattern.app.match.deployment.api.DeploymentProvider;

import java.util.List;

/** The sole provider for Zombies. Only the physical client installs its typed editor. */
public final class ZombiesDeploymentModule {
    private ZombiesDeploymentModule() {}

    public static List<DeploymentProvider> providers() { return List.of(ZombiesDeployment.INSTANCE); }
    public static void installClient() { ZombiesFacilityComponent.install(); }
}
