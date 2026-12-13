package com.cdp.codpattern.app.zombies.service.navigation;

import net.minecraft.util.Mth;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static com.cdp.codpattern.app.zombies.service.navigation.TraversalMath.EPSILON;

/**
 * A single neighbour scan's fractional samples. Index the scanned boxes once, while
 * enumerating centre candidates. All positions still need support and swept clearance.
 */
final class TraversalColumns {
    private static final double SIDE_MARGIN = .025;
    private static final double CLOSE_FIT_COST = .6;

    final List<AABB> sides = new ArrayList<>();
    final List<AABB> supports = new ArrayList<>();
    private final int minX, minY, minZ, allLayers;
    private final int[] solid = new int[9];

    TraversalColumns(Vec3 origin, MovementProfile profile) {
        minX = Mth.floor(origin.x) - 1;
        minZ = Mth.floor(origin.z) - 1;
        minY = Mth.floor(origin.y) - 1;
        // Local steps and descents only. Larger modded steps can still use the full scan.
        int layers = Mth.floor(origin.y + profile.stepHeight() + 2 * EPSILON) - minY + 1;
        allLayers = layers > 0 && layers < Integer.SIZE && profile.height() > 2 * EPSILON
                && profile.width() > 2 * EPSILON ? (1 << layers) - 1 : 0;
    }

    /** Only a complete, grid-aligned collision box can rule out every foot position in its cell. */
    void index(AABB box) {
        if (allLayers == 0 || !unit(box.minX, box.maxX) || !unit(box.minZ, box.maxZ)
                || !unit(box.minY, box.maxY)) return;
        int x = (int) box.minX - minX, z = (int) box.minZ - minZ, y = (int) box.minY - minY;
        if (x >= 0 && x < 3 && z >= 0 && z < 3 && y >= 0 && y < Integer.SIZE)
            solid[x * 3 + z] |= 1 << y;
    }

    private static boolean unit(double min, double max) {
        return min == Math.floor(min) && max == min + 1;
    }

    boolean blocked(int x, int z) {
        return allLayers != 0 && (solid[(x - minX) * 3 + z - minZ] & allLayers) == allLayers;
    }

    boolean blocked(Vec3 feet) {
        int layer = Mth.floor(feet.y + EPSILON) - minY;
        return layer >= 0 && layer < Integer.SIZE
                && (solid[(Mth.floor(feet.x) - minX) * 3 + Mth.floor(feet.z) - minZ] & (1 << layer)) != 0;
    }

    /**
     * In addition to the exact tangents, aim midway across a clear strip inside a cell.
     * With facing half slabs the lane can instead straddle a grid line. The cell on
     * the positive side owns that line, just like floor() in the graph.
     */
    static void sample(Set<Double> values, double min, double max, double half, int cell, boolean tall) {
        add(values, min + half + EPSILON, cell);
        add(values, max - half - EPSILON, cell);
        double left = min - cell, right = cell + 1 - max;
        if (tall && left >= half && left <= .5 + EPSILON) values.add((double) cell);
        if (left > 2 * half && left < 1) values.add(cell + left / 2);
        if (right > 2 * half && right < 1) values.add(cell + 1 - right / 2);
        add(values, min - half - EPSILON, cell);
        add(values, max + half + EPSILON, cell);
    }

    private static void add(Set<Double> values, double value, int cell) {
        if (value > cell + EPSILON && value < cell + 1 - EPSILON) values.add(value);
    }

    /** Prefer room for steering error while approaching a side wall and while walking beside it. */
    static double sideCost(AABB body, List<AABB> boxes) {
        for (AABB box : boxes) {
            if (box.maxY <= body.minY + EPSILON || box.minY >= body.maxY - EPSILON) continue;
            if (box.maxX > body.minX - 1 && box.minX < body.maxX + 1
                    && close(body.minZ, body.maxZ, box.minZ, box.maxZ)) return CLOSE_FIT_COST;
            if (box.maxZ > body.minZ - 1 && box.minZ < body.maxZ + 1
                    && close(body.minX, body.maxX, box.minX, box.maxX)) return CLOSE_FIT_COST;
        }
        return 0;
    }

    private static boolean close(double near, double far, double min, double max) {
        return Math.abs(near - max) < SIDE_MARGIN || Math.abs(far - min) < SIDE_MARGIN;
    }
}
