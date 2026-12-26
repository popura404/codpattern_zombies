package com.cdp.codpattern.compat.fpsmatch.data.zombies;

import com.cdp.codpattern.app.match.management.MapDefinitionComparison;
import com.cdp.codpattern.app.match.persistence.MapDefinitionCodec;
import com.cdp.codpattern.compat.fpsmatch.data.zombies.ZombiesMapData.MapData;
import com.cdp.codpattern.config.storage.MapStorageRegistration;
import com.google.gson.*;
import net.minecraft.resources.ResourceLocation;

import java.util.*;

/** Keep unmodelled data on normal save, shutdown and rename, including nested upgrade records.
 * The deployment writer has its own trusted baseline IDs for the anonymous survivor array. */
public final class ZombiesDefinitionPolicy implements MapStorageRegistration.DefinitionPolicy {
    public static final ZombiesDefinitionPolicy INSTANCE = new ZombiesDefinitionPolicy();
    private ZombiesDefinitionPolicy() {}

    // The original 0.11.0b interface lacks the opt-in, so this method intentionally has no @Override.
    public boolean requireUnchangedBatchDefinition() { return true; }

    private static final boolean HOST_CHECKS_BATCH = hostChecksBatch();
    private static final ThreadLocal<Boolean> LEGACY_BATCH = new ThreadLocal<>();

    private static boolean hostChecksBatch() {
        try {
            MapStorageRegistration.DefinitionPolicy.class.getMethod("requireUnchangedBatchDefinition");
            return true;
        } catch (NoSuchMethodException original) {
            return false;
        }
    }

    /** The legacy host calls preserveExtensions synchronously on the same validated disk snapshot. */
    static void writeBatch(Runnable save) {
        if (HOST_CHECKS_BATCH) {
            save.run();
            return;
        }
        LEGACY_BATCH.set(true);
        try { save.run(); }
        finally { LEGACY_BATCH.remove(); }
    }

    private static final Set<String> COLLECTIONS = Set.of("initialSpawns", "zombieSpawns", "barriers",
            "weaponWalls", "ammoBoxes", "armorStations", "powerSwitch", "sodaMachines",
            "ultimateMachines", "mysteryBoxes", "windows");

    @Override
    public void accept(JsonObject json) {
        if (json.has("schemaVersion")) integer(json.get("schemaVersion"));
        if (json.has("gameType") && !json.getAsJsonPrimitive("gameType").isString())
            throw new IllegalArgumentException("Invalid game type");
        var data = MapDefinitionCodec.decode(MapData.CODEC, json);
        if (!"zombies".equals(data.gameType()) || data.schemaVersion() != 1 ||
                ResourceLocation.tryParse(data.levelName()) == null)
            throw new IllegalArgumentException("Invalid Zombies definition");
        var encoded = MapDefinitionCodec.encode(MapData.CODEC, data);
        // optionalFieldOf may silently default a malformed array or a malformed member.
        for (String field : COLLECTIONS) {
            if (!json.has(field)) continue;
            var input = records(json, field);
            if (input.size() != records(encoded, field).size())
                throw new IllegalArgumentException("Unreadable Zombies collection " + field);
            for (var row : input) {
                if (!field.equals("initialSpawns") && (!row.getAsJsonPrimitive("objectId").isString()
                        || row.get("objectId").getAsString().isBlank()))
                    throw new IllegalArgumentException("Invalid objectId in " + field);
                if (!row.getAsJsonPrimitive("dimension").isString()
                        || ResourceLocation.tryParse(row.get("dimension").getAsString()) == null)
                    throw new IllegalArgumentException("Invalid dimension in " + field);
                for (String position : List.of("pos", "areaFrom", "areaTo", "interactionPos"))
                    if (row.has(position)) position(row.get(position));
                for (String number : List.of("group", "entryId", "cost", "armorLevel", "buyCost", "maxUpgradeLevel"))
                    if (row.has(number)) integer(row.get(number));
                for (String number : List.of("weight", "yaw", "pitch", "damageTakenMultiplier"))
                    if (row.has(number) && (!row.getAsJsonPrimitive(number).isNumber()
                            || !Double.isFinite(row.get(number).getAsDouble())))
                        throw new IllegalArgumentException("Invalid " + number);
                for (String flag : List.of("blocksPlayersOnly", "requiresPower"))
                    if (row.has(flag) && !row.getAsJsonPrimitive(flag).isBoolean())
                        throw new IllegalArgumentException("Invalid " + flag);
                if (row.has("pricesByWeaponLevel")) row.getAsJsonObject("pricesByWeaponLevel").entrySet()
                        .forEach(e -> integer(e.getValue()));
                if (row.has("levels")) for (var entry : row.getAsJsonObject("levels").entrySet()) {
                    var level = entry.getValue().getAsJsonObject();
                    if (level.has("cost")) integer(level.get("cost"));
                    if (level.has("damageMultiplier") && (!level.getAsJsonPrimitive("damageMultiplier").isNumber()
                            || !Double.isFinite(level.get("damageMultiplier").getAsDouble())))
                        throw new IllegalArgumentException("Invalid multiplier");
                }
            }
        }
        var area = json.getAsJsonObject("areaData");
        for (String key : List.of("Position1", "Position2")) if (area.has(key)) position(area.get(key));
        if (json.has("endtp") && data.endtp().isEmpty())
            throw new IllegalArgumentException("Invalid end teleport");
    }

