package com.cdp.codpattern.app.zombies.validation;

import com.cdp.codpattern.app.zombies.map.ZombiesMapSnapshot;
import com.cdp.codpattern.app.zombies.map.ZombiesMatchSnapshot;
import com.cdp.codpattern.app.zombies.map.object.ZombiesSpawnGroupChanges;
import com.cdp.codpattern.app.zombies.service.ZombiesBarrierBlockRuntimeService;
import com.cdp.codpattern.app.zombies.service.ZombiesErrorCode;
import com.cdp.codpattern.app.zombies.item.ZombiesRequiredItem;
import net.minecraft.core.BlockPos;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

public final class ZombiesMapValidator {
    private static final ZombiesErrorCode MAP_MISSING_GROUP_ZERO_ZOMBIE_SPAWN =
            ZombiesErrorCode.of("map.missing_group_0_zombie_spawn");
    private static final ZombiesErrorCode MAP_DYNAMIC_PLAYER_SPAWN_UNSUPPORTED =
            ZombiesErrorCode.of("map.dynamic_player_spawn_unsupported");
    private static final ZombiesErrorCode MAP_DUPLICATE_OBJECT_ID =
            ZombiesErrorCode.of("map.duplicate_object_id");
    private static final ZombiesErrorCode MAP_OBJECT_MISSING_LOCATION =
            ZombiesErrorCode.of("map.object_missing_location");
    private static final ZombiesErrorCode MAP_OBJECT_DIMENSION_MISMATCH =
            ZombiesErrorCode.of("map.object_dimension_mismatch");
    private static final ZombiesErrorCode MAP_OBJECT_OUT_OF_BOUNDS =
            ZombiesErrorCode.of("map.object_out_of_bounds");
    private static final ZombiesErrorCode MAP_INVALID_BARRIER =
            ZombiesErrorCode.of("map.invalid_barrier");
    private static final ZombiesErrorCode MAP_INVALID_WEAPON_WALL =
            ZombiesErrorCode.of("map.invalid_weapon_wall");
    private static final ZombiesErrorCode MAP_INVALID_AMMO_BOX =
            ZombiesErrorCode.of("map.invalid_ammo_box");
    private static final ZombiesErrorCode MAP_INVALID_ARMOR_STATION =
            ZombiesErrorCode.of("map.invalid_armor_station");
    private static final ZombiesErrorCode MAP_INVALID_POWER_SWITCH =
            ZombiesErrorCode.of("map.invalid_power_switch");
    private static final ZombiesErrorCode MAP_MISSING_SODA_MACHINE =
            ZombiesErrorCode.of("map.missing_soda_machine");
    private static final ZombiesErrorCode MAP_INVALID_SODA_MACHINE =
            ZombiesErrorCode.of("map.invalid_soda_machine");
    private static final ZombiesErrorCode MAP_MISSING_ULTIMATE_MACHINE =
            ZombiesErrorCode.of("map.missing_ultimate_machine");
    private static final ZombiesErrorCode MAP_INVALID_ULTIMATE_MACHINE =
            ZombiesErrorCode.of("map.invalid_ultimate_machine");
    private static final ZombiesErrorCode MAP_MISSING_WEAPON_WALL =
            ZombiesErrorCode.of("map.missing_weapon_wall");
    private static final ZombiesErrorCode MAP_MISSING_AMMO_BOX =
            ZombiesErrorCode.of("map.missing_ammo_box");
    private static final ZombiesErrorCode MAP_MISSING_ARMOR_STATION =
            ZombiesErrorCode.of("map.missing_armor_station");
    private static final ZombiesErrorCode MAP_MISSING_BARRIER =
            ZombiesErrorCode.of("map.missing_barrier");
    private static final ZombiesErrorCode MAP_MISSING_POWER_SWITCH =
            ZombiesErrorCode.of("map.missing_power_switch");
    private static final Set<String> POWER_SWITCH_FEATURE_KEYS = Set.of(
            "powerswitch",
            "power_switch",
            "zombies_power_switch",
            "codpattern:zombies_power_switch");
    private static final Set<String> POWER_SWITCH_BLOCKS = Set.of("codpattern:zombies_power_switch");
    private static final Set<String> MVP3_INITIAL_BUFF_IDS = Set.of(
            "double_health",
            "speed_boost",
            "reactive_explosion",
            "double_ammo",
            "score_multiplier",
            "headshot_damage");
    private static final int MIN_GENERATION_COORDINATE = -30_000_000;
    private static final int MAX_GENERATION_COORDINATE = 30_000_000;

    private final ZombiesMapValidationProfile profile;

    public ZombiesMapValidator() {
        this(ZombiesMapValidationProfile.MVP1_MINIMAL);
    }

    public ZombiesMapValidator(ZombiesMapValidationProfile profile) {
        this.profile = profile == null ? ZombiesMapValidationProfile.MVP1_MINIMAL : profile;
    }

    public ZombiesMapValidationReport validate(ZombiesMatchSnapshot matchSnapshot) {
        Objects.requireNonNull(matchSnapshot, "matchSnapshot");
        return validate(matchSnapshot.mapSnapshot());
    }

    public ZombiesMapValidationReport validate(ZombiesMapSnapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        List<ZombiesValidationIssue> issues = validateSnapshotRules(snapshot);
        return new ZombiesMapValidationReport(snapshot.roomId(), profile.key(), issues);
    }

