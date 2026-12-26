package com.cdp.codpattern.app.zombies.deploy.v2;

import com.cdp.codpattern.app.match.deployment.api.*;
import com.cdp.codpattern.app.match.deployment.api.DeploymentData.Element;
import com.cdp.codpattern.app.match.deployment.api.DeploymentDescriptor.*;
import com.cdp.codpattern.app.match.persistence.MapDefinitionCodec;
import com.cdp.codpattern.compat.fpsmatch.data.zombies.ZombiesMapData;
import com.cdp.codpattern.compat.fpsmatch.map.zombies.ZombiesMap;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.InteractionHand;

import java.util.*;

enum ZombiesDeployment implements DeploymentProvider, DeploymentReader {
    INSTANCE;

    static final ResourceLocation TOOL = ResourceLocation.parse("codpattern_zombies:deploy");
    static final String COMPONENT = "codpattern_zombies:rotate";
    static final String PREFIX = "deployment.codpattern_zombies.zombies.";
    static final List<String> FACING = List.of("north", "east", "south", "west");
    private static final Field GROUP = integer("group", 0, 0);
    private static final Field COST = integer("cost", 0, 0);
    private static final Field POWER = new Field("requiresPower", Kind.BOOLEAN, true, "true", 0, 1, List.of(), "");
    static final DeploymentDescriptor SCHEMA = new DeploymentDescriptor("zombies",
            ResourceLocation.parse("codpattern_zombies:zombies"), 1, true, true, List.of(
            spawn("initialSpawns", GROUP),
            spawn("zombieSpawns", GROUP, new Field("weight", Kind.DECIMAL, true, "1", 0, Double.MAX_VALUE, List.of(), "")),
            barrier(),
            facility("weaponWalls"),
            facility("ammoBoxes", new Field("pricesByWeaponLevel", Kind.TABLE, false, "", 0, 64, List.of("level", "cost"), "")),
            facility("armorStations", new Field("armorLevel", Kind.INTEGER, true, "1", 1, 3, List.of(), ""),
                    integer("buyCost", 0, 0)),
            facility("powerSwitch", COST),
            facility("sodaMachines", new Field("buffId", Kind.ENUM, true, "double_health", 0, 1,
                    List.of("double_health","speed_boost","reactive_explosion","double_ammo","score_multiplier","headshot_damage"),
                    ""), COST, POWER),
            facility("ultimateMachines", POWER),
            facility("mysteryBoxes")
    ), EnumSet.allOf(Access.class), List.of(new DeploymentToolBinding(TOOL,
            ResourceLocation.parse("codpattern:zombies_deploy_tool"), Set.of(InteractionHand.MAIN_HAND),
            EnumSet.allOf(Access.class))));

    private static Field integer(String key, int min, int initial) {
        return new Field(key, Kind.INTEGER, true, Integer.toString(initial), min, Integer.MAX_VALUE, List.of(), "");
    }

    private static Layer spawn(String name, Field... fields) {
        return new Layer("spawns", name, Scope.GLOBAL, List.of("global"), Shape.POINT, Cardinality.MANY,
                8192, Map.of("pos", Pick.STANDING), List.of(fields), actions(Action.ROTATE), name, "");
    }

    private static EnumSet<Action> actions(Action... extras) {
        var result = EnumSet.of(Action.ADD, Action.MOVE, Action.EDIT, Action.DELETE, Action.CLEAR);
        Collections.addAll(result, extras);
        return result;
    }

    private static Layer barrier() {
        var anchors = new LinkedHashMap<String, Pick>();
        for (String key : List.of("areaFrom","areaTo","interactionPos")) anchors.put(key, Pick.ADJACENT);
        return new Layer("barriers", "barriers", Scope.GLOBAL, List.of("global"), Shape.OBJECT,
                Cardinality.MANY, 8192, anchors, List.of(new Field("name", Kind.TEXT, false, "", 0, 128, List.of(), ""),
                integer("group", 1, 2), integer("entryId", 0, 1)), actions(), "barriers", "");
    }

    private static Layer facility(String name, Field... extra) {
        var fields = new ArrayList<Field>();
        fields.add(new Field("facing", Kind.ENUM, true, "north", 0, 1, FACING, ""));
        Collections.addAll(fields, extra);
        boolean single = name.equals("powerSwitch");
        var anchors = new LinkedHashMap<String, Pick>();
        anchors.put("pos", Pick.ADJACENT);
        anchors.put("interactionPos", Pick.ADJACENT);
        return new Layer("facilities", name, Scope.GLOBAL, List.of("global"), Shape.OBJECT,
                single ? Cardinality.SINGLE : Cardinality.MANY, single ? 1 : 8192, anchors, fields,
                actions(Action.REPAIR), name, COMPONENT);
    }

    @Override public DeploymentDescriptor descriptor() { return SCHEMA; }
    @Override public DeploymentReader reader() { return this; }
    @Override public Optional<DeploymentWriter> writer() { return Optional.of(ZombiesEdit.INSTANCE); }
    @Override public Optional<DeploymentValidator> validator() { return Optional.of(ZombiesEdit.INSTANCE); }
    @Override public Optional<DeploymentResources> resources() { return Optional.of(ZombiesFacilities.INSTANCE); }

    @Override public List<Element> read(Context context) {
        var data = ZombiesMapData.mapToData((ZombiesMap) context.map());
        return ZombiesEdit.read(MapDefinitionCodec.encode(ZombiesMapData.MapData.CODEC, data), context.revision());
    }

    @Override public DeploymentSummary summary(Context context) {
        var map = (ZombiesMap) context.map();
        var data = ZombiesMapData.mapToData(map);
        var objects = data.objects();
        int[] sizes = { objects.initialSpawns().size(), objects.zombieSpawns().size(), objects.barriers().size(),
                objects.weaponWalls().size(), objects.ammoBoxes().size(), objects.armorStations().size(),
                objects.powerSwitch().isPresent() ? 1 : 0, objects.sodaMachines().size(),
                objects.ultimateMachines().size(), objects.mysteryBoxes().size() };
        var counts = new ArrayList<DeploymentSummary.Count>();
        for (int i = 0; i < SCHEMA.layers().size(); ++i)
            counts.add(new DeploymentSummary.Count(SCHEMA.layers().get(i).id(), "global", sizes[i]));
        return new DeploymentSummary(counts, ZombiesEdit.ready(data, map.serverConfig().getBarrierGroups()) ? "ready" : "not_ready");
    }
}
