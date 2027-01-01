package com.cdp.codpattern.app.zombies.deploy.v2;

import com.cdp.codpattern.app.match.deployment.api.DeploymentData.Element;
import com.cdp.codpattern.app.match.deployment.api.DeploymentDescriptor.*;
import com.cdp.codpattern.app.match.deployment.api.DeploymentValidator;
import com.cdp.codpattern.app.match.deployment.api.DeploymentWriter;
import com.cdp.codpattern.app.match.model.RoomId;
import com.cdp.codpattern.app.match.persistence.MapDefinitionCodec;
import com.cdp.codpattern.app.zombies.map.ZombiesMapSnapshot;
import com.cdp.codpattern.app.zombies.map.object.ZombiesBarrierData;
import com.cdp.codpattern.app.zombies.service.ZombiesBarrierBlockRuntimeService;
import com.cdp.codpattern.app.zombies.validation.*;
import com.cdp.codpattern.compat.fpsmatch.data.zombies.ZombiesMapData.MapData;
import com.cdp.codpattern.config.zombies.ZombiesBarrierGroupsConfig;
import com.cdp.codpattern.config.zombies.ZombiesConfigPaths;
import com.google.gson.*;
import com.mojang.serialization.JsonOps;
import net.minecraft.core.BlockPos;
import net.minecraftforge.server.ServerLifecycleHooks;

import java.nio.charset.StandardCharsets;
import java.util.*;

import static com.cdp.codpattern.app.zombies.deploy.v2.ZombiesDeployment.SCHEMA;
import static com.cdp.codpattern.compat.fpsmatch.data.zombies.ZombiesDefinitionPolicy.records;

/** The canonical projection is always derived from native objects, never from the survivor team. */
enum ZombiesEdit implements DeploymentWriter, DeploymentValidator {
    INSTANCE;

    // Only unfinished requirements can be deferred. Broken references and invalid field values
    // are errors even when the rest of the layout has not yet been populated.
    private static final Set<String> DEFERRED = Set.of("map.missing_endtp", "map.missing_initial_spawn",
            "map.missing_group_0_zombie_spawn", "map.missing_power_switch", "map.missing_barrier",
            "map.missing_weapon_wall", "map.missing_ammo_box", "map.missing_armor_station",
            "map.missing_soda_machine", "map.missing_ultimate_machine");