    public ZombiesMapValidationReport validate(
            ZombiesMapValidationContributor.ZombiesMapValidationContext context
    ) {
        Objects.requireNonNull(context, "context");
        ZombiesMapSnapshot snapshot = ZombiesMapSnapshot.fromContributorContext(context);
        List<ZombiesValidationIssue> issues = validateSnapshotRules(snapshot);
        for (ZombiesMapValidationContributor contributor : profile.contributors()) {
            List<ZombiesMapValidationContributor.ZombiesValidationIssue> contributed = contributor.validate(context);
            if (contributed == null) {
                continue;
            }
            contributed.stream()
                    .filter(Objects::nonNull)
                    .map(ZombiesValidationIssue::fromContributorIssue)
                    .forEach(issues::add);
        }
        return new ZombiesMapValidationReport(context.roomId(), profile.key(), issues);
    }

    private List<ZombiesValidationIssue> validateSnapshotRules(ZombiesMapSnapshot snapshot) {
        List<ZombiesValidationIssue> issues = new ArrayList<>();
        if (profile.requireEndTeleportPoint() && !snapshot.hasEndTeleportPoint()) {
            issues.add(ZombiesValidationIssue.error(
                    ZombiesErrorCode.MAP_MISSING_ENDTP,
                    "endtp",
                    "Zombies map requires a match end teleport point."));
        }
        int initialPlayerSpawnCount = initialPlayerSpawnCount(snapshot);
        if (profile.requireInitialPlayerSpawn() && initialPlayerSpawnCount <= 0) {
            issues.add(ZombiesValidationIssue.error(
                    ZombiesErrorCode.MAP_MISSING_INITIAL_SPAWN,
                    "spawn.INITIAL",
                    "Zombies map requires at least one group=0 INITIAL player spawn."));
        }
        if (profile.requireInitialZombieSpawn()
                && snapshot.spawns().stream().noneMatch(ZombiesMapValidator::validInitialZombieSpawn)) {
            issues.add(ZombiesValidationIssue.error(
                    MAP_MISSING_GROUP_ZERO_ZOMBIE_SPAWN,
                    "zombie_spawn.group_0",
                    "Zombies map requires at least one group=0 zombie spawn with positive weight."));
        }
        if (profile.rejectDynamicPlayerSpawns()) {
            snapshot.spawns().stream()
                    .filter(ZombiesMapSnapshot.SpawnSnapshot::dynamicPlayerSpawn)
                    .map(spawn -> ZombiesValidationIssue.error(
                            MAP_DYNAMIC_PLAYER_SPAWN_UNSUPPORTED,
                            subject("spawn", spawn.objectId(), spawn.featureKey()),
                            "Zombies MVP1 maps do not support dynamic player spawn kinds."))
                    .forEach(issues::add);
        }
        if (profile.requireUniqueObjectIds()) {
            addDuplicateObjectIdIssues(snapshot, issues);
        }
        addConditionalRuntimeRequirementIssues(snapshot, issues);
        addBarrierRequiredItemIssues(snapshot, issues);
        if (profile.validatePurchases()) {
            addPurchaseIssues(snapshot, issues);
        }
        if (profile.validateFullInitial()) {
            addFullInitialIssues(snapshot, issues);
        }
        return issues;
    }

    private static void addBarrierRequiredItemIssues(
            ZombiesMapSnapshot snapshot,
            List<ZombiesValidationIssue> issues
    ) {
        for (ZombiesMapSnapshot.BarrierSnapshot barrier : snapshot.barriers()) {
            if (barrier == null) {
                continue;
            }
            ZombiesRequiredItem.ParseResult result = ZombiesRequiredItem.parse(barrier.requiredItem());
            if (result.configured() && !result.valid()) {
                issues.add(ZombiesValidationIssue.error(
                        MAP_INVALID_BARRIER,
                        subject("barrier", barrier.objectId(), barrier.featureKey()),
                        "Barrier requiredItem is invalid: " + result.error()));
            }
        }
    }

    private static boolean validInitialZombieSpawn(ZombiesMapSnapshot.SpawnSnapshot spawn) {
        return spawn.zombieSpawn() && spawn.group() == 0 && Double.isFinite(spawn.weight()) && spawn.weight() > 0.0D;
    }

    private static int initialPlayerSpawnCount(ZombiesMapSnapshot snapshot) {
        int count = 0;
        for (ZombiesMapSnapshot.SpawnSnapshot spawn : snapshot.spawns()) {
            if (spawn.initialPlayerSpawn() && spawn.group() == 0) {
                count++;
            }
        }
        return count;
    }

    private static void addDuplicateObjectIdIssues(
            ZombiesMapSnapshot snapshot,
            List<ZombiesValidationIssue> issues
    ) {
        Map<String, String> seenSubjects = new LinkedHashMap<>();
        for (ZombiesMapSnapshot.SpawnSnapshot spawn : snapshot.spawns()) {
            addObjectId("spawn", spawn.objectId(), spawn.featureKey(), seenSubjects, issues);
        }
        for (ZombiesMapSnapshot.BarrierSnapshot barrier : snapshot.barriers()) {
            addObjectId("barrier", barrier.objectId(), barrier.featureKey(), seenSubjects, issues);
        }
        for (ZombiesMapSnapshot.WeaponWallSnapshot weaponWall : snapshot.weaponWalls()) {
            addObjectId("weapon_wall", weaponWall.objectId(), weaponWall.featureKey(), seenSubjects, issues);
        }
        for (ZombiesMapSnapshot.AmmoBoxSnapshot ammoBox : snapshot.ammoBoxes()) {
            addObjectId("ammo_box", ammoBox.objectId(), ammoBox.featureKey(), seenSubjects, issues);
        }
        for (ZombiesMapSnapshot.ArmorStationSnapshot armorStation : snapshot.armorStations()) {
            addObjectId("armor_station", armorStation.objectId(), armorStation.featureKey(), seenSubjects, issues);
        }
        for (ZombiesMapSnapshot.PowerSwitchSnapshot powerSwitch : snapshot.powerSwitches()) {
            addObjectId("power_switch", powerSwitch.objectId(), powerSwitch.featureKey(), seenSubjects, issues);
        }
        for (ZombiesMapSnapshot.SodaMachineSnapshot sodaMachine : snapshot.sodaMachines()) {
            addObjectId("soda_machine", sodaMachine.objectId(), sodaMachine.featureKey(), seenSubjects, issues);
        }
        for (ZombiesMapSnapshot.UltimateMachineSnapshot ultimateMachine : snapshot.ultimateMachines()) {
            addObjectId("ultimate_machine", ultimateMachine.objectId(), ultimateMachine.featureKey(), seenSubjects, issues);
        }
        for (ZombiesMapSnapshot.ObjectIdSnapshot object : snapshot.extraObjects()) {
            addObjectId("object", object.objectId(), object.featureKey(), seenSubjects, issues);
        }
    }

