package com.cdp.codpattern.app.zombies.deploy;

import com.cdp.codpattern.app.zombies.deploy.v2.ZombiesDeploymentModule;
import net.minecraft.core.Direction;

import java.util.List;
import java.util.Map;

public final class ZombiesDeployPreviewFacingCompatTest {
    private ZombiesDeployPreviewFacingCompatTest() {}

    public static void main(String[] args) {
        var provider = ZombiesDeploymentModule.providers().get(0);
        var facings = provider.resources().orElseThrow().horizontalFacings();
        var expected = Map.of("north",180f,"east",270f,"south",0f,"west",90f);
        var directions = List.of("north","east","south","west");
        if (facings.size() != 28) throw new AssertionError("missing state variants");
        facings.forEach((key,value) -> {
            if (!key.endsWith("_"+value) || Direction.fromYRot(expected.get(value)) != Direction.byName(value))
                throw new AssertionError("resource direction " + key);
        });
        for (var layer : provider.descriptor().layers()) if (!layer.component().isEmpty()) {
            var field = layer.fields().stream().filter(f -> f.id().equals("facing")).findFirst().orElseThrow();
            if (!field.options().equals(directions) || !field.initial().equals("north"))
                throw new AssertionError("expected clockwise horizontal rotations and a legacy north default");
        }
        System.out.println("PASS facility preview facing, yaw, native state mappings and rotation order");
    }
}
