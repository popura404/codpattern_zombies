package com.cdp.codpattern.app.zombies.deploy;

import com.cdp.codpattern.app.zombies.deploy.v2.ZombiesDeploymentModule;
import java.util.*;

public final class ZombiesDeployPreviewKeysCompatTest {
    private ZombiesDeployPreviewKeysCompatTest() {}

    public static void main(String[] args) {
        var providers = ZombiesDeploymentModule.providers();
        if (providers.size() != 1) throw new AssertionError("exactly one provider");
        var provider = providers.get(0);
        var materials = provider.resources().orElseThrow().blocks();
        var facilities = Map.of("weaponWalls","weapon_wall_box","ammoBoxes","ammo_box",
                "armorStations","armor_station_box","powerSwitch","power_switch","sodaMachines","soda_machine_box",
                "ultimateMachines","ultimate_machine_box","mysteryBoxes","mystery_box");
        if (materials.size() != 28 || provider.descriptor().layers().size() != 10)
            throw new AssertionError("seven materials, four variants and ten layers");
        for (var layer : provider.descriptor().layers()) {
            if (facilities.containsKey(layer.id())) {
                String key = facilities.get(layer.id());
                if (!layer.component().equals("codpattern_zombies:rotate")
                        || !layer.anchors().keySet().equals(Set.of("pos","interactionPos"))) throw new AssertionError(layer);
                for (String direction : List.of("north","east","south","west"))
                    if (!materials.get(key+"_"+direction).toString().equals("codpattern:zombies_"+key))
                        throw new AssertionError("wrong material " + layer.id());
            } else if (!layer.component().isEmpty()) throw new AssertionError("non-facility has a model");
        }
        System.out.println("PASS seven facility preview bindings and 28 registered variants");
    }
}