    private static void addPurchaseIssues(
            ZombiesMapSnapshot snapshot,
            List<ZombiesValidationIssue> issues
    ) {
        for (ZombiesMapSnapshot.WeaponWallSnapshot weaponWall : snapshot.weaponWalls()) {
            addWeaponWallIssues(weaponWall, issues);
        }
        for (ZombiesMapSnapshot.AmmoBoxSnapshot ammoBox : snapshot.ammoBoxes()) {
            String subject = subject("ammo_box", ammoBox.objectId(), ammoBox.featureKey());
            for (Map.Entry<String, Integer> entry : ammoBox.pricesByWeaponLevel().entrySet()) {
                if (Objects.requireNonNullElse(entry.getKey(), "").trim().isEmpty()) {
                    issues.add(ZombiesValidationIssue.error(
                            MAP_INVALID_AMMO_BOX,
                            subject,
                            "Ammo box price table contains an empty weapon level key."));
                }
                if (entry.getValue() == null || entry.getValue() < 0) {
                    issues.add(ZombiesValidationIssue.error(
                            MAP_INVALID_AMMO_BOX,
                            subject,
                            "Ammo box prices must be non-negative."));
                }
            }
        }
        for (ZombiesMapSnapshot.ArmorStationSnapshot armorStation : snapshot.armorStations()) {
            String subject = subject("armor_station", armorStation.objectId(), armorStation.featureKey());
            if (armorStation.armorLevel() <= 0 || armorStation.armorLevel() > 3) {
                issues.add(ZombiesValidationIssue.error(
                        MAP_INVALID_ARMOR_STATION,
                        subject,
                        "Armor station level must be 1, 2, or 3."));
            }
            if (armorStation.buyCost() < 0) {
                issues.add(ZombiesValidationIssue.error(
                        MAP_INVALID_ARMOR_STATION,
                        subject,
                        "Armor station cost must be non-negative."));
            }
        }
    }

    private static void addConditionalRuntimeRequirementIssues(
            ZombiesMapSnapshot snapshot,
            List<ZombiesValidationIssue> issues
    ) {
        boolean powerRequired = snapshot.sodaMachines().stream()
                .anyMatch(ZombiesMapSnapshot.SodaMachineSnapshot::requiresPower)
                || snapshot.ultimateMachines().stream()
                .anyMatch(ZombiesMapSnapshot.UltimateMachineSnapshot::requiresPower);
        if (powerRequired && snapshot.powerSwitches().stream().noneMatch(ZombiesMapValidator::validPowerSwitch)) {
            issues.add(ZombiesValidationIssue.error(
                    MAP_MISSING_POWER_SWITCH,
                    "power_switch",
                    "A valid power switch is required by at least one configured powered facility."));
        }

        addSpawnGroupIssues(snapshot, issues);
        addPlayerSpawnGroupIssues(snapshot, issues);
    }

    private static void addPlayerSpawnGroupIssues(ZombiesMapSnapshot snapshot, List<ZombiesValidationIssue> issues) {
        Set<Integer> groups = new java.util.TreeSet<>();
        Set<Integer> enabledByBarriers = new HashSet<>();
        Map<Integer, ZombiesSpawnGroupChanges> changesByBarrierGroup = new LinkedHashMap<>();
        for (var spawn : snapshot.spawns()) {
            if (spawn.zombieSpawn()) { continue; }
            if (spawn.group() < 0) {
                issues.add(ZombiesValidationIssue.error(ZombiesErrorCode.of("map.invalid_player_spawn"),
                        subject("spawn", spawn.objectId(), spawn.featureKey()),
                        "Player spawn group must be non-negative."));
            }
            if (spawn.initialPlayerSpawn() && spawn.group() >= 0) { groups.add(spawn.group()); }
        }
        for (var barrier : snapshot.barriers()) {
            String target = subject("barrier", barrier.objectId(), barrier.featureKey());
            var changes = barrier.playerSpawnGroupChanges();
            var previous = changesByBarrierGroup.putIfAbsent(barrier.group(), changes);
            if (!changes.valid()) {
                issues.add(ZombiesValidationIssue.error(ZombiesErrorCode.of("map.invalid_player_spawn_group_changes"), target,
                        "Player spawn targets must be non-negative and cannot be both enabled and disabled. Targets: "
                                + changes.referencedGroups() + "; conflicts: " + changes.conflicts()));
            }
            if (previous != null && !previous.equals(changes)) {
                issues.add(ZombiesValidationIssue.error(ZombiesErrorCode.of("map.invalid_player_spawn_group_changes"), target,
                        "Player spawn group actions differ within barrier link group " + barrier.group() + "."));
            }
            enabledByBarriers.addAll(changes.enable());
            for (int group : changes.referencedGroups()) {
                if (!groups.contains(group)) {
                    issues.add(ZombiesValidationIssue.error(ZombiesErrorCode.of("map.unknown_player_spawn_group"), target,
                            "Referenced player spawn group does not exist: " + group));
                }
            }
        }
        for (int group : groups) {
            if (group > 0 && !enabledByBarriers.contains(group)) {
                issues.add(ZombiesValidationIssue.warning(ZombiesErrorCode.of("map.player_spawn_group_never_enabled"),
                        "spawn.INITIAL.group_" + group, "No barrier enables player spawn group " + group + "."));
            }
        }
    }

