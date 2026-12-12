package com.cdp.codpattern.app.zombies.service.navigation;

import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

import java.util.UUID;

/** Mutable, private-to-one-entity cursor. Immutable RoutePlans never carry native Path cursors. */
public final class RouteExecutionState {
    private static final int NATIVE_RETRY_TICKS = 20;
    private static final int DRIFT_RETRY_TICKS = 80;
    private static final int PASSAGE_TICKS = 80;
    public enum Phase { WAIT, FOLLOW, PRECISE, APPROACH, COMMIT, JUMP, FALL, LAND, NATIVE }
    RoutePlan plan;
    Vec3 lastTargetPosition;
    private RoutePlan.Retention planRetention;
    int edgeIndex;
    Phase phase = Phase.WAIT;
    Path path;
    long edgeStarted, controlledSince, nativeUntil, nextRequest, graceUntil, nextGrace;
    long lastCommandMotion;
    private UUID passageTarget;
    private long passageGraceUntil;
    private long frontMovedAt = Long.MIN_VALUE;
    long dropProofRevision = Long.MIN_VALUE;
    double previousY, closest = Double.POSITIVE_INFINITY;
    double furthestCommandProjection;
    boolean clearAfterLanding;
    boolean commandStarted;
    double arrivalTolerance;
    DropJump.Plan dropJump;
    Vec3 jumpOffset = Vec3.ZERO;
    long jumpProofStarted, jumpLaunchedAt;
    boolean jumpDeclined, jumpBraked;
    String edgeKey;

    public boolean committedDrop() { return phase == Phase.JUMP || phase == Phase.FALL || phase == Phase.LAND; }
    /** Carry the original movement time through a queue. Waiting cannot renew it, even in a cycle. */
    boolean yieldTo(long now, UUID target, RouteExecutionState ahead, long peerProgress) {
        long movement = target.equals(ahead.passageTarget) ? Math.max(peerProgress, ahead.frontMovedAt) : peerProgress;
        if (movement <= now - PASSAGE_TICKS) return false;
        frontMovedAt = movement;
        passageTarget = target;
        passageGraceUntil = now + PASSAGE_TICKS;
        return true;
    }

    // At a merge, a stream of different leaders can pass the same
    // stationary follower. Give it a turn after two spacing windows.
    // Only its own progress or a different pursuit restores extra spacing.
    boolean takeMergeTurn(long now, UUID target, long ownProgress) {
        return target.equals(passageTarget) && now - ownProgress >= 2 * PASSAGE_TICKS;
    }

    long passageGraceUntil(UUID target) {
        return target != null && target.equals(passageTarget) ? passageGraceUntil : 0;
    }

    boolean leaveQueue() {
        boolean wasQueued = frontMovedAt != Long.MIN_VALUE;
        frontMovedAt = Long.MIN_VALUE;
        return wasQueued;
    }
    void resetDropJump() {
        dropJump = null; jumpOffset = Vec3.ZERO;
        jumpProofStarted = 0; jumpLaunchedAt = 0; jumpDeclined = false; jumpBraked = false;
    }
    boolean needsRecovery(long now, long lastRouteProgress, long lastCombat, boolean loopDetected) {
        // A partial path can still be useful. PursuitPolicy separately detects
        // motion that repeatedly fails to approach the intended floor or wall.
        return plan != null || loopDetected || now - Math.max(lastRouteProgress, lastCombat) >= 40;
    }
    boolean needsNativeOpportunity(long now, boolean waitingForChunk, boolean nativeLeapOpportunity) {
        // A usable route keeps MOVE unless a nearby wolf can use its equal-priority leap goal.
        return (plan == null || nativeLeapOpportunity) && !waitingForChunk && now - controlledSince >= NATIVE_RETRY_TICKS;
    }
    boolean yieldWhilePlanning(long now, boolean waitingForChunk, NavigationPlanner.ApproachStatus approach) {
        if (!needsNativeOpportunity(now, waitingForChunk, false)) return false;
        return switch (approach) {
            case ORDINARY -> true;
            case READY -> false;
            // Limit drift, but never hold MOVE indefinitely on an unfinished search.
            case DRIFTING_ON_FLOOR -> now - controlledSince >= DRIFT_RETRY_TICKS;
        };
    }
    TraversalEdge edge() {
        return plan == null || edgeIndex >= plan.edges().size() ? null : plan.edges().get(edgeIndex);
    }
    TraversalEdge nextEdge() {
        return plan == null || edgeIndex + 1 >= plan.edges().size() ? null : plan.edges().get(edgeIndex + 1);
    }
    void usePlan(RoutePlan next) {
        RoutePlan.Retention retained = next.retain();
        clearRoute(next.targetId());
        plan = next;
        lastTargetPosition = next.targetSnapshot();
        planRetention = retained;
    }
    void clearRoute() {
        clearRoute(null);
    }
    void clearRoute(UUID continuingTarget) {
        plan = null;
        lastTargetPosition = null;
        // A push can require a new departure proof. Keep only the unspent
        // deadline for this pursuit, never a movement signal for other mobs.
        leaveQueue();
        if (continuingTarget == null || !continuingTarget.equals(passageTarget)) {
            passageTarget = null;
            passageGraceUntil = 0;
        }
        if (planRetention != null) { planRetention.close(); planRetention = null; }
        edgeIndex = 0; path = null; edgeKey = null; phase = Phase.WAIT;
        dropProofRevision = Long.MIN_VALUE;
        resetDropJump();
    }
}
