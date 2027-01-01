package com.cdp.codpattern.app.zombies.deploy.v2;

import com.cdp.codpattern.app.match.deployment.api.DeploymentData.Element;
import com.cdp.codpattern.app.match.deployment.api.DeploymentResources;
import com.cdp.codpattern.app.match.deployment.api.DeploymentWriter;
import com.cdp.codpattern.app.match.persistence.MapDefinitionCodec;
import com.cdp.codpattern.compat.fpsmatch.data.zombies.ZombiesDefinitionPolicy;
import com.cdp.codpattern.compat.fpsmatch.data.zombies.ZombiesMapData.MapData;
import com.google.gson.JsonObject;
import net.minecraft.resources.ResourceLocation;

import java.util.*;
import java.util.function.Function;

/** Native object IDs are also the durable ownership keys. No direct level writes. */
enum ZombiesFacilities implements DeploymentResources {
    INSTANCE;
    private static final Map<String,String> BLOCKS = Map.of(
            "weaponWalls", "weapon_wall_box", "ammoBoxes", "ammo_box", "armorStations", "armor_station_box",
            "powerSwitch", "power_switch", "sodaMachines", "soda_machine_box",
            "ultimateMachines", "ultimate_machine_box", "mysteryBoxes", "mystery_box");

    static ResourceLocation material(String layer) {
        return ResourceLocation.parse("codpattern:zombies_" + Objects.requireNonNull(BLOCKS.get(layer)));
    }

    @Override public Map<String,String> files() { return Map.of(); }

    @Override public Map<String,ResourceLocation> blocks() {
        var result = new LinkedHashMap<String,ResourceLocation>();
        for (String layer : BLOCKS.keySet()) for (String facing : ZombiesDeployment.FACING)
            result.put(BLOCKS.get(layer) + "_" + facing, material(layer));
        return result;
    }

    @Override public Map<String,String> horizontalFacings() {
        var result = new LinkedHashMap<String,String>();
        for (String block : BLOCKS.values()) for (String facing : ZombiesDeployment.FACING)
            result.put(block + "_" + facing, facing);
        return result;
    }

    @Override
    public Optional<Function<JsonObject, List<Placement>>> managementLayout() {
        return Optional.of(definition -> {
            String dimension = definition.get("levelName").getAsString();
            for (String layer : BLOCKS.keySet()) {
                for (var row : ZombiesDefinitionPolicy.records(definition, layer)) {
                    if (layer.equals("powerSwitch") && row.has("block")
                            && !"codpattern:zombies_power_switch".equals(row.get("block").getAsString()))
                        throw new IllegalArgumentException("Unsupported power switch material");
                    if (!dimension.equals(row.get("dimension").getAsString()))
                        throw new IllegalArgumentException("Facility dimension differs from map");
                }
            }
            // Use the same normalization of legacy facings, object IDs and omitted fields as the reader.
            var canonical = MapDefinitionCodec.encode(MapData.CODEC, MapDefinitionCodec.decode(MapData.CODEC, definition));
            return placements(ZombiesEdit.read(canonical, "management"));
        });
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