    private static void addSpawnGroupIssues(ZombiesMapSnapshot snapshot, List<ZombiesValidationIssue> issues) {
        Set<Integer> groups = new java.util.TreeSet<>();
        Set<Integer> usableGroups = new HashSet<>();
        Set<Integer> enabledByBarriers = new HashSet<>();
        Map<Integer, ZombiesSpawnGroupChanges> changesByBarrierGroup = new LinkedHashMap<>();
        for (var spawn : snapshot.spawns()) {
            if (!spawn.zombieSpawn()) { continue; }
            groups.add(spawn.group());
            if (spawn.group() < 0 || !Double.isFinite(spawn.weight()) || spawn.weight() < 0) {
                issues.add(ZombiesValidationIssue.error(ZombiesErrorCode.of("map.invalid_zombie_spawn"),
                        subject("zombie_spawn", spawn.objectId(), spawn.featureKey()),
                        "Spawn group must be non-negative and weight must be finite and non-negative."));
            }
            if (Double.isFinite(spawn.weight()) && spawn.weight() > 0) { usableGroups.add(spawn.group()); }
        }
        for (var barrier : snapshot.barriers()) {
            String target = subject("barrier", barrier.objectId(), barrier.featureKey());
            var changes = barrier.spawnGroupChanges();
            var previous = changesByBarrierGroup.putIfAbsent(barrier.group(), changes);
            if (barrier.group() < 1) {
                issues.add(ZombiesValidationIssue.error(MAP_INVALID_BARRIER, target,
                        "Barrier link group must be positive: " + barrier.group()));
            }
            if (barrier.entryId() < 1) {
                issues.add(ZombiesValidationIssue.error(ZombiesErrorCode.of("map.missing_barrier_entry_rules"), target,
                        "Select a positive rule entryId for barrier group " + barrier.group() + "; legacy entry 0 is unselected."));
            }
            if (!changes.valid()) {
                issues.add(ZombiesValidationIssue.error(ZombiesErrorCode.of("map.invalid_spawn_group_changes"), target,
                        "Spawn targets must be non-negative and cannot be both enabled and disabled. Targets: "
                                + changes.referencedGroups() + "; conflicts: " + changes.conflicts()));
            }
            if (previous != null && !previous.equals(changes)) {
                issues.add(ZombiesValidationIssue.error(ZombiesErrorCode.of("map.invalid_spawn_group_changes"), target,
                        "Spawn group actions differ within barrier link group " + barrier.group() + "."));
            }
            enabledByBarriers.addAll(changes.enable());
            for (int group : changes.referencedGroups()) {
                if (!groups.contains(group)) {
                    issues.add(ZombiesValidationIssue.error(ZombiesErrorCode.of("map.unknown_spawn_group"), target,
                            "Referenced spawn group does not exist: " + group));
                } else if (!usableGroups.contains(group)) {
                    issues.add(ZombiesValidationIssue.warning(ZombiesErrorCode.of("map.spawn_group_without_usable_spawn"), target,
                            "Spawn group has no point with positive weight: " + group));
                }
            }
        }
        for (int group : groups) {
            if (group > 0 && !enabledByBarriers.contains(group)) {
                issues.add(ZombiesValidationIssue.warning(ZombiesErrorCode.of("map.spawn_group_never_enabled"),
                        "zombie_spawn.group_" + group, "No barrier enables spawn group " + group + "."));
            }
        }
    }

    private static boolean validPowerSwitch(ZombiesMapSnapshot.PowerSwitchSnapshot powerSwitch) {
        if (powerSwitch == null || powerSwitch.cost() < 0) {
            return false;
        }
        String featureKey = normalizeKey(powerSwitch.featureKey());
        String block = normalizeKey(powerSwitch.block());
        return POWER_SWITCH_FEATURE_KEYS.contains(featureKey)
                && POWER_SWITCH_BLOCKS.contains(block)
                && !normalizeKey(powerSwitch.dimensionId()).isEmpty()
                && powerSwitch.pos() != null;
    }

    private static void addWeaponWallIssues(
            ZombiesMapSnapshot.WeaponWallSnapshot weaponWall,
            List<ZombiesValidationIssue> issues
    ) {
        String subject = subject("weapon_wall", weaponWall.objectId(), weaponWall.featureKey());
        if (weaponWall.pos() == null && weaponWall.dimensionId().isBlank()) {
            issues.add(ZombiesValidationIssue.error(
                    MAP_INVALID_WEAPON_WALL,
                    subject,
                    "Weapon wall requires a deployment position."));
        }
    }

