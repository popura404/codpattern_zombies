package com.cdp.codpattern.app.zombies.deploy.v2;

import com.cdp.codpattern.app.match.deployment.api.DeploymentData.Element;
import com.cdp.codpattern.app.match.deployment.api.DeploymentResources;
import com.cdp.codpattern.app.match.deployment.api.DeploymentWriter;
import net.minecraft.resources.ResourceLocation;

import java.util.*;

/** Native object IDs are also the durable ownership keys. No direct level writes. */
enum ZombiesFacilities implements DeploymentResources {
    INSTANCE;
    private static final Map<String,String> BLOCKS = Map.of(
            "weaponWalls", "weapon_wall_box", "ammoBoxes", "ammo_box", "armorStations", "armor_station_box",
            "powerSwitch", "power_switch", "sodaMachines", "soda_machine_box",
            "ultimateMachines", "ultimate_machine_box", "mysteryBoxes", "mystery_box");

    @Override public Map<String,String> files() { return Map.of(); }

    @Override public Map<String,ResourceLocation> blocks() {
        var result = new LinkedHashMap<String,ResourceLocation>();
        for (String block : BLOCKS.values()) for (String facing : ZombiesDeployment.FACING)
            result.put(block + "_" + facing, ResourceLocation.parse("codpattern:zombies_" + block));
        return result;
    }

    @Override public Map<String,String> horizontalFacings() {
        var result = new LinkedHashMap<String,String>();
        for (String block : BLOCKS.values()) for (String facing : ZombiesDeployment.FACING)
            result.put(block + "_" + facing, facing);
        return result;
    }

    @Override public Plan prepare(DeploymentWriter.Base base, DeploymentWriter.Candidate candidate,
                                  Map<String,Optional<String>> previous) {
        return new Plan(Map.of(), placements(base.elements()), placements(candidate.elements()));
    }

    static List<Placement> placements(List<Element> elements) {
        var result = new ArrayList<Placement>();
        for (Element element : elements) {
            var block = BLOCKS.get(element.layer());
            if (block == null) continue;
            String facing = element.fields().get("facing").get(0);
            result.add(new Placement(element.id(), block + "_" + facing, element.anchors().get("pos")));
        }
        return result;
    }
}
