package com.cdp.codpattern.app.zombies.service.navigation;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.item.BowItem;
import net.minecraft.world.phys.Vec3;
import java.util.UUID;

/** Local evidence for a blocked final approach. No progress clocks or world searches. */
final class MeleeQueue {
    private static final double MAX_DISTANCE = 4;
    private static final double NEIGHBOUR_DISTANCE = 1.25;
    private static final double LEVEL_TOLERANCE = .5;

    private static final int CHECK_INTERVAL = 10;
    private static final int RESUME_TICKS = 60;
    private static final int FALL_RECOVERY_TICKS = 320;
    private UUID sampledTarget, queuedTarget;
    private long nextCheck, lastQueued;
    private double floor;

    boolean due(long now, UUID target) {
        return now >= nextCheck || !target.equals(sampledTarget);
    }

    boolean sample(long now, UUID target, double height, boolean blocked) {
        sampledTarget = target;
        nextCheck = now + CHECK_INTERVAL;
        if (blocked) {
            queuedTarget = target;
            lastQueued = now;
            floor = height;
        }
        return blocked;
    }

    long nextCheck() { return nextCheck; }

    /** Count from the last actual obstruction. Retries or a continued fall cannot renew it. */
    long recoveryUntil(UUID target, double height) {
        if (queuedTarget == null || !queuedTarget.equals(target)) return 0;
        return lastQueued + (height < floor - 1.5 ? FALL_RECOVERY_TICKS : RESUME_TICKS);
    }

    static boolean ranged(Mob mob) {
        return mob.getType() == EntityType.WITHER_SKELETON
                && (mob.getMainHandItem().getItem() instanceof BowItem || mob.getOffhandItem().getItem() instanceof BowItem);
    }

    static boolean nearTarget(Mob mob, LivingEntity target) {
        return mob.onGround() && !mob.horizontalCollision && !mob.isPassenger()
                && Math.abs(mob.getY() - target.getY()) <= LEVEL_TOLERANCE
                && mob.distanceToSqr(target) <= MAX_DISTANCE * MAX_DISTANCE
                && !(mob instanceof Creeper) && !ranged(mob);
    }

    static boolean inReach(Mob mob, LivingEntity target) {
        double width = mob.getBbWidth() * 2;
        return mob.distanceToSqr(target) <= width * width + target.getBbWidth();
    }

    /** Intersect a nearby body with the swept horizontal corridor towards the player. */
    static boolean blocks(Vec3 from, Vec3 target, Vec3 peer, double combinedRadius) {
        double px = peer.x - from.x, pz = peer.z - from.z;
        double separation = px * px + pz * pz;
        if (separation > NEIGHBOUR_DISTANCE * NEIGHBOUR_DISTANCE || Math.abs(peer.y - from.y) > LEVEL_TOLERANCE)
            return false;
        double dx = target.x - from.x, dz = target.z - from.z;
        double lengthSquared = dx * dx + dz * dz;
        double projection = px * dx + pz * dz;
        // The peer must lie before the endpoint and be closer to it than this mob.
        if (projection >= lengthSquared || 2 * projection <= separation) return false;
        double cross = px * dz - pz * dx;
        return cross * cross < combinedRadius * combinedRadius * lengthSquared;
    }
}