    private static void addFullInitialIssues(
            ZombiesMapSnapshot snapshot,
            List<ZombiesValidationIssue> issues
    ) {
        addFullInitialLocationIssues(snapshot, issues);

        for (ZombiesMapSnapshot.PowerSwitchSnapshot powerSwitch : snapshot.powerSwitches()) {
            addPowerSwitchIssues(powerSwitch, issues);
        }

        for (ZombiesMapSnapshot.BarrierSnapshot barrier : snapshot.barriers()) {
            String subject = subject("barrier", barrier.objectId(), barrier.featureKey());
            addBarrierRulesIssues(barrier, subject, issues);
            if (barrier.group() >= 2 && barrier.cost() < 0) {
                issues.add(ZombiesValidationIssue.error(
                        MAP_INVALID_BARRIER,
                        subject,
                        "Barrier groups unlocked by purchases require non-negative cost."));
            }
        }
        // Prices are entry-scoped; different entries in one linked group may have different costs.
        addBarrierOverlapIssues(snapshot, issues);
        addBarrierRoomCellBudgetIssues(snapshot, issues);

        for (ZombiesMapSnapshot.SodaMachineSnapshot sodaMachine : snapshot.sodaMachines()) {
            addSodaMachineIssues(sodaMachine, issues);
        }
        for (ZombiesMapSnapshot.UltimateMachineSnapshot ultimateMachine : snapshot.ultimateMachines()) {
            addUltimateMachineIssues(ultimateMachine, issues);
        }
    }

    private static void addFullInitialLocationIssues(
            ZombiesMapSnapshot snapshot,
            List<ZombiesValidationIssue> issues
    ) {
        String expectedDimensionId = expectedDimensionId(snapshot);
        ZombiesMapSnapshot.BoundsSnapshot mapBounds = snapshot.mapBounds();

        for (ZombiesMapSnapshot.SpawnSnapshot spawn : snapshot.spawns()) {
            addRequiredLocationIssues(
                    subject("spawn", spawn.objectId(), spawn.featureKey()),
                    spawn.dimensionId(),
                    spawn.pos(),
                    expectedDimensionId,
                    mapBounds,
                    issues);
        }
        for (ZombiesMapSnapshot.BarrierSnapshot barrier : snapshot.barriers()) {
            String barrierSubject = subject("barrier", barrier.objectId(), barrier.featureKey());
            addOptionalLocationIssues(
                    barrierSubject,
                    barrier.dimensionId(),
                    barrier.pos(),
                    expectedDimensionId,
                    mapBounds,
                    issues);
            addBarrierAreaLocationIssues(
                    barrierSubject,
                    barrier.dimensionId(),
                    barrier.areaFrom(),
                    barrier.areaTo(),
                    expectedDimensionId,
                    mapBounds,
                    issues);
        }
        for (ZombiesMapSnapshot.WeaponWallSnapshot weaponWall : snapshot.weaponWalls()) {
            addOptionalLocationIssues(
                    subject("weapon_wall", weaponWall.objectId(), weaponWall.featureKey()),
                    weaponWall.dimensionId(),
                    weaponWall.pos(),
                    expectedDimensionId,
                    mapBounds,
                    issues);
        }
        for (ZombiesMapSnapshot.AmmoBoxSnapshot ammoBox : snapshot.ammoBoxes()) {
            addOptionalLocationIssues(
                    subject("ammo_box", ammoBox.objectId(), ammoBox.featureKey()),
                    ammoBox.dimensionId(),
                    ammoBox.pos(),
                    expectedDimensionId,
                    mapBounds,
                    issues);
        }
        for (ZombiesMapSnapshot.ArmorStationSnapshot armorStation : snapshot.armorStations()) {
            addOptionalLocationIssues(
                    subject("armor_station", armorStation.objectId(), armorStation.featureKey()),
                    armorStation.dimensionId(),
                    armorStation.pos(),
                    expectedDimensionId,
                    mapBounds,
                    issues);
        }
        for (ZombiesMapSnapshot.PowerSwitchSnapshot powerSwitch : snapshot.powerSwitches()) {
            addRequiredLocationIssues(
                    subject("power_switch", powerSwitch.objectId(), powerSwitch.featureKey()),
                    powerSwitch.dimensionId(),
                    powerSwitch.pos(),
                    expectedDimensionId,
                    mapBounds,
                    issues);
        }
        for (ZombiesMapSnapshot.SodaMachineSnapshot sodaMachine : snapshot.sodaMachines()) {
            addRequiredLocationIssues(
                    subject("soda_machine", sodaMachine.objectId(), sodaMachine.featureKey()),
                    sodaMachine.dimensionId(),
                    sodaMachine.pos(),
                    expectedDimensionId,
                    mapBounds,
                    issues);
        }
        for (ZombiesMapSnapshot.UltimateMachineSnapshot ultimateMachine : snapshot.ultimateMachines()) {
            addRequiredLocationIssues(
                    subject("ultimate_machine", ultimateMachine.objectId(), ultimateMachine.featureKey()),
                    ultimateMachine.dimensionId(),
                    ultimateMachine.pos(),
                    expectedDimensionId,
                    mapBounds,
                    issues);
        }
        for (ZombiesMapSnapshot.ObjectIdSnapshot object : snapshot.extraObjects()) {
            addOptionalLocationIssues(
                    subject("object", object.objectId(), object.featureKey()),
                    object.dimensionId(),
                    object.pos(),
                    expectedDimensionId,
                    mapBounds,
                    issues);
        }
    }

    private static void addRequiredLocationIssues(
            String subject,
            String dimensionId,
            BlockPos pos,
            String expectedDimensionId,
            ZombiesMapSnapshot.BoundsSnapshot mapBounds,
            List<ZombiesValidationIssue> issues
    ) {
        if (normalizeKey(dimensionId).isEmpty() || pos == null) {
            issues.add(ZombiesValidationIssue.error(
                    MAP_OBJECT_MISSING_LOCATION,
                    subject,
                    "MVP3 zombies map entries require non-empty dimension and position."));
        }
        addLocationConsistencyIssues(subject, dimensionId, pos, expectedDimensionId, mapBounds, issues);
    }

