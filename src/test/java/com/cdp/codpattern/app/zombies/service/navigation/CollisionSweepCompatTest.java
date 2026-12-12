package com.cdp.codpattern.app.zombies.service.navigation;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.Shapes;

import java.util.List;
import java.util.Random;

/** Differential checks against vanilla clipping with no broad-phase rejection. */
public final class CollisionSweepCompatTest {
    private static int checks;

    public static void main(String[] args) {
        stairWidthOnlyCountsSupportAtTheLandingHeight();
        liveBoundsContainEveryMovementPhase();
        for (BlockPos pos : List.of(BlockPos.ZERO, new BlockPos(8, 22, -273), new BlockPos(-29_999_999, -64, -16))) {
            for (var shape : List.of(Shapes.empty(), Shapes.block(), Shapes.box(0, 0, 0, 1, .5, 1),
                    Shapes.or(Shapes.box(0, 0, 0, 1, .5, 1), Shapes.box(.5, .5, 0, 1, 1, 1)))) {
                var reference = shape.move(pos.getX(), pos.getY(), pos.getZ()).toAabbs();
                if (!reference.equals(TraversalValidator.collisionBoxes(shape, pos)))
                    throw new AssertionError("changed shape at " + pos);
                checks++;
            }
            AABB start = new AABB(pos).deflate(.2);
            for (double gap : new double[]{-1e-6, -1e-7, 0, 1e-8, 1e-7, 4e-7, 1e-6}) {
                AABB box = new AABB(start.maxX + .2, start.maxY + gap, start.minZ,
                        start.maxX + .6, start.maxY + .5, start.maxZ);
                compare(start, start.move(1, 0, 0), box);
                compare(start.move(1, 0, 0), start, box);
            }
        }
        Random random = new Random(1701);
        for (int i = 0; i < 50_000; i++) {
            double x = random.nextInt(60_000_000) - 30_000_000;
            double y = random.nextInt(384) - 64;
            double z = random.nextInt(60_000_000) - 30_000_000;
            double width = .3 + random.nextDouble();
            AABB start = new AABB(x, y, z, x + width, y + .5 + random.nextDouble() * 2, z + width);
            AABB end = i % 5 == 0 ? start : start.move(delta(random), delta(random), delta(random));
            AABB box = new AABB(x, y, z, x + 1, y + .5, z + 1).move(delta(random), delta(random), delta(random));
            compare(start, end, box);
        }
        System.out.println("CollisionSweepCompatTest: " + checks + " checks passed");
    }

    private static void liveBoundsContainEveryMovementPhase() {
        Random random = new Random(28417);
        for (int i = 0; i < 10_000; i++) {
            MovementProfile profile = new MovementProfile(.4 + random.nextDouble(), 1 + random.nextDouble() * 2,
                    1.5, false, true, true, "live-bounds");
            Vec3 from = new Vec3(delta(random) * 1e6, delta(random) * 24, delta(random) * 1e6);
            Vec3 to = from.add(delta(random), ((i % 11) - 4) / 4.0, delta(random));
            double angle = random.nextDouble() * 2 * Math.PI;
            for (double drift : new double[]{0, TraversalValidator.MOVEMENT_DRIFT, .2}) {
                Vec3 live = from.add(drift * Math.cos(angle), 0, drift * Math.sin(angle));
                AABB bounds = TraversalValidator.movementBounds(profile, from, to, drift);
                AABB departure = TraversalValidator.bodyAt(profile, live);
                AABB destination = TraversalValidator.bodyAt(profile, to);
                AABB swept = departure.minmax(destination);
                if (to.y > live.y) swept = swept.minmax(departure.move(0, 1.25, 0));
                AABB previous = TraversalValidator.bodyAt(profile, from).minmax(destination)
                        .expandTowards(0, 1.25, 0).inflate(.25);
                if (!contains(bounds, swept) || !contains(previous, bounds))
                    throw new AssertionError("invalid coverage of " + live + " to " + to);
                checks++;
            }
        }
    }

    private static boolean contains(AABB outer, AABB inner) {
        return outer.minX <= inner.minX && outer.minY <= inner.minY && outer.minZ <= inner.minZ
                && outer.maxX >= inner.maxX && outer.maxY >= inner.maxY && outer.maxZ >= inner.maxZ;
    }

    private static double delta(Random random) {
        return (random.nextDouble() - .5) * 4;
    }

    private static void stairWidthOnlyCountsSupportAtTheLandingHeight() {
        Vec3 feet = new Vec3(-.5, 1, .5);
        AABB stair = new AABB(-1, .5, .5, 0, 1, 1);
        AABB left = stair.move(-1, 0, 0), right = stair.move(1, 0, 0);
        if (!TraversalValidator.hasLateralSupport(feet, List.of(left, stair, right))
                || !TraversalValidator.hasLateralSupport(feet, List.of(stair.move(0, 0, 1), stair, stair.move(0, 0, -1)))
                || TraversalValidator.hasLateralSupport(feet, List.of(left, stair))
                || TraversalValidator.hasLateralSupport(feet, List.of(stair))
                || TraversalValidator.hasLateralSupport(feet, List.of(left, stair, right.move(0, -3, 0))))
            throw new AssertionError("only matching support on both sides makes a wider landing");
    }

    private static void compare(AABB start, AABB end, AABB box) {
        boolean reference = start.intersects(box) || end.intersects(box)
                || box.inflate(start.getXsize()/2, start.getYsize()/2, start.getZsize()/2)
                    .clip(start.getCenter(), end.getCenter()).isPresent();
        if (TraversalValidator.intersectsSweep(start, end, start.minmax(end), box) != reference)
            throw new AssertionError("changed sweep from " + start + " to " + end + " against " + box);
        checks++;
    }
}