    private static void integer(JsonElement value) {
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) throw new IllegalArgumentException("Integer required");
        value.getAsBigDecimal().intValueExact();
    }

    private static void position(JsonElement value) {
        if (value.getAsJsonArray().size() != 3) throw new IllegalArgumentException("Invalid position");
        value.getAsJsonArray().forEach(ZombiesDefinitionPolicy::integer);
    }

    public static List<JsonObject> records(JsonObject definition, String field) {
        if (!definition.has(field)) return List.of();
        if ("powerSwitch".equals(field)) return List.of(definition.getAsJsonObject(field));
        var values = new ArrayList<JsonObject>();
        for (var e : definition.getAsJsonArray(field)) values.add(e.getAsJsonObject());
        return values;
    }

    @Override
    public void preserveExtensions(JsonObject previous, JsonObject encoded) {
        var canonical = MapDefinitionCodec.encode(MapData.CODEC, MapDefinitionCodec.decode(MapData.CODEC, previous));
        if (!HOST_CHECKS_BATCH && Boolean.TRUE.equals(LEGACY_BATCH.get())
                && !MapDefinitionComparison.compare(canonical, encoded).matches()) {
            throw new IllegalStateException("Zombies bulk save refused a changed map definition");
        }
        // Native editors cannot safely infer the old index of a moved anonymous point.
        for (String key : previous.keySet()) {
            var raw = previous.get(key);
            if (Objects.equals(canonical.get(key), encoded.get(key))) {
                encoded.add(key, raw.deepCopy());
                continue;
            }
            if (!COLLECTIONS.contains(key)) {
                if (encoded.has(key) && raw.isJsonObject() && encoded.get(key).isJsonObject())
                    opaque(raw.getAsJsonObject(), canonical.getAsJsonObject(key), encoded.getAsJsonObject(key));
                continue;
            }
            var originals = records(previous, key);
            var old = records(canonical, key);
            if ("initialSpawns".equals(key)) {
                for (var row : originals)
                    if (!Set.of("dimension", "pos", "yaw", "pitch", "group").containsAll(row.keySet()))
                        throw new IllegalArgumentException("Survivor changes require a deployment identity table");
                continue;
            }
            var byId = new HashMap<String,Integer>();
            for (int i = 0; i < old.size(); ++i)
                if (byId.put(old.get(i).get("objectId").getAsString(), i) != null)
                    throw new IllegalArgumentException("Ambiguous native identity");
            for (var row : records(encoded, key)) {
                Integer index = byId.get(row.get("objectId").getAsString());
                if (index != null) opaque(originals.get(index), old.get(index), row);
            }
        }
    }

    private static void opaque(JsonObject raw, JsonObject known, JsonObject target) {
        for (String key : raw.keySet()) {
            if (!known.has(key) && !target.has(key)) target.add(key, raw.get(key).deepCopy());
            else if (known.has(key) && target.has(key) && raw.get(key).isJsonObject()
                    && known.get(key).isJsonObject() && target.get(key).isJsonObject())
                opaque(raw.getAsJsonObject(key), known.getAsJsonObject(key), target.getAsJsonObject(key));
        }
    }
}