    private static void addOptionalLocationIssues(
            String subject,
            String dimensionId,
            BlockPos pos,
            String expectedDimensionId,
            ZombiesMapSnapshot.BoundsSnapshot mapBounds,
            List<ZombiesValidationIssue> issues
    ) {
        boolean hasDimension = !normalizeKey(dimensionId).isEmpty();
        boolean hasPosition = pos != null;
        if (!hasDimension && !hasPosition) {
            return;
        }
        if (!hasDimension || !hasPosition) {
            issues.add(ZombiesValidationIssue.error(
                    MAP_OBJECT_MISSING_LOCATION,
                    subject,
                    "Located zombies map entries require both dimension and position."));
        }
        addLocationConsistencyIssues(subject, dimensionId, pos, expectedDimensionId, mapBounds, issues);
    }

    private static void addBarrierAreaLocationIssues(
            String subject,
            String dimensionId,
            BlockPos areaFrom,
            BlockPos areaTo,
            String expectedDimensionId,
            ZombiesMapSnapshot.BoundsSnapshot mapBounds,
            List<ZombiesValidationIssue> issues
    ) {
        boolean hasFrom = areaFrom != null;
        boolean hasTo = areaTo != null;
        if (!hasFrom && !hasTo) {
            return;
        }
        if (normalizeKey(dimensionId).isEmpty()) {
            issues.add(ZombiesValidationIssue.error(
                    MAP_OBJECT_MISSING_LOCATION,
                    subject,
                    "Barrier area requires a non-empty dimension."));
        }
        if (!hasFrom || !hasTo) {
            issues.add(ZombiesValidationIssue.error(
                    MAP_OBJECT_MISSING_LOCATION,
                    subject,
                    "Barrier area requires both areaFrom and areaTo."));
        }
        addLocationConsistencyIssues(subject + ".areaFrom", dimensionId, areaFrom, expectedDimensionId, mapBounds, issues);
        addLocationConsistencyIssues(subject + ".areaTo", dimensionId, areaTo, expectedDimensionId, mapBounds, issues);
    }

    private static void addBarrierRulesIssues(
            ZombiesMapSnapshot.BarrierSnapshot barrier,
            String subject,
            List<ZombiesValidationIssue> issues
    ) {
        if (barrier == null) {
            return;
        }
        if (barrier.group() < 1) {
            issues.add(ZombiesValidationIssue.error(
                    MAP_INVALID_BARRIER,
                    subject,
                    "Barrier group must be >= 1."));
        }
        if (barrier.cost() < 0) {
            issues.add(ZombiesValidationIssue.error(
                    MAP_INVALID_BARRIER,
                    subject,
                    "Barrier cost must be non-negative."));
        }
        if (!barrier.blocksPlayersOnly()) {
            issues.add(ZombiesValidationIssue.error(
                    MAP_INVALID_BARRIER,
                    subject,
                    "Barrier blocksPlayersOnly must stay true for player-only barrier blocks."));
        }
        if (barrier.areaFrom() == null || barrier.areaTo() == null) {
            return;
        }
        ZombiesBarrierBlockRuntimeService.BarrierGeometry geometry = barrierGeometry(barrier);
        if (!geometry.straightWall()) {
            issues.add(ZombiesValidationIssue.error(
                    MAP_INVALID_BARRIER,
                    subject,
                    "Barrier area endpoints must share X or Z coordinates."));
        }
        if (geometry.horizontalLength() > ZombiesBarrierBlockRuntimeService.MAX_HORIZONTAL_LENGTH) {
            issues.add(ZombiesValidationIssue.error(
                    MAP_INVALID_BARRIER,
                    subject,
                    "Barrier horizontal length " + geometry.horizontalLength()
                            + " exceeds max " + ZombiesBarrierBlockRuntimeService.MAX_HORIZONTAL_LENGTH + "."));
        }
        if (geometry.height() > ZombiesBarrierBlockRuntimeService.MAX_HEIGHT) {
            issues.add(ZombiesValidationIssue.error(
                    MAP_INVALID_BARRIER,
                    subject,
                    "Barrier height " + geometry.height()
                            + " exceeds max " + ZombiesBarrierBlockRuntimeService.MAX_HEIGHT + "."));
        }
        if (geometry.height() < ZombiesBarrierBlockRuntimeService.MIN_HEIGHT) {
            issues.add(ZombiesValidationIssue.error(
                    MAP_INVALID_BARRIER,
                    subject,
                    "Barrier height " + geometry.height()
                            + " is below min " + ZombiesBarrierBlockRuntimeService.MIN_HEIGHT + "."));
        }
        if (geometry.cellCount() > ZombiesBarrierBlockRuntimeService.MAX_CELLS_PER_BARRIER) {
            issues.add(ZombiesValidationIssue.error(
                    MAP_INVALID_BARRIER,
                    subject,
                    "Barrier cell count " + geometry.cellCount()
                            + " exceeds max " + ZombiesBarrierBlockRuntimeService.MAX_CELLS_PER_BARRIER + "."));
        }
    }

    private static void addBarrierOverlapIssues(
            ZombiesMapSnapshot snapshot,
            List<ZombiesValidationIssue> issues
    ) {
        Map<BarrierCellRef, String> subjectByCell = new LinkedHashMap<>();
        for (ZombiesMapSnapshot.BarrierSnapshot barrier : snapshot.barriers()) {
            if (barrier == null || barrier.dimensionId() == null || barrier.areaFrom() == null || barrier.areaTo() == null) {
                continue;
            }
            String subject = subject("barrier", barrier.objectId(), barrier.featureKey());
            for (BlockPos pos : barrierCells(barrier)) {
                BarrierCellRef cell = new BarrierCellRef(barrier.dimensionId(), pos);
                String previousSubject = subjectByCell.putIfAbsent(cell, subject);
                if (previousSubject != null && !previousSubject.equals(subject)) {
                    issues.add(ZombiesValidationIssue.error(
                            MAP_INVALID_BARRIER,
                            subject,
                            "Barrier overlaps " + previousSubject + " at "
                                    + cell.dimensionId() + " " + formatPos(pos) + "."));
                    break;
                }
            }
        }
    }

