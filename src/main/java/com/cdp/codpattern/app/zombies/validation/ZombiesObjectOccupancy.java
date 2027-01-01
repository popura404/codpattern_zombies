package com.cdp.codpattern.app.zombies.validation;

import com.cdp.codpattern.app.zombies.map.ZombiesMapObjects;
import com.cdp.codpattern.app.zombies.service.ZombiesBarrierBlockRuntimeService;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/** Native occupancy is shared by deployment and startup. A facility may interact at its own
 * position and a barrier may interact inside its own plane. Different objects never share a cell. */
public final class ZombiesObjectOccupancy {
    private ZombiesObjectOccupancy() {}

    public record Conflict(String layer, int index, String field, BlockPos position) {}
    private record Cell(ResourceKey<Level> dimension, BlockPos position) {}
    private record Owner(String layer, int index) {}

    private final Map<Cell, Owner> occupied = new HashMap<>();
    private Conflict conflict;
    private boolean invalidPlane;

    /** Windows are legacy server-only data and cannot be dropped while shrinking a map. */
    public static boolean windowsFit(ZombiesMapObjects objects, String dimension, AABB bounds) {
        for (var window : objects.windows()) {
            if (!window.dimension().location().toString().equals(dimension)
                    || !bounds.contains(window.areaFrom().getCenter()) || !bounds.contains(window.areaTo().getCenter())
                    || window.interactionPos().filter(pos -> !bounds.contains(pos.getCenter())).isPresent())
                return false;
        }
        return true;
    }

    public static boolean hasOccupiedPositionConflict(ZombiesMapObjects objects) {
        var scan = inspect(objects);
        return scan.conflict != null || scan.invalidPlane;
    }

    public static Optional<Conflict> firstConflict(ZombiesMapObjects objects) {
        return Optional.ofNullable(inspect(objects).conflict);
    }

    private static ZombiesObjectOccupancy inspect(ZombiesMapObjects objects) {
        var scan = new ZombiesObjectOccupancy();
        scan.collect(objects == null ? ZombiesMapObjects.EMPTY : objects);
        return scan;
    }

    private void collect(ZombiesMapObjects objects) {
        int index = 0;
        for (var spawn : objects.initialSpawns())
            check(new Owner("initialSpawns", index++), spawn.dimension(), spawn.pos(), "pos");
        index = 0;
        for (var spawn : objects.zombieSpawns())
            check(new Owner("zombieSpawns", index++), spawn.dimension(), spawn.pos(), "pos");
        index = 0;
        int cells = 0;
        for (var barrier : objects.barriers()) {
            if (conflict != null) return;
            var owner = new Owner("barriers", index++);
            BlockPos from = barrier.areaFrom(), to = barrier.areaTo();
            if (from != null && to != null) {
                var plane = ZombiesBarrierBlockRuntimeService.wallCells(from, to);
                cells += plane.size();
                if (plane.isEmpty() || cells > ZombiesBarrierBlockRuntimeService.MAX_CELLS_PER_ROOM) {
                    // Reject an incomplete scan, but do not invent a collision at the first corner.
                    // The geometry and room-budget checks provide the actual validation error.
                    invalidPlane = true;
                    return;
                }
                for (BlockPos pos : plane) check(owner, barrier.dimension(), pos, "areaFrom");
            }
            check(owner, barrier.dimension(), barrier.interactionPos(), "interactionPos");
        }
        index = 0;
        for (var f : objects.weaponWalls()) facility("weaponWalls", index++, f.dimension(), f.pos(), f.interactionPos());
        index = 0;
        for (var f : objects.ammoBoxes()) facility("ammoBoxes", index++, f.dimension(), f.pos(), f.interactionPos());
        index = 0;
        for (var f : objects.armorStations()) facility("armorStations", index++, f.dimension(), f.pos(), f.interactionPos());
        objects.powerSwitch().ifPresent(f -> facility("powerSwitch", 0, f.dimension(), f.pos(), f.interactionPos()));
        index = 0;
        for (var f : objects.sodaMachines()) facility("sodaMachines", index++, f.dimension(), f.pos(), f.interactionPos());
        index = 0;
        for (var f : objects.ultimateMachines()) facility("ultimateMachines", index++, f.dimension(), f.pos(), f.interactionPos());
        index = 0;
        for (var f : objects.mysteryBoxes()) facility("mysteryBoxes", index++, f.dimension(), f.pos(), f.interactionPos());
    }

    private void facility(String layer, int index, ResourceKey<Level> dimension, BlockPos pos, Optional<BlockPos> interaction) {
        var owner = new Owner(layer, index);
        check(owner, dimension, pos, "pos");
        interaction.ifPresent(p -> check(owner, dimension, p, "interactionPos"));
    }

    private void check(Owner owner, ResourceKey<Level> dimension, BlockPos pos, String field) {
        if (conflict != null || pos == null || dimension == null) return;
        Owner previous = occupied.putIfAbsent(new Cell(dimension, pos), owner);
        if (previous != null && !previous.equals(owner))
            conflict = new Conflict(owner.layer(), owner.index(), field, pos);
    }
}