    static String survivor(String revision, int index) {
        var key = revision + "|initialSpawns|" + index;
        return "survivor-" + UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8));
    }

    static List<Element> read(JsonObject document, String revision) {
        var result = new ArrayList<Element>();
        var ids = new HashSet<String>();
        for (var row : records(document, "windows")) check(ids, row.get("objectId").getAsString());
        for (var layer : SCHEMA.layers()) {
            int index = 0;
            for (var row : records(document, layer.id())) {
                String id = layer.id().equals("initialSpawns") ? survivor(revision, index++) : row.get("objectId").getAsString();
                check(ids, id);
                var anchors = new LinkedHashMap<String,BlockPos>();
                for (String key : layer.anchors().keySet())
                    anchors.put(key, row.has(key) ? position(row, key) :
                            key.equals("interactionPos") ? anchors.getOrDefault("pos", BlockPos.ZERO) : BlockPos.ZERO);
                var fields = new LinkedHashMap<String,List<String>>();
                for (var field : layer.fields()) {
                    String key = field.id();
                    if (field.kind() == Kind.TABLE) {
                        if (!row.has(key)) continue;
                        var values = new ArrayList<String>();
                        new TreeMap<>(row.getAsJsonObject(key).asMap()).forEach((k,v) -> {
                            values.add(k);
                            values.add(v.getAsString());
                        });
                        if (!values.isEmpty()) fields.put(key, values);
                    } else {
                        String value = row.has(key) ? row.get(key).getAsString() : defaultValue(layer, field);
                        if (!value.isEmpty()) fields.put(key, List.of(value));
                    }
                }
                result.add(new Element(id, layer.id(), "global", anchors, angle(row, "yaw"), angle(row, "pitch"), fields));
            }
        }
        return List.copyOf(result);
    }

    private static void check(Set<String> ids, String id) {
        if (id.isBlank() || !ids.add(id)) throw new IllegalArgumentException("Ambiguous Zombies object ID");
    }

    private static String defaultValue(Layer layer, Field field) {
        if (layer.id().equals("barriers")) {
            if (field.id().equals("group")) return "1";
            if (field.id().equals("entryId")) return "0";
        }
        return field.initial();
    }

    private static BlockPos position(JsonObject row, String key) {
        return BlockPos.CODEC.parse(JsonOps.INSTANCE, row.get(key)).result().orElseThrow();
    }

    private static float angle(JsonObject row, String key) {
        float value = row.has(key) ? row.get(key).getAsFloat() : 0;
        if (key.equals("pitch")) return net.minecraft.util.Mth.clamp(value, -90f, 90f);
        return Math.abs(value) <= 360 ? value : net.minecraft.util.Mth.wrapDegrees(value);
    }

    private static void set(JsonObject row, String key, BlockPos point) {
        if (!row.has(key) || !point.equals(position(row, key)))
            row.add(key, BlockPos.CODEC.encodeStart(JsonOps.INSTANCE, point).result().orElseThrow());
    }

    private record Original(JsonObject raw, Element element) {}

    @Override public Prepared prepare(Base base, Candidate result) {
        var persisted = base.persisted().deepCopy();
        // Registration has already validated the source document. Reconstruct only its native projection.
        var decoded = MapDefinitionCodec.decode(MapData.CODEC, persisted);
        var canonical = MapDefinitionCodec.encode(MapData.CODEC, decoded);
        if (!canonical.equals(base.runtime()) || !base.elements().equals(read(canonical, base.revision())))
            throw new IllegalArgumentException("Zombies definition changed");
        var area = persisted.getAsJsonObject("areaData");
        // The native codec omits a corner at the origin. Untouched area JSON is protected on save.
        if (!decoded.areaData().pos1().equals(result.first())) set(area, "Position1", result.first());
        if (!decoded.areaData().pos2().equals(result.second())) set(area, "Position2", result.second());
        for (var layer : SCHEMA.layers()) {
            if (!result.touchedLayers().contains(layer.id())) continue;
            var rows = records(persisted, layer.id());
            var before = new HashMap<String,Original>();
            for (Element old : base.elements()) if (old.layer().equals(layer.id()))
                before.put(old.id(), new Original(rows.get(before.size()), old));
            var output = new JsonArray();
            for (Element next : result.elements()) if (next.layer().equals(layer.id())) {
                var original = before.get(next.id());
                output.add(update(layer, original, next, base.dimension()));
            }
            if (layer.cardinality() == Cardinality.SINGLE) {
                if (output.size() > 1) throw new IllegalArgumentException("Only one power switch");
                if (output.isEmpty()) persisted.remove(layer.id()); else persisted.add(layer.id(), output.get(0));
            } else persisted.add(layer.id(), output);
        }
        // Verify hidden identities, too. The host validates our full persisted document before publication.
        var ids = new HashSet<String>();
        for (var window : records(persisted, "windows")) check(ids, window.get("objectId").getAsString());
        for (var item : result.elements()) check(ids, item.id());
        var data = MapDefinitionCodec.decode(MapData.CODEC, persisted);
        var runtime = MapDefinitionCodec.encode(MapData.CODEC, data);
        return new Prepared(persisted, runtime);
    }

    private static JsonObject update(Layer layer, Original original, Element next, String dimension) {
        var old = original == null ? null : original.element();
        var row = original == null ? new JsonObject() : original.raw().deepCopy();
        if (old == null) {
            if (!layer.id().equals("initialSpawns")) row.addProperty("objectId", next.id());
            row.addProperty("dimension", dimension);
        }
        next.anchors().forEach((key, pos) -> {
            if (old == null || !pos.equals(old.anchors().get(key))
                    || key.equals("interactionPos") && !row.has(key) && !pos.equals(next.anchors().get("pos")))
                set(row, key, pos);
        });
        if (layer.shape() == Shape.POINT) {
            if (old == null || old.yaw() != next.yaw()) row.addProperty("yaw", next.yaw());
            if (old == null || old.pitch() != next.pitch()) row.addProperty("pitch", next.pitch());
        }
        for (var field : layer.fields()) {
            String key = field.id();
            var values = next.fields().getOrDefault(key, List.of());
            if (old != null && old.fields().getOrDefault(key, List.of()).equals(values)) continue;
            if (values.isEmpty()) {
                if (field.required()) throw new IllegalArgumentException("Missing " + key);
                row.remove(key);
                continue;
            }
            String value = values.get(0);
            switch (field.kind()) {
                case INTEGER -> row.addProperty(key, Integer.parseInt(value));
                case DECIMAL -> row.addProperty(key, Double.parseDouble(value));
                case BOOLEAN -> row.addProperty(key, Boolean.parseBoolean(value));
                case TABLE -> row.add(key, prices(values));
                default -> row.addProperty(key, value);
            }
        }
        return row;
    }

    private static JsonObject prices(List<String> values) {
        if ((values.size() & 1) != 0 || values.size() > 128)
            throw new IllegalArgumentException("Expected at most 64 complete price rows");
        var table = new JsonObject();
        for (int i = 0; i < values.size(); i += 2) {
            String level = values.get(i);
            String raw = values.get(i + 1);
            int cost = Integer.parseInt(raw);
            if (!ZombiesMapValidator.validWeaponLevel(level) || table.has(level) || cost < 0
                    || !Integer.toString(cost).equals(raw)) throw new IllegalArgumentException("Invalid ammo prices");
            table.addProperty(level, cost);
        }
        return table;
    }

    @Override public List<Issue> validateInput(Base base, Candidate candidate) {
        var issues = new ArrayList<Issue>();
        for (var element : candidate.elements()) {
            if (!element.layer().equals("ammoBoxes")) continue;
            try {
                prices(element.fields().getOrDefault("pricesByWeaponLevel", List.of()));
            } catch (IllegalArgumentException invalidPrice) {
                issues.add(new Issue("invalid_target", ZombiesDeployment.PREFIX + "error.price",
                        List.of(), element.id(), "pricesByWeaponLevel"));
            }
        }
        return List.copyOf(issues);
    }

    static boolean ready(MapData data, ZombiesBarrierGroupsConfig rules) {
        var objects = data.objects();
        return rules.errors().isEmpty()
                && rules.bindingIssues(objects.barriers(), objects.zombieSpawns(), objects.initialSpawns()).isEmpty()
                && errors(data, rules).isEmpty()
                && ZombiesObjectOccupancy.windowsFit(objects, data.levelName(), data.areaData().getBlockInclusiveAABB())
                && !ZombiesObjectOccupancy.hasOccupiedPositionConflict(objects);
    }

    private static List<ZombiesValidationIssue> errors(MapData data, ZombiesBarrierGroupsConfig rules) {
        var snapshot = ZombiesMapSnapshot.fromMapObjects(RoomId.of("zombies", data.mapName()),
                data.mapName(), data.endtp().isPresent(), data.levelName(),
                ZombiesMapSnapshot.BoundsSnapshot.fromAreaData(data.areaData()), rules.resolveObjects(data.objects()));
        return new ZombiesMapValidator(ZombiesMapValidationProfile.MVP3_FULL_INITIAL).validate(snapshot).errors();
    }

    private static ZombiesBarrierGroupsConfig rules(String name) {
        var server = ServerLifecycleHooks.getCurrentServer();
        if (server == null) return ZombiesBarrierGroupsConfig.empty();
        return ZombiesBarrierGroupsConfig.inspect(ZombiesConfigPaths.zombiesMapBarrierGroups(server, name));
    }

    @Override public List<Issue> validate(Prepared prepared, Candidate candidate, Purpose purpose) {
        var data = MapDefinitionCodec.decode(MapData.CODEC, prepared.runtime());
        var rules = rules(data.mapName());
        var issues = new LinkedHashSet<Issue>();
        var objects = data.objects();
        // A rule subject such as barrier.group_2 describes the rule file. It can have
        // the same spelling as a real object, but only missing bindings identify one.
        var checks = new ArrayList<ZombiesValidationIssue>();
        for (var fileError : rules.fileValidationIssues()) issues.add(issue(fileError.code().key(), ""));
        for (var binding : rules.bindingIssues(objects.barriers(), objects.zombieSpawns(), objects.initialSpawns())) {
            String code = binding.code().key();
            if (code.equals("map.missing_barrier_group_rules") || code.equals("map.missing_barrier_entry_rules"))
                checks.add(binding);
            else issues.add(problem(code, "", ""));
        }
        checks.addAll(errors(data, rules));
        var barriers = new HashMap<String,ZombiesBarrierData>();
        for (var barrier : objects.barriers()) barriers.put(barrier.objectId(),barrier);
        var byId = new HashMap<String,Element>();
        for (var element : candidate.elements()) byId.put(element.id(), element);
        for (var error : checks) {
            String code = error.code().key();
            if (DEFERRED.contains(code)) {
                if (purpose != Purpose.SAVE) issues.add(issue(code, ""));
                continue;
            }
            String subject = error.subject();
            int separator = subject.indexOf('.');
            // Bare subjects are room-wide totals. Anonymous player spawns use a
            // feature key in native diagnostics, never an editable object ID.
            if (separator < 0 || subject.equals("spawn.initialSpawn")) {
                issues.add(problem(code, "", ""));
                continue;
            }
            String subjectType = subject.substring(0, separator);
            String id = subject.substring(separator + 1);
            Element target = byId.get(id);
            var barrier = barriers.get(id);
            if (barrier != null && (subjectType.equals("barrier_cost") || code.equals("map.missing_barrier_group_rules")
                    || code.equals("map.missing_barrier_entry_rules"))) {
                // An unresolved binding has a non-purchasable cost of -1. Its rule-file error or
                // binding is the actionable problem. A price is never stored in the barrier layer.
                if (rules.errors().isEmpty()) {
                    boolean missingGroup = rules.rule(barrier.group()).isEmpty();
                    String group = Integer.toString(barrier.group());
                    issues.add(new Issue("invalid_target", ZombiesDeployment.PREFIX
                            + (missingGroup ? "error.binding" : "error.binding_entry"),
                            missingGroup ? List.of(group) : List.of(group,Integer.toString(barrier.entryId())),
                            id, missingGroup ? "group" : "entryId"));
                }
                continue;
            }
            if (barrier != null && code.equals("map.invalid_barrier")) {
                var geometry = geometryIssue(subjectType,barrier);
                if (geometry != null) {
                    issues.add(geometry);
                    continue;
                }
            }
            String field = switch (code) {
                case "map.missing_barrier_group_rules", "map.invalid_player_spawn" -> "group";
                case "map.missing_barrier_entry_rules", "map.invalid_barrier_entry_item" -> "entryId";
                case "map.invalid_ammo_box" -> "pricesByWeaponLevel";
                case "map.invalid_barrier" -> switch (subjectType) {
                    case "barrier_group" -> "group";
                    case "barrier_players" -> "blocksPlayersOnly";
                    default -> "";
                };
                case "map.invalid_zombie_spawn" -> "weight";
                default -> "";
            };
            issues.add(problem(code, target == null ? "" : target.id(), target == null ? "" : field));
        }
        var bounds = data.areaData().getBlockInclusiveAABB();
        if (!ZombiesObjectOccupancy.windowsFit(objects, data.levelName(), bounds))
            issues.add(issue("map.hidden_window", ""));
        for (Element element : candidate.elements()) {
            for (var pos : element.anchors().values()) if (!bounds.contains(pos.getCenter()))
                issues.add(issue("map.object_out_of_bounds", element.id()));
        }
        ZombiesObjectOccupancy.firstConflict(objects).ifPresent(conflict -> {
            String id = candidate.elements().stream().filter(e -> e.layer().equals(conflict.layer()))
                    .skip(conflict.index()).findFirst().map(Element::id).orElse("");
            issues.add(new Issue("invalid_target", ZombiesDeployment.PREFIX + "error.occupied",
                    List.of(conflict.position().toShortString()), id, conflict.field()));
        });
        return List.copyOf(issues);
    }

    private static Issue geometryIssue(String type, ZombiesBarrierData barrier) {
        String reason;
        List<String> args;
        int width = ZombiesBarrierBlockRuntimeService.MAX_HORIZONTAL_LENGTH;
        // A cell count over 32 x 8 also exceeds a dimension. Report the same corrective action once.
        if (type.equals("barrier_cells")) {
            type = ZombiesBarrierBlockRuntimeService.geometry(barrier).horizontalLength() > width
                    ? "barrier_length" : "barrier_height";
        }
        switch (type) {
            case "barrier_plane" -> { reason = "plane"; args = List.of(); }
            case "barrier_height" -> {
                reason = "height";
                args = List.of(Integer.toString(ZombiesBarrierBlockRuntimeService.MIN_HEIGHT),
                        Integer.toString(ZombiesBarrierBlockRuntimeService.MAX_HEIGHT));
            }
            case "barrier_length" -> { reason = "length"; args = List.of(Integer.toString(width)); }
            default -> { return null; }
        }
        return new Issue("invalid_target",ZombiesDeployment.PREFIX + "error.barrier_" + reason,
                args,barrier.objectId(),"areaTo");
    }

    private static Issue problem(String code, String id, String field) {
        String key = switch (code) {
            case "map.unknown_spawn_group", "map.unknown_player_spawn_group" -> "spawn_group";
            case "map.invalid_ammo_box" -> "price";
            default -> "invalid";
        };
        return new Issue("invalid_target", ZombiesDeployment.PREFIX + "error." + key,
                key.equals("invalid") ? List.of(code) : List.of(), id, field);
    }

    private static Issue issue(String detail, String id) {
        return new Issue("invalid_target", ZombiesDeployment.PREFIX + "error.invalid", List.of(detail), id, "");
    }
}