    private static void addBarrierRoomCellBudgetIssues(
            ZombiesMapSnapshot snapshot,
            List<ZombiesValidationIssue> issues
    ) {
        int totalCells = 0;
        for (ZombiesMapSnapshot.BarrierSnapshot barrier : snapshot.barriers()) {
            if (barrier == null || barrier.areaFrom() == null || barrier.areaTo() == null) {
                continue;
            }
            totalCells += barrierGeometry(barrier).cellCount();
        }
        if (totalCells > ZombiesBarrierBlockRuntimeService.MAX_CELLS_PER_ROOM) {
            issues.add(ZombiesValidationIssue.error(
                    MAP_INVALID_BARRIER,
                    "barrier",
                    "Total barrier cell count " + totalCells
                            + " exceeds room max " + ZombiesBarrierBlockRuntimeService.MAX_CELLS_PER_ROOM + "."));
        }
    }

    private static ZombiesBarrierBlockRuntimeService.BarrierGeometry barrierGeometry(
            ZombiesMapSnapshot.BarrierSnapshot barrier
    ) {
        BlockPos from = barrier.areaFrom();
        BlockPos to = barrier.areaTo();
        int horizontalLength = Math.max(Math.abs(from.getX() - to.getX()), Math.abs(from.getZ() - to.getZ())) + 1;
        int height = Math.abs(from.getY() - to.getY()) + 1;
        return new ZombiesBarrierBlockRuntimeService.BarrierGeometry(
                from.getX() == to.getX() || from.getZ() == to.getZ(),
                horizontalLength,
                height,
                horizontalLength * height);
    }

    private static List<BlockPos> barrierCells(ZombiesMapSnapshot.BarrierSnapshot barrier) {
        BlockPos from = barrier.areaFrom();
        BlockPos to = barrier.areaTo();
        int minX = Math.min(from.getX(), to.getX());
        int maxX = Math.max(from.getX(), to.getX());
        int minY = Math.min(from.getY(), to.getY());
        int maxY = Math.max(from.getY(), to.getY());
        int minZ = Math.min(from.getZ(), to.getZ());
        int maxZ = Math.max(from.getZ(), to.getZ());
        // Never enumerate a malformed cuboid or wrap Integer.MAX_VALUE in the inclusive loops.
        if (minX != maxX && minZ != maxZ
                || (long) maxX - minX >= ZombiesBarrierBlockRuntimeService.MAX_HORIZONTAL_LENGTH
                || (long) maxZ - minZ >= ZombiesBarrierBlockRuntimeService.MAX_HORIZONTAL_LENGTH
                || (long) maxY - minY >= ZombiesBarrierBlockRuntimeService.MAX_HEIGHT
                || maxX == Integer.MAX_VALUE || maxY == Integer.MAX_VALUE || maxZ == Integer.MAX_VALUE) return List.of();
        List<BlockPos> positions = new ArrayList<>();
        for (int x = minX; x <= maxX; x++) {
            for (int y = minY; y <= maxY; y++) {
                for (int z = minZ; z <= maxZ; z++) {
                    positions.add(new BlockPos(x, y, z));
                }
            }
        }
        return positions;
    }

    private static String formatPos(BlockPos pos) {
        return pos == null ? "" : pos.getX() + "," + pos.getY() + "," + pos.getZ();
    }

    private record BarrierCellRef(String dimensionId, BlockPos pos) {
        private BarrierCellRef {
            dimensionId = Objects.requireNonNullElse(dimensionId, "").trim();
            Objects.requireNonNull(pos, "pos");
        }
    }

    private static void addLocationConsistencyIssues(
            String subject,
            String dimensionId,
            BlockPos pos,
            String expectedDimensionId,
            ZombiesMapSnapshot.BoundsSnapshot mapBounds,
            List<ZombiesValidationIssue> issues
    ) {
        String normalizedDimensionId = normalizeKey(dimensionId);
        String normalizedExpectedDimensionId = normalizeKey(expectedDimensionId);
        if (!normalizedDimensionId.isEmpty()
                && !normalizedExpectedDimensionId.isEmpty()
                && !normalizedDimensionId.equals(normalizedExpectedDimensionId)) {
            issues.add(ZombiesValidationIssue.error(
                    MAP_OBJECT_DIMENSION_MISMATCH,
                    subject,
                    "Zombies map entry dimension must match the map and spawn dimension."));
        }
        if (pos == null) {
            return;
        }
        if (!insideGenerationBoundary(pos)) {
            issues.add(ZombiesValidationIssue.error(
                    MAP_OBJECT_OUT_OF_BOUNDS,
                    subject,
                    "Zombies map entry position is outside the supported generation boundary."));
        }
        if (mapBounds != null && !mapBounds.contains(pos)) {
            issues.add(ZombiesValidationIssue.error(
                    MAP_OBJECT_OUT_OF_BOUNDS,
                    subject,
                    "Zombies map entry position must be inside the map bounds."));
        }
    }

    private static String expectedDimensionId(ZombiesMapSnapshot snapshot) {
        String mapDimensionId = normalizeKey(snapshot.mapDimensionId());
        if (!mapDimensionId.isEmpty()) {
            return mapDimensionId;
        }
        for (ZombiesMapSnapshot.SpawnSnapshot spawn : snapshot.spawns()) {
            if (spawn.initialPlayerSpawn() && !normalizeKey(spawn.dimensionId()).isEmpty()) {
                return normalizeKey(spawn.dimensionId());
            }
        }
        for (ZombiesMapSnapshot.SpawnSnapshot spawn : snapshot.spawns()) {
            if (spawn.zombieSpawn() && !normalizeKey(spawn.dimensionId()).isEmpty()) {
                return normalizeKey(spawn.dimensionId());
            }
        }
        for (ZombiesMapSnapshot.SpawnSnapshot spawn : snapshot.spawns()) {
            if (!normalizeKey(spawn.dimensionId()).isEmpty()) {
                return normalizeKey(spawn.dimensionId());
            }
        }
        for (ZombiesMapSnapshot.PowerSwitchSnapshot powerSwitch : snapshot.powerSwitches()) {
            if (!normalizeKey(powerSwitch.dimensionId()).isEmpty()) {
                return normalizeKey(powerSwitch.dimensionId());
            }
        }
        for (ZombiesMapSnapshot.SodaMachineSnapshot sodaMachine : snapshot.sodaMachines()) {
            if (!normalizeKey(sodaMachine.dimensionId()).isEmpty()) {
                return normalizeKey(sodaMachine.dimensionId());
            }
        }
        for (ZombiesMapSnapshot.UltimateMachineSnapshot ultimateMachine : snapshot.ultimateMachines()) {
            if (!normalizeKey(ultimateMachine.dimensionId()).isEmpty()) {
                return normalizeKey(ultimateMachine.dimensionId());
            }
        }
        return "";
    }

    private static boolean insideGenerationBoundary(BlockPos pos) {
        return pos.getX() >= MIN_GENERATION_COORDINATE
                && pos.getX() <= MAX_GENERATION_COORDINATE
                && pos.getZ() >= MIN_GENERATION_COORDINATE
                && pos.getZ() <= MAX_GENERATION_COORDINATE;
    }

    private static void addPowerSwitchIssues(
            ZombiesMapSnapshot.PowerSwitchSnapshot powerSwitch,
            List<ZombiesValidationIssue> issues
    ) {
        String subject = subject("power_switch", powerSwitch.objectId(), powerSwitch.featureKey());
        if (powerSwitch.cost() < 0) {
            issues.add(ZombiesValidationIssue.error(
                    MAP_INVALID_POWER_SWITCH,
                    subject,
                    "Power switch cost must be non-negative."));
        }
        if (powerSwitch.featureKey().isBlank() || !POWER_SWITCH_FEATURE_KEYS.contains(normalizeKey(powerSwitch.featureKey()))) {
            issues.add(ZombiesValidationIssue.error(
                    MAP_INVALID_POWER_SWITCH,
                    subject,
                    "Power switch featureKey must identify a zombies power switch."));
        }
        if (powerSwitch.block().isBlank() || !POWER_SWITCH_BLOCKS.contains(normalizeKey(powerSwitch.block()))) {
            issues.add(ZombiesValidationIssue.error(
                    MAP_INVALID_POWER_SWITCH,
                    subject,
                    "Power switch block must be codpattern:zombies_power_switch."));
        }
    }

    private static void addSodaMachineIssues(
            ZombiesMapSnapshot.SodaMachineSnapshot sodaMachine,
            List<ZombiesValidationIssue> issues
    ) {
        String subject = subject("soda_machine", sodaMachine.objectId(), sodaMachine.featureKey());
        if (sodaMachine.buffId().isBlank()) {
            issues.add(ZombiesValidationIssue.error(
                    MAP_INVALID_SODA_MACHINE,
                    subject,
                    "Soda machine buffId must be non-empty."));
        } else if (!MVP3_INITIAL_BUFF_IDS.contains(normalizeKey(sodaMachine.buffId()))) {
            issues.add(ZombiesValidationIssue.error(
                    MAP_INVALID_SODA_MACHINE,
                    subject,
                    "Soda machine buffId is not in the MVP3 initial allowed set."));
        }
        if (sodaMachine.cost() < 0) {
            issues.add(ZombiesValidationIssue.error(
                    MAP_INVALID_SODA_MACHINE,
                    subject,
                    "Soda machine cost must be non-negative."));
        }
    }

    private static void addUltimateMachineIssues(
            ZombiesMapSnapshot.UltimateMachineSnapshot ultimateMachine,
            List<ZombiesValidationIssue> issues
    ) {
        // Ultimate-machine upgrade levels are validated from zombies_rules/<map>/config.json.
    }

    private static int parsePositiveLevel(String value) {
        try {
            int level = Integer.parseInt(Objects.requireNonNullElse(value, "").trim());
            return level > 0 ? level : -1;
        } catch (NumberFormatException ignored) {
            return -1;
        }
    }

    private static void addObjectId(
            String type,
            String objectId,
            String featureKey,
            Map<String, String> seenSubjects,
            List<ZombiesValidationIssue> issues
    ) {
        if (objectId == null || objectId.isBlank()) {
            return;
        }
        String subject = subject(type, objectId, featureKey);
        String previous = seenSubjects.putIfAbsent(objectId, subject);
        if (previous != null) {
            issues.add(ZombiesValidationIssue.error(
                    MAP_DUPLICATE_OBJECT_ID,
                    subject,
                    "Duplicate objectId '" + objectId + "' also used by " + previous + "."));
        }
    }

    private static String normalizeKey(String value) {
        return Objects.requireNonNullElse(value, "").trim().toLowerCase(Locale.ROOT);
    }

    private static String subject(String type, String objectId, String featureKey) {
        String id = Objects.requireNonNullElse(objectId, "").trim();
        if (!id.isEmpty()) {
            return type + "." + id;
        }
        String feature = Objects.requireNonNullElse(featureKey, "").trim();
        return feature.isEmpty() ? type : type + "." + feature;
    }

    public ZombiesMapValidationProfile profile() {
        return profile;
    }
}
