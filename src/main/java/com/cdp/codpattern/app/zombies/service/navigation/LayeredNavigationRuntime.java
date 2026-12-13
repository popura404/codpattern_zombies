package com.cdp.codpattern.app.zombies.service.navigation;

import com.cdp.codpattern.app.zombies.service.ZombiesGroundNavigationService;
import com.cdp.codpattern.app.zombies.service.ZombiesGroundSpawnPolicy;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.entity.ai.goal.*;
import net.minecraft.world.entity.animal.Wolf;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.level.pathfinder.BlockPathTypes;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;
import java.util.*;

/** Room-scoped controller. Planning and action state survive native Goal scheduling opportunities. */
public final class LayeredNavigationRuntime {
    private static final org.slf4j.Logger LOGGER = com.mojang.logging.LogUtils.getLogger();
    private static final boolean DEBUG = Boolean.getBoolean("codpattern.zombies.navigationDebug");
    private final NavigationContext context;
    private final NavigationPlanner planner;
    // Stable room order keeps peer checks deterministic across randomly generated UUIDs.
    private final Map<UUID, Controller> controllers = new LinkedHashMap<>();
    private boolean closed;

    public LayeredNavigationRuntime(NavigationContext context) {
        this.context = context;
        planner = new NavigationPlanner(context, NavigationTuning.DEFAULT, this::close);
    }
    public void install(PathfinderMob mob) {
        if (closed || controllers.containsKey(mob.getUUID())) return;
        Controller controller = new Controller(mob);
        controllers.put(mob.getUUID(), controller);
        mob.goalSelector.addGoal(0, new Observation(controller));
        int priority = mob instanceof Wolf ? 4 : mob.getType() == EntityType.ZOMBIE
                || mob.getType() == EntityType.HUSK || mob instanceof Creeper ? 1 : 3;
        mob.goalSelector.addGoal(priority, controller);
        // GoalSelector visits this public set in insertion order, before considering
        // priority. Vanilla melee canUse itself reads the target's terrain, so the
        // missing-terrain guard must precede that call, not merely win afterwards.
        Set<WrappedGoal> goals = mob.goalSelector.getAvailableGoals();
        List<WrappedGoal> existing = List.copyOf(goals);
        mob.goalSelector.addGoal(Integer.MIN_VALUE, new TerrainWaitGoal(controller));
        WrappedGoal guard = goals.stream().filter(goal -> goal.getGoal() instanceof TerrainWaitGoal wait
                && wait.controller == controller).findFirst().orElseThrow();
        WrappedGoal observer = existing.stream().filter(goal -> goal.getGoal() instanceof Observation observation
                && observation.controller == controller).findFirst().orElseThrow();
        goals.clear();
        goals.add(guard);
        goals.add(observer);
        goals.addAll(existing); // Preserve every other wrapper, priority and relative order.
    }
    public static LayeredNavigationRuntime of(Mob mob) {
        if (mob != null) for (WrappedGoal wrapped : mob.goalSelector.getAvailableGoals()) {
            if (wrapped.getGoal() instanceof Observation observation && !observation.owner.closed)
                return observation.owner;
        }
        return null;
    }
    public boolean eligible(Mob mob, LivingEntity target) {
        return !closed && controllers.containsKey(mob.getUUID())
                && target instanceof ServerPlayer player && context.eligible(mob, player);
    }
    /** Recheck live room, target and neighbour evidence at the actual recycle decision. */
    public boolean waitingForMelee(Mob mob) {
        Controller c = controllers.get(mob.getUUID());
        LivingEntity target = mob.getTarget();
        return c != null && c.mob == mob && eligible(mob, target) && !c.state.committedDrop()
                && c.blockedByMeleeQueue(target);
    }
    public ZombiesGroundNavigationService.ProgressSnapshot progress(Mob mob) {
        Controller c = controllers.get(mob.getUUID());
        if (c == null || !context.owns(mob)) return null;
        boolean waiting = c.validationWaiting || c.result.status() == PlanningResult.Status.PENDING
                || c.result.status() == PlanningResult.Status.WAITING_CHUNK;
        LivingEntity target = mob.getTarget();
        UUID targetId = target == null ? null : target.getUUID();
        long grace = Math.max(Math.max(c.state.graceUntil, c.state.passageGraceUntil(targetId)),
                c.queue.recoveryUntil(targetId, mob.getY()));
        return new ZombiesGroundNavigationService.ProgressSnapshot(c.progress.lastRoute(), c.progress.lastCombat(),
                grace, c.failures, c.progress.planningWaitUntil(waiting),
                c.validationWaiting ? "VALIDATION" : c.result.reason().name(),
                !waiting && c.result.status() == PlanningResult.Status.UNREACHABLE,
                c.state.heldTicks(targetId, c.progress.lastRoute()));
    }
    public void trackSpawn(Mob mob, ZombiesGroundSpawnPolicy policy, String spawnId) {
        Controller c = controllers.get(mob.getUUID());
        if (c != null) { c.spawnPolicy = policy; c.spawnId = spawnId; }
    }
    public Runnable recycleFeedback(Mob mob) {
        Controller c = controllers.get(mob.getUUID());
        if (c == null || c.spawnPolicy == null) return () -> { };
        ZombiesGroundSpawnPolicy policy = c.spawnPolicy;
        String spawnId = c.spawnId;
        return () -> policy.recordFailure(spawnId, mob, mob.level().getGameTime());
    }
    public void cancelMob(UUID id) {
        Controller c = controllers.remove(id);
        if (DEBUG && c != null) LOGGER.info("Zombies navigation cancellation room={} mob={} alive={} removal={} position={}",
                context.roomId().encode(), id, c.mob.isAlive(), c.mob.getRemovalReason(), c.mob.position(),
                new IllegalStateException("Navigation cancellation call site"));
        planner.cancelMob(id);
        if (c != null) {
            c.clearCachedRoute();
            c.mob.goalSelector.removeGoal(c);
            c.mob.goalSelector.getAvailableGoals().stream().map(WrappedGoal::getGoal)
                    .filter(goal -> goal instanceof Observation o && o.controller == c
                            || goal instanceof TerrainWaitGoal wait && wait.controller == c).toList()
                    .forEach(c.mob.goalSelector::removeGoal);
        }
    }
    public void close() {
        closed = true;
        for (UUID id : List.copyOf(controllers.keySet())) cancelMob(id);
        planner.close();
    }
    public void invalidate(net.minecraft.world.phys.AABB bounds, String reason) { planner.invalidate(bounds, reason); }
    public NavigationContext context() { return context; }
    public NavigationPlanner.Stats planningStats() { return planner.stats(); }
    public NavigationGraphCache.Stats cacheStats() { return planner.cache().stats(); }
    public NavigationScheduler.Metrics schedulerMetrics() { return NavigationScheduler.forServer(context.level().getServer()).metrics(); }
    public NavigationScheduler.Timing schedulerTiming() { return NavigationScheduler.forServer(context.level().getServer()).timing(); }
    public int controllerCount() { return controllers.size(); }
    public boolean loopDetected(Mob mob) {
        Controller controller = controllers.get(mob.getUUID());
        return controller != null && controller.progress.loopDetected();
    }
    public Goal movementGoal(Mob mob) { return controllers.get(mob.getUUID()); }
    /** Immutable execution evidence for diagnostics and real-entity acceptance fixtures. */
    public TraversalEdge activeEdge(Mob mob) {
        Controller controller = controllers.get(mob.getUUID());
        return controller == null ? null : controller.state.edge();
    }
    public String describe(Mob mob) {
        Controller c = controllers.get(mob.getUUID());
        if (c == null) return "unmanaged";
        Path nativeRoute = mob.getNavigation().getPath();
        return "engine=layered, phase=" + c.state.phase + ", plan=" + (c.state.plan == null ? null : c.state.plan.id())
                + ", edge=" + c.state.edgeIndex + ":" + c.state.edge() + ", result=" + c.result.status() + "/" + c.result.reason()
                + ", nativeCanReach=" + (nativeRoute == null ? "none" : nativeRoute.canReach())
                + ", nativeDone=" + (nativeRoute == null ? "none" : nativeRoute.isDone())
                + ", loop=" + c.progress.loopDetected() + ", failures=" + c.failures
                + ", cache=" + planner.cache().stats() + ", search=" + planner.describe(mob.getUUID());
    }

    private final class Observation extends Goal {
        private final LayeredNavigationRuntime owner = LayeredNavigationRuntime.this;
        private final Controller controller;
        Observation(Controller controller) { this.controller = controller; setFlags(EnumSet.noneOf(Flag.class)); }
        @Override public boolean canUse() { return !closed && controller.mob.isAlive(); }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public void tick() {
            controller.preventNativeTerrainReads();
            controller.observe();
        }
    }

    /** Blocks native path creation before its target-height lookup can load a chunk. */
    private final class TerrainWaitGoal extends Goal {
        private final Controller controller;
        TerrainWaitGoal(Controller controller) {
            this.controller = controller;
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }
        @Override public boolean canUse() {
            if (closed || !context.owns(controller.mob) || controller.committedDrop()
                    || controller.mob.isPassenger() || controller.nativeLeapInProgress()
                    || controller.mob instanceof Creeper creeper && creeper.isIgnited()) return false;
            LivingEntity target = controller.mob.getTarget();
            if (!eligible(controller.mob, target) || controller.nativeTerrainAvailable(target)) return false;
            controller.reservedTarget = (ServerPlayer) target;
            return true;
        }
        @Override public boolean canContinueToUse() {
            // If a managed loaded-route detour left its ledge while this guard was
            // active, retain its existing owner through landing. Releasing MOVE
            // first would expose native canUse before Controller can reacquire it.
            if (!closed && context.owns(controller.mob) && controller.committedDrop()) return true;
            return canUse();
        }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        @Override public void start() {
            controller.start();
            controller.hold();
        }
        @Override public void stop() { controller.stop(); }
        @Override public void tick() {
            // Retain budgeted planning and execution: an absent off-route LOS chunk
            // must not prevent a proven managed detour through loaded terrain.
            controller.committedDrop();
            controller.tick();
        }
    }

    private enum NativeMotion { CHASE, STROLL, SPECIAL }

    private final class Controller extends Goal {
        private static final double CORNER_TOLERANCE = .15;
        private static final double ALIGNMENT_TOLERANCE = .065;
        private static final int ALIGNMENT_RETRY_TICKS = 4;
        private static final double PASSAGE_TOLERANCE = .45;
        private final PathfinderMob mob;
        private final RouteExecutionState state = new RouteExecutionState();
        private final PursuitPolicy pursuit = new PursuitPolicy();
        private final MeleeQueue queue = new MeleeQueue();
        private final RouteProgress progress;
        private MovementProfile profile;
        private PlanningResult result = PlanningResult.pending(PlanningResult.Reason.BUILD);
        private ServerPlayer reservedTarget;
        private ServerPlayer planningAlternative;
        private final Set<UUID> unreachableTargets = new HashSet<>();
        private int failures;
        private boolean specialLast;
        private boolean loopHandled;
        private long nextCollisionProbe, nextAlignmentProbe;
        private boolean validationWaiting;
        private float previousSwell;
        private ZombiesGroundSpawnPolicy spawnPolicy;
        private String spawnId;
        private Path nativePath;
        // A full jump followed by a landing back on the same flat path can be
        // caused by the top of a thin obstacle beside the feet.
        private double flatJumpY = Double.NaN;
        private int nativeNode;
        private double nativeNodeDistance;
        private Vec3 nativeOrigin;
        private String nativeEdgeKey;
        private NavigationGraphCache.TileKey nativePortalFrom, nativePortalTo;
        private boolean ignitionProtected;

        Controller(PathfinderMob mob) {
            this.mob = mob;
            long now = now();
            profile = MovementProfile.from(mob);
            progress = new RouteProgress(now, mob.getX(), mob.getY(), mob.getZ());
            setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
        }
        private long now() { return mob.level().getGameTime(); }
        private boolean nativeLeapInProgress() {
            if (mob.onGround()) return false;
            for (WrappedGoal wrapped : mob.goalSelector.getAvailableGoals())
                if (wrapped.isRunning() && wrapped.getGoal() instanceof LeapAtTargetGoal) return true;
            return false;
        }
        private void preventNativeTerrainReads() {
            if (closed || !context.owns(mob) || committedDrop()) return;
            LivingEntity target = mob.getTarget();
            if (!eligible(mob, target) || nativeTerrainAvailable(target)) return;
            // On alternate entity ticks vanilla only ticks existing goals; it does
            // not ask TerrainWaitGoal.canUse. Stop just the two native target readers
            // before their tick, without removing/replacing any native goal object.
            for (WrappedGoal wrapped : mob.goalSelector.getAvailableGoals()) {
                Goal goal = wrapped.getGoal();
                if (wrapped.isRunning() && (goal instanceof MeleeAttackGoal || goal instanceof RangedBowAttackGoal<?>))
                    wrapped.stop();
            }
            if (!eligible(mob, mob.getTarget()) && eligible(mob, target)) mob.setTarget(target);
            // A controlled mount has its own movement ownership; getNavigation and
            // getMoveControl delegate to that vehicle, so never issue our hold to it.
            if (mob.isPassenger()) return;
            NativeNavigationGuard.follow(context, mob);
            boolean managed = mob.goalSelector.getRunningGoals().anyMatch(wrapped -> wrapped.getGoal() == this
                    || wrapped.getGoal() instanceof TerrainWaitGoal wait && wait.controller == this);
            if (!managed && nativeMotion() != NativeMotion.SPECIAL) {
                hold();
                progress.waiting(now());
            }
        }
        private void observe() {
            long now = now();
            if (state.phase == RouteExecutionState.Phase.COMMIT && !mob.onGround()) {
                state.phase = RouteExecutionState.Phase.FALL;
                state.previousY = mob.getY();
            }
            progress.sample(now, mob.getX(), mob.getY(), mob.getZ());
            if (!context.owns(mob)) { clearCachedRoute(); planner.cancelMob(mob.getUUID()); return; }
            LivingEntity target = mob.getTarget();
            boolean hasTarget = eligible(mob, target);
            if (hasTarget) {
                // A coordinate tile boundary is not evidence of a new standing region.
                // Keep intent through tiny boundary crossings and airborne target jitter.
                progress.target(target.getStringUUID(), target.getX(), target.getY(), target.getZ());
                if (state.plan != null && state.plan.targetId().equals(target.getUUID())
                        && PursuitPolicy.continuousSample(state.lastTargetPosition, target.position()))
                    state.lastTargetPosition = target.position();
                if (engaged(target)) progress.engagement(now);
            } else if (state.committedDrop()) {
                state.clearAfterLanding = true;
            } else {
                clearCachedRoute(); planner.cancelMob(mob.getUUID());
            }
            NativeMotion motion = nativeMotion();
            boolean special = motion == NativeMotion.SPECIAL;
            if (special && !specialLast && now >= state.nextGrace) {
                state.graceUntil = now + 60; state.nextGrace = now + 320;
            }
            specialLast = special;
            if (mob instanceof Creeper creeper) {
                if (creeper.isIgnited() && !ignitionProtected) {
                    ignitionProtected = true; state.graceUntil = Math.max(state.graceUntil, now + 60);
                }
                float swelling = creeper.getSwelling(1.0F);
                if (swelling > previousSwell && (creeper.isIgnited()
                        || target != null && nativeTerrainAvailable(target)
                        && mob.getSensing().hasLineOfSight(target))) progress.engagement(now);
                previousSwell = swelling;
            }
            boolean nativeAdvance = false;
            if (state.edge() != null) {
                pursuit.reset();
                sampleRoute(now);
            } else if (hasTarget && !special) {
                // A random stroll may start between two failed melee attempts.
                // Its endpoint and motion say nothing about pursuit of this player.
                Path path = motion == NativeMotion.STROLL ? null : mob.getNavigation().getPath();
                pursuit.observeNative(now, target.getUUID(), mob.position(), target.position(),
                        path != null && !path.isDone() && path.canReach());
                sampleNativeRoute(now, path);
                nativeAdvance = path != null && !path.isDone() && progress.lastRoute() == now
                        && mob.onGround() && !progress.loopDetected();
            } else {
                pursuit.reset();
            }
            if (state.plan == null && hasTarget) {
                var search = planner.observePursuit(mob.getUUID(), target.getUUID(), target.position(), nativeAdvance);
                if (search != null) progress.searchActivity(now, search.generation(), search.discoveredNodes(), search.active());
            }
            if (DEBUG && Math.floorMod(now + mob.getId(), 20) == 0)
                LOGGER.info("Zombies navigation room={} mob={} target={} position={} {}", context.roomId().encode(),
                        mob.getUUID(), target == null ? null : target.getUUID(), mob.position(), describe(mob));
        }
        private void sampleNativeRoute(long now, Path path) {
            if (path == null || path.isDone()) {
                nativePath = null;
                flatJumpY = Double.NaN;
                return;
            }
            int index = path.getNextNodeIndex();
            Vec3 next = path.getNextEntityPos(mob);
            double distance = mob.position().distanceToSqr(next);
            boolean advanced = path == nativePath && (index > nativeNode || distance + 1.0E-5 < nativeNodeDistance);
            if (path != nativePath || index != nativeNode || nativeOrigin == null) {
                if (path == nativePath && index > nativeNode && nativeEdgeKey != null) {
                    progress.completed(now, nativeEdgeKey);
                    if (nativePortalFrom != null && !nativePortalFrom.equals(nativePortalTo))
                        progress.portal("portal:" + nativeEdgeKey);
                }
                // The same directed edge must use the same origin after every native replan.
                // A temporary retreat followed by a return to an old endpoint is not progress.
                nativeOrigin = path.getEntityPosAtNode(mob, Math.max(0, index - 1));
                nativePortalFrom = NavigationGraphCache.TileKey.at(nativeOrigin);
                nativePortalTo = NavigationGraphCache.TileKey.at(next);
                nativeEdgeKey = "native:" + path.getNode(Math.max(0, index-1)).asBlockPos().asLong() + ">"
                        + path.getNode(index).asBlockPos().asLong();
            } else if (advanced) {
                double projection = NativeRouteProgress.projection(nativeOrigin.x, nativeOrigin.y, nativeOrigin.z,
                        next.x, next.y, next.z, mob.getX(), mob.getY(), mob.getZ());
                progress.advance(now, nativeEdgeKey, projection,
                        mob.getX(), mob.getY(), mob.getZ());
            }
            if (path != nativePath || next.y != nativeOrigin.y || (mob.onGround() && mob.getY() != next.y))
                flatJumpY = Double.NaN;
            else if (!mob.onGround() && mob.getY() - next.y > .9 && mob.getDeltaMovement().y > 0
                    && !mob.horizontalCollision && mob.hurtTime == 0 && path.canReach()
                    && path.getNextNode().type == BlockPathTypes.WALKABLE
                    && mob.getMoveControl().getClass() == MoveControl.class)
                flatJumpY = next.y;
            nativePath = path; nativeNode = index; nativeNodeDistance = distance;
        }
        private void sampleRoute(long now) {
            TraversalEdge edge = state.edge();
            Vec3 endpoint = edge.action() == TraversalEdge.Action.DROP && !state.committedDrop()
                    ? edge.controlPoints().get(1) : edge.to().feet();
            Vec3 delta = endpoint.subtract(edge.from().feet());
            double length = delta.length();
            if (length < 1.0E-6) return;
            double projection = mob.position().subtract(edge.from().feet()).dot(delta) / length;
            // A route never credits displacement outside its short corridor.
            Vec3 nearest = edge.from().feet().add(delta.scale(Math.max(0, Math.min(1, projection / length))));
            if (mob.position().distanceToSqr(nearest) <= 1.0 || state.committedDrop()
                    && mob.getY() < state.previousY - 0.01) {
                if (projection >= state.furthestCommandProjection + 0.02) {
                    state.furthestCommandProjection = projection;
                    state.lastCommandMotion = now;
                }
                progress.advance(now, state.edgeKey, projection, mob.getX(), mob.getY(), mob.getZ());
            }
            state.previousY = mob.getY();
        }
        @Override public boolean requiresUpdateEveryTick() { return true; }
        private boolean committedDrop() {
            if (state.phase == RouteExecutionState.Phase.COMMIT && !mob.onGround())
                state.phase = RouteExecutionState.Phase.FALL;
            return state.committedDrop();
        }
        @Override public boolean canUse() {
            if (closed || !context.owns(mob)) return false;
            if (committedDrop()) return true;
            LivingEntity target = mob.getTarget();
            if (!mob.onGround() || !canPursue(target) || !needsController(now(), target)
                    || yieldToMeleeQueue(target)) return false;
            reservedTarget = (ServerPlayer) target;
            return true;
        }
        private boolean canPursue(LivingEntity target) {
            if ((!waitingForChunk() && now() < state.nativeUntil) || !eligible(mob, target)) return false;
            if (engaged(target)) {
                // Release only on a goal handoff. Sampling combat range alone
                // cannot cancel a movement command or an arriving stair edge.
                releaseApproach();
                return false;
            }
            return nativeMotion() != NativeMotion.SPECIAL;
        }
        private boolean needsController(long now, LivingEntity target) {
            if (state.needsRecovery(now, progress.lastRoute(), progress.lastCombat(), progress.loopDetected())
                    || pursuit.needsDetour(now, target.getUUID())) return true;
            if (mob.getY() == flatJumpY && nativePath != null && nativePath == mob.getNavigation().getPath()
                    && !nativePath.isDone() && nativePath.getNextNode().y == flatJumpY) return true;
            // A route can finish while vanilla owns MOVE. Partial paths underneath
            // the player must not hide that result behind fresh movement credit.
            if (planner.approachStatus(mob.getUUID()) == NavigationPlanner.ApproachStatus.ORDINARY) return false;
            Path path = mob.getNavigation().getPath();
            return path == null || path.isDone() || !path.canReach();
        }
        @Override public boolean canContinueToUse() {
            if (closed || !context.owns(mob)) return false;
            if (committedDrop()) return true;
            LivingEntity target = mob.getTarget();
            return canPursue(target) && !yieldToMeleeQueue(target);
        }
        @Override public void start() {
            // Conflicting native Goal.stop may clear the previously selected room target.
            if (!eligible(mob, mob.getTarget()) && eligible(mob, reservedTarget)) mob.setTarget(reservedTarget);
            state.controlledSince = now();
            state.path = null;
            if (!committedDrop()) planner.cancelValidation(mob.getUUID());
            if (state.phase == RouteExecutionState.Phase.NATIVE) state.phase = RouteExecutionState.Phase.WAIT;
        }
        @Override public void stop() {
            // GoalSelector pause is not cancellation of a plan or of a committed drop.
            boolean doorHandoff = state.phase == RouteExecutionState.Phase.NATIVE && state.edge() != null
                    && state.edge().action() == TraversalEdge.Action.NATIVE_INTERACTION;
            if (!committedDrop() && !doorHandoff) mob.getNavigation().stop();
            state.path = null;
        }
        @Override public void tick() {
            long now = now();
            if (state.committedDrop()) { drop(now); return; }
            validationWaiting = false;
            LivingEntity target = mob.getTarget();
            if (!eligible(mob, target)) { clearCachedRoute(); planner.cancelMob(mob.getUUID()); return; }
            refreshIntent(now, target);
            if (state.plan == null && !acquirePlan(now, target)) return;
            executeEdge(now, mob.getTarget());
        }

        private void refreshIntent(long now, LivingEntity target) {
            MovementProfile actualProfile = MovementProfile.from(mob);
            if (!actualProfile.equals(profile)) {
                profile = actualProfile; replan(now, 0);
            }
            if (progress.loopDetected() && !loopHandled) {
                // No visited-position blacklist: the current plan is discarded, and finite progress clocks remain.
                TraversalEdge looping = state.edge();
                if (looping != null) planner.avoidEdge(mob.getUUID(), looping, now + 320);
                replan(now, 20); failures++; loopHandled = true;
            }
            if (!progress.loopDetected()) loopHandled = false;
            if (state.plan != null) {
                boolean nearTail = state.edgeIndex >= state.plan.edges().size() - 2 && !state.plan.intermediate();
                if (!state.plan.targetId().equals(target.getUUID()) || !PursuitPolicy.keepApproach(
                        mob.position(), state.plan.targetSnapshot(), state.lastTargetPosition, target.position(), nearTail))
                    replan(now, 0);
                else state.lastTargetPosition = target.position();
            }
        }

        private boolean acquirePlan(long now, LivingEntity target) {
            hold();
            if (state.yieldWhilePlanning(now, waitingForChunk(), planner.approachStatus(mob.getUUID()))
                    && nativeTerrainAvailable(target)) {
                state.nativeUntil = now + 4;
                state.phase = RouteExecutionState.Phase.NATIVE;
                return false;
            }
            if (now < state.nextRequest) return false;
            if (planningAlternative != null && !eligible(mob, planningAlternative)) planningAlternative = null;
            LivingEntity destination = planningAlternative == null ? target : planningAlternative;
            result = planner.requestPursuit(mob, destination.position(), destination.getUUID(), profile);
            if (result.status() != PlanningResult.Status.READY) {
                if (result.status() == PlanningResult.Status.UNREACHABLE) chooseAlternative(destination);
                else progress.waiting(now);
                return false;
            }
            if (planningAlternative != null) {
                mob.setTarget(planningAlternative);
                planningAlternative = null;
            }
            unreachableTargets.clear();
            state.usePlan(result.plan());
            state.lastTargetPosition = destination.position();
            // Native scheduling may have traversed part of the prefix. We still
            // validate the approach from the actual feet before issuing movement.
            state.edgeIndex = routeEntryIndex(state.plan.edges(), mob.position());
            progress.beginRoute(mob.getX(), mob.getY(), mob.getZ());
            planner.cancelValidation(mob.getUUID());
            startEdge(now);
            return true;
        }

        private void executeEdge(long now, LivingEntity target) {
            TraversalEdge edge = state.edge();
            if (edge == null) {
                // Give the next leg its normal planning turn before a partial
                // native path can pull the mob all the way back under the player.
                if (state.plan.intermediate()) state.controlledSince = now;
                replan(now, 0);
                return;
            }
            Vec3 commandEnd = edge.action() == TraversalEdge.Action.DROP
                    ? edge.controlPoints().get(1) : edge.to().feet();
            // Native opportunities and external forces can leave the previous short segment.
            // Such displacement needs a new start node, not an indefinitely pending proof.
            if (mob.position().distanceToSqr(commandEnd) > 9) { replan(now, 0); return; }
            if (edge.action() == TraversalEdge.Action.DROP) { drop(now); return; }
            if (mob.horizontalCollision && now >= nextCollisionProbe
                    && (edge.action() != TraversalEdge.Action.STEP || state.commandStarted && now - state.edgeStarted > 20)) {
                planner.cancelValidation(mob.getUUID()); nextCollisionProbe = now + 40;
            }
            if (planner.validator().isStanding(mob, edge.to(), profile, state.arrivalTolerance)) {
                arrive(edge.to(), now, state.arrivalTolerance); return;
            }
            // A push can put a mob inside the next narrow lane while the
            // alignment point is now behind it. Never award progress for the push.
            if (mob.onGround() && PassagePolicy.pastOpening(edge, state.nextEdge(), mob.position())) {
                checkHandoff(edge.to(), now, PassagePolicy.REJOIN_RADIUS, true);
                return;
            }
            // A correction can align the body with the opening before reaching
            // its exact midpoint. Retry the live turn after steering, at most
            // once per interval. A blocked turn still needs the correction.
            if (now >= nextAlignmentProbe && state.phase == RouteExecutionState.Phase.PRECISE
                    && state.arrivalTolerance == ALIGNMENT_TOLERANCE && PassagePolicy.preciseExit(edge, state.nextEdge())
                    && planner.validator().isStanding(mob, edge.to(), profile, PASSAGE_TOLERANCE)
                    && PassagePolicy.linedUp(state.nextEdge(), mob.position(), ALIGNMENT_TOLERANCE)) {
                // Keep requesting this handoff until its budgeted check finishes.
                // Otherwise the old approach cancels it on the very next tick.
                state.arrivalTolerance = PASSAGE_TOLERANCE;
                arrive(edge.to(), now, PASSAGE_TOLERANCE);
                return;
            }
            // Only interior centres eligible for a through proof can be bypassed.
            // A failed through proof tightens the tolerance, preventing a retry loop.
            if (state.arrivalTolerance == PASSAGE_TOLERANCE && mob.onGround()
                    && PursuitPolicy.longApproach(state.plan.edges().size())
                    && PassagePolicy.pastMerge(edge, state.nextEdge(), mob.position())) {
                checkHandoff(edge.to(), now, PassagePolicy.REJOIN_RADIUS, true);
                return;
            }
            // A native jump can land on the first half of the next stair.
            // Validate the actual support there instead of jumping back downhill.
            if (state.commandStarted && mob.onGround() && edge.action() == TraversalEdge.Action.STEP
                    && edge.to().feet().y > edge.from().feet().y && state.nextEdge() != null) {
                SurfaceNode middle = intermediateStep(state.nextEdge(), mob.position());
                if (middle != null) { arrive(middle, now, .4); return; }
            }
            TraversalValidator.Verdict verdict = planner.requestValidation(mob, edge, profile);
            if (verdict == TraversalValidator.Verdict.STALE) { replan(now, 0); return; }
            if (verdict == TraversalValidator.Verdict.NATIVE_INTERACTION) {
                if (!nativeTerrainAvailable(target)) {
                    hold(); validationWaiting = true; progress.waiting(now); return;
                }
                // Supply the verified approach path so the existing OpenDoorGoal can discover its door.
                follow(edge); planner.cancelValidation(mob.getUUID());
                state.nativeUntil = now + 4; state.phase = RouteExecutionState.Phase.NATIVE; return;
            }
            if (verdict == TraversalValidator.Verdict.UNKNOWN || verdict == TraversalValidator.Verdict.WAITING_CHUNK) {
                hold(); validationWaiting = true; progress.waiting(now); return;
            }
            if (verdict != TraversalValidator.Verdict.CLEAR) {
                // The validation used the mob's current position. An obstruction
                // seen only after a push does not disprove the original connection.
                fail(edge, verdict == TraversalValidator.Verdict.BLOCKED
                        && mob.position().distanceToSqr(edge.from().feet()) <= .22 * .22
                        ? NavigationGraphCache.FailureEvidence.STATIC_COLLISION
                        : NavigationGraphCache.FailureEvidence.EXTERNAL_DISPLACEMENT, now);
                return;
            }
            moveOnClearEdge(now, edge, target);
        }
        private void moveOnClearEdge(long now, TraversalEdge edge, LivingEntity target) {
            if (needsSpacing(now, edge, target)) {
                // Holding here neither advances the route nor renews a peer's clock.
                hold();
                state.recordHold(now, target.getUUID(), progress.lastRoute());
                state.path = null;
                return;
            }
            if (state.resumeAfterQueue() && planner.recheckAfterQueue(mob)) {
                hold(); validationWaiting = true; progress.waiting(now); return;
            }
            beginCommand(now);
            if (commandStalled(now)) {
                boolean crowded = !mob.level().getEntities(mob, mob.getBoundingBox().inflate(0.25),
                        entity -> entity instanceof Mob && entity.isAlive()).isEmpty();
                fail(edge, crowded ? NavigationGraphCache.FailureEvidence.DYNAMIC_CONGESTION
                        : NavigationGraphCache.FailureEvidence.EXTERNAL_DISPLACEMENT, now); return;
            }
            switch (edge.action()) {
                case WALK, STEP -> follow(edge);
                case PRECISE_MOVE -> {
                    state.phase = RouteExecutionState.Phase.PRECISE;
                    NativeNavigationGuard.controlledMove(context, mob);
                    NativeSegment.steerPrecise(mob, edge);
                }
                case NATIVE_INTERACTION -> follow(edge);
                default -> { }
            }
        }
        private boolean needsSpacing(long now, TraversalEdge edge, LivingEntity target) {
            // A narrow exit can funnel even a short approach into a single line.
            if (controllers.size() < 2 || target == null || !mob.onGround() || mob.distanceToSqr(target) <= 16
                    || edge.action() == TraversalEdge.Action.NATIVE_INTERACTION) return false;
            boolean longRoute = PursuitPolicy.longApproach(state.plan.edges().size());
            int entrance = longRoute ? -1 : PassagePolicy.firstPassageStep(state);
            if (!longRoute && entrance < 0) return false;
            // After a long wait, drop the extra flat spacing. A peer still
            // needs room to turn out of a shared entrance.
            boolean merging = state.takeMergeTurn(now, target.getUUID(), progress.lastRoute());
            boolean level = PassagePolicy.levelApproach(edge);
            TraversalEdge exit = state.nextEdge();
            Vec3 feet = mob.position();
            boolean occupied = false;
            for (Controller peer : controllers.values()) {
                if (peer == this || !PassagePolicy.nearby(feet, peer.mob.position())) continue;
                TraversalEdge ahead = peer.state.edge();
                if (ahead == null || peer.mob.getTarget() != target || !peer.mob.isAlive()) continue;
                Vec3 other = peer.mob.position();
                double radius = (mob.getBbWidth() + peer.mob.getBbWidth()) * .5;
                boolean following = (!merging || !level)
                        && PassagePolicy.followingTooClosely(feet, edge, other, ahead, radius, merging);
                if (!following && entrance >= 0)
                    following = PassagePolicy.clearingLane(state, entrance, feet, peer.state, other, radius);
                if (!PassagePolicy.waitForPeer(edge, exit, feet, ahead, peer.state.nextEdge(),
                        other, peer.mob.getId() < mob.getId(), following)) continue;
                if (!peer.state.plan.targetId().equals(target.getUUID()) || !context.owns(peer.mob)) continue;
                if (state.yieldTo(now, target.getUUID(), peer.state, peer.progress.lastRoute())) return true;
                if (PassagePolicy.sameOpening(edge, exit, ahead, peer.state.nextEdge())) {
                    // Still let the closer body line up. A stopped peer grants
                    // neither route progress nor extra time before recycling.
                    // A second peer may still have recent movement evidence.
                    occupied = true;
                }
            }
            if (occupied) {
                state.waitForSpace();
                if (PassagePolicy.preciseExit(edge, exit)) observeTraffic(now, target, exit);
            }
            return occupied;
        }

        private void observeTraffic(long now, LivingEntity target, TraversalEdge exit) {
            // The immediate neighbour may be replanning or have no progress
            // of its own. A mob just through the same opening can confirm
            // the flow, but cannot create a wait or supply a borrowed clock.
            for (Controller peer : controllers.values()) {
                if (peer == this || peer.mob.getTarget() != target || !peer.mob.isAlive()
                        || !PassagePolicy.clearedOpening(exit, peer.state, peer.mob.position())
                        || !target.getUUID().equals(peer.state.plan.targetId()) || !context.owns(peer.mob)) continue;
                if (state.waitForTraffic(now, target.getUUID(), peer.progress.lastRoute())) return;
            }
        }
        private void follow(TraversalEdge edge) {
            NativeNavigationGuard.follow(context, mob);
            Path actual = mob.getNavigation().getPath();
            if (NativeSegment.finishPrecisely(state.phase, actual, edge, mob.position(), mob.onGround())) {
                // Vanilla's waypoint tolerance is wider than physical portal arrival tolerance.
                // Finish the same proven edge without treating its Path cursor as actual arrival.
                // controlledMove clears the native Path; retain this phase on subsequent ticks
                // instead of rebuilding a two-node path back through the old departure node.
                state.phase = RouteExecutionState.Phase.PRECISE;
                NativeNavigationGuard.controlledMove(context, mob); move(edge.to().feet()); return;
            }
            state.phase = RouteExecutionState.Phase.FOLLOW;
            if (state.path == null || actual == null || actual.isDone() || !NativeSegment.sameSegment(actual, edge)) {
                actual = NativeSegment.install(mob.getNavigation(), edge, mob.onGround());
                if (actual == null) { replan(now(), 1); return; }
            }
            state.path = actual;
        }
        private void drop(long now) {
            TraversalEdge edge = state.edge();
            if (edge == null) { clearCachedRoute(); return; }
            NativeNavigationGuard.controlledMove(context, mob);
            mob.setXxa(0);
            Vec3 landing = edge.to().feet();
            if (state.phase == RouteExecutionState.Phase.JUMP
                    || state.phase == RouteExecutionState.Phase.FALL && state.jumpBraked) {
                hold(); mob.yya = 0;
                if (state.dropProofRevision != planner.cache().revision() || !MovementProfile.from(mob).equals(profile))
                    state.clearAfterLanding = true;
                // The launch tick still reports onGround until Entity.move consumes the impulse.
                if (now == state.jumpLaunchedAt) return;
                if (mob.onGround()) state.phase = RouteExecutionState.Phase.LAND;
                else {
                    Vec3 relative = mob.position().subtract(state.jumpOffset);
                    if (!state.jumpBraked && DropJump.reachedDeparture(state.dropJump, relative)) {
                        Vec3 velocity = mob.getDeltaMovement();
                        mob.setDeltaMovement(0, velocity.y, 0);
                        mob.hasImpulse = true;
                        state.jumpBraked = true;
                    }
                    // After the horizontal brake the body descends in the landing
                    // column. Keep checking the simulated arc, including any push.
                    if (state.jumpBraked && mob.getDeltaMovement().y < 0)
                        state.phase = RouteExecutionState.Phase.FALL;
                    // External pushes invalidate the landing proof, not the one-shot action.
                    int sample = (int) Math.min(now - state.jumpLaunchedAt, state.dropJump.samples().size() - 1L);
                    if (relative.distanceToSqr(state.dropJump.samples().get(sample)) > 0.25)
                        state.clearAfterLanding = true;
                    return;
                }
            }
            if (state.phase == RouteExecutionState.Phase.FALL) {
                // A changed revision can affect a deep shaft. Finish falling naturally,
                // then establish a new proof from the actual landing; do not scan the
                // entire dependency map synchronously on every airborne tick.
                if (state.dropProofRevision != planner.cache().revision()) state.clearAfterLanding = true;
                if (mob.onGround()) {
                    state.phase = RouteExecutionState.Phase.LAND;
                } else {
                    // Hold the validated landing column; never aim at a moving target in the air.
                    mob.getMoveControl().setWantedPosition(mob.getX(), mob.getY(), mob.getZ(), 0);
                    mob.setZza(0);
                    if (!planner.validator().validateDropDrift(mob, edge, profile)) state.clearAfterLanding = true;
                    return;
                }
            }
            if (state.phase == RouteExecutionState.Phase.LAND) {
                if (planner.validator().isStanding(mob, edge.to(), profile, 0.45) && !state.clearAfterLanding) {
                    arrive(edge.to(), now, 0.45);
                } else replan(now, 1);
                state.clearAfterLanding = false;
                return;
            }
            if (!mob.onGround()) { state.phase = RouteExecutionState.Phase.FALL; state.previousY = mob.getY(); return; }
            if (state.phase == RouteExecutionState.Phase.COMMIT && DropJump.required(edge) && !state.jumpDeclined
                    && state.dropJump == null) {
                state.jumpProofStarted = now;
                state.dropJump = planDropJump(edge);
                if (state.dropJump == null) state.jumpDeclined = true;
            }
            if (state.dropJump != null && !state.jumpDeclined) {
                tryDropJump(edge, now); return;
            }
            TraversalValidator.Verdict verdict = planner.requestValidation(mob, edge, profile);
            if (verdict == TraversalValidator.Verdict.STALE) { replan(now, 0); return; }
            if (verdict == TraversalValidator.Verdict.UNKNOWN || verdict == TraversalValidator.Verdict.WAITING_CHUNK) {
                hold(); validationWaiting = true; progress.waiting(now); return;
            }
            if (verdict != TraversalValidator.Verdict.CLEAR) {
                fail(edge, NavigationGraphCache.FailureEvidence.EXTERNAL_DISPLACEMENT, now); return;
            }
            state.dropProofRevision = planner.cache().revision();
            beginCommand(now);
            Vec3 start = edge.from().feet();
            if (state.phase != RouteExecutionState.Phase.COMMIT && mob.position().distanceToSqr(start) > 0.12) {
                state.phase = RouteExecutionState.Phase.APPROACH; move(start); return;
            }
            if (state.phase != RouteExecutionState.Phase.COMMIT) {
                // Approach may take several ticks. Prove the selected ordinary fall or
                // forward arc from this launch region before the first command over the edge.
                hold(); state.phase = RouteExecutionState.Phase.COMMIT;
                state.commandStarted = false;
                planner.cancelValidation(mob.getUUID()); return;
            }
            // This also bounds the old residual-drift wait when a crowd keeps pushing the mob.
            if (commandStalled(now)) {
                fail(edge, NavigationGraphCache.FailureEvidence.EXTERNAL_DISPLACEMENT, now); return;
            }
            if (!planner.validator().validateDropDrift(mob, edge, profile)) {
                // Let native friction remove residual approach velocity before crossing the edge.
                mob.getMoveControl().setWantedPosition(mob.getX(), mob.getY(), mob.getZ(), 0);
                return;
            }
            state.phase = RouteExecutionState.Phase.COMMIT;
            Vec3 offEdge = edge.controlPoints().size() < 2 ? new Vec3(landing.x, start.y, landing.z)
                    : edge.controlPoints().get(1);
            double attributeSpeed = mob.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.MOVEMENT_SPEED);
            double speed = attributeSpeed <= 0 ? 0 : Math.min(1.15, 0.09 / attributeSpeed);
            mob.getMoveControl().setWantedPosition(offEdge.x, offEdge.y, offEdge.z, speed);
            if (commandStalled(now))
                fail(edge, NavigationGraphCache.FailureEvidence.EXTERNAL_DISPLACEMENT, now);
        }
        private DropJump.Plan planDropJump(TraversalEdge edge) {
            double drag = jumpFirstDrag();
            return Double.isFinite(drag) ? DropJump.plan(mob.position(), edge.controlPoints().get(1),
                    edge.to().feet(), drag) : null;
        }
        private double jumpFirstDrag() {
            // Match Entity.getBlockPosBelowThatAffectsMyMovement without loading terrain.
            BlockPos support = mob.getOnPos().atY(net.minecraft.util.Mth.floor(mob.getY() - 0.500001F));
            if (!context.level().hasChunkAt(support) || !context.level().hasChunkAt(mob.blockPosition()))
                return Double.NaN;
            if (mob.isNoGravity() || mob.shouldDiscardFriction() || mob.isFallFlying() || mob.onClimbable()
                    || mob.isInFluidType() || mob.hasEffect(net.minecraft.world.effect.MobEffects.LEVITATION)
                    || mob.hasEffect(net.minecraft.world.effect.MobEffects.SLOW_FALLING)
                    || Math.abs(mob.getAttributeValue(net.minecraftforge.common.ForgeMod.ENTITY_GRAVITY.get())
                        - DropJump.GRAVITY) > TraversalMath.EPSILON) return Double.NaN;
            var surface = context.level().getBlockState(support);
            if (surface.getBlock().getSpeedFactor() != 1.0F) return Double.NaN;
            return surface.getFriction(context.level(), support, mob) * 0.91F;
        }
        private void tryDropJump(TraversalEdge edge, long now) {
            hold();
            // A changing/crowded launch region can reject this optional action, but cannot wait forever.
            if (now - state.jumpProofStarted > 80) { declineDropJump(); return; }
            if (!planner.validator().jumpSnapshotApplies(mob, state.dropJump)) {
                planner.cancelValidation(mob.getUUID());
                state.dropJump = planDropJump(edge);
                if (state.dropJump == null) { declineDropJump(); return; }
            }
            TraversalValidator.Verdict verdict = planner.requestJumpValidation(mob, edge, profile, state.dropJump);
            if (verdict == TraversalValidator.Verdict.STALE) { replan(now, 0); return; }
            if (verdict == TraversalValidator.Verdict.UNKNOWN || verdict == TraversalValidator.Verdict.WAITING_CHUNK) {
                validationWaiting = true; progress.waiting(now); return;
            }
            double drag = jumpFirstDrag();
            if (verdict != TraversalValidator.Verdict.CLEAR || !Double.isFinite(drag)
                    || Math.abs(drag - state.dropJump.firstDrag()) > TraversalMath.EPSILON) {
                declineDropJump(); return;
            }
            // Consume any pending vanilla jump request before installing exactly one fixed impulse.
            mob.getJumpControl().tick(); mob.setJumping(false); mob.yya = 0;
            state.jumpOffset = mob.position().subtract(state.dropJump.origin());
            state.jumpLaunchedAt = now; state.jumpBraked = false;
            state.dropProofRevision = planner.cache().revision();
            state.phase = RouteExecutionState.Phase.JUMP;
            mob.setDeltaMovement(state.dropJump.initialVelocity()); mob.hasImpulse = true;
            validationWaiting = false;
        }
        private void declineDropJump() {
            state.dropJump = null; state.jumpDeclined = true;
            planner.cancelValidation(mob.getUUID());
            // Ordinary DROP obtains fresh evidence; a blocked jump arc does not blacklist the route.
            state.commandStarted = false;
            validationWaiting = false;
        }
        private boolean commandStalled(long now) {
            // Slow support surfaces can require more than 40 ticks for 0.2 blocks.
            // Monotonic local movement keeps the command alive without renewing the
            // independent route/combat/waiting clocks or crediting repeated oscillation.
            return now >= state.passageGraceUntil(state.plan.targetId())
                    && now - state.edgeStarted > 80 && now - progress.lastRoute() > 40
                    && now - state.lastCommandMotion > 40;
        }
        private void move(Vec3 point) { mob.getMoveControl().setWantedPosition(point.x, point.y, point.z, 1.15); }
        private void hold() {
            NativeNavigationGuard.controlledMove(context, mob);
            mob.getMoveControl().setWantedPosition(mob.getX(), mob.getY(), mob.getZ(), 0);
            mob.setXxa(0); mob.setZza(0);
        }
        private boolean waitingForChunk() { return result.status() == PlanningResult.Status.WAITING_CHUNK; }
        private void beginCommand(long now) {
            if (!state.commandStarted) {
                state.commandStarted = true; state.edgeStarted = now; state.lastCommandMotion = now;
            }
        }
        private void arrive(SurfaceNode destination, long now, double tolerance) {
            checkHandoff(destination, now, tolerance, false);
        }
        private void checkHandoff(SurfaceNode destination, long now, double tolerance, boolean rejoining) {
            hold();
            TraversalEdge onward = state.nextEdge();
            // Use the same rule as startEdge. In particular a short precise
            // correction can end inside the arrival radius while the next
            // walk is still obstructed by the inside corner of a stair.
            boolean passage = onward != null && destination.equals(onward.from())
                    && canPassOffCentre(state.edge(), onward);
            boolean precise = passage && onward.action() == TraversalEdge.Action.PRECISE_MOVE;
            double correction = precise ? ALIGNMENT_TOLERANCE : CORNER_TOLERANCE;
            TraversalValidator.Verdict verdict = passage
                    ? planner.requestValidation(mob, onward, profile, tolerance)
                    : planner.requestArrivalValidation(mob, destination, profile, tolerance);
            if (verdict == TraversalValidator.Verdict.CLEAR) {
                // A through proof is already the next edge's live validation.
                if (!passage) planner.cancelValidation(mob.getUUID());
                if (rejoining) {
                    // Adopt the next edge as at plan entry. Missing the waypoint
                    // is neither an arrival nor proof of route or portal progress.
                    progress.beginRoute(mob.getX(), mob.getY(), mob.getZ());
                    state.edgeIndex++;
                    startEdge(now);
                } else complete(now);
                if (onward == null || state.phase == RouteExecutionState.Phase.NATIVE) return;
                if (passage) moveOnClearEdge(now, onward, mob.getTarget());
                else planner.requestValidation(mob, onward, profile);
            }
            else if (passage && !(precise && rejoining) && verdict == TraversalValidator.Verdict.BLOCKED
                    && tolerance > correction && mob.position().distanceToSqr(destination.feet()) > correction * correction) {
                // A turn made from the near side of the cell may clip an inside
                // corner. Finish the original, proved centre before retrying.
                state.arrivalTolerance = correction;
                if (precise) nextAlignmentProbe = now + ALIGNMENT_RETRY_TICKS;
                planner.cancelValidation(mob.getUUID());
                state.path = null;
            }
            else if (verdict == TraversalValidator.Verdict.BLOCKED || verdict == TraversalValidator.Verdict.STALE
                    || verdict == TraversalValidator.Verdict.NATIVE_INTERACTION) replan(now, 1);
            else { validationWaiting = true; progress.waiting(now); }
        }
        private void startEdge(long now) {
            nextAlignmentProbe = 0;
            state.leaveQueue();
            state.edgeStarted = now; state.commandStarted = false; state.path = null; state.previousY = mob.getY();
            state.dropProofRevision = Long.MIN_VALUE;
            state.resetDropJump();
            state.furthestCommandProjection = 0; state.lastCommandMotion = now;
            state.edgeKey = state.edge() == null ? null : key(state.edge());
            state.arrivalTolerance = controllers.size() > 1 && state.edge() != null
                    && state.nextEdge() != null && canPassOffCentre(state.edge(), state.nextEdge()) ? PASSAGE_TOLERANCE : .22;
            state.phase = state.edge() != null && state.edge().action() == TraversalEdge.Action.DROP
                    ? RouteExecutionState.Phase.APPROACH : RouteExecutionState.Phase.FOLLOW;
            if (state.plan != null) planner.cache().pin(mob.getUUID(), state.plan.edges(), state.edgeIndex);
        }
        private void complete(long now) {
            TraversalEdge edge = state.edge();
            if (edge != null) {
                progress.completed(now, state.edgeKey);
                if (!edge.from().tile().equals(edge.to().tile()))
                    progress.portal(state.edgeKey);
                if (mob.onGround())
                    progress.verifiedArrival(now, state.edgeKey, edge.from().feet().distanceTo(edge.to().feet()),
                            mob.getX(), mob.getY(), mob.getZ());
            }
            state.edgeIndex++; startEdge(now);
            LivingEntity target = mob.getTarget();
            double distance = target == null ? Double.POSITIVE_INFINITY : mob.distanceToSqr(target);
            boolean leapOpportunity = mob instanceof Wolf && distance >= 4 && distance <= 16;
            if (leapOpportunity && state.needsNativeOpportunity(now, waitingForChunk(), true)
                    && nativeTerrainAvailable(target)) {
                mob.getNavigation().stop(); state.nativeUntil = now + 4;
                state.phase = RouteExecutionState.Phase.NATIVE;
            }
        }
        private void replan(long now, int delay) {
            LivingEntity destination = planningAlternative == null ? mob.getTarget() : planningAlternative;
            boolean continuing = result.status() != PlanningResult.Status.UNREACHABLE && eligible(mob, destination);
            boolean repair = continuing && planner.prepareRepair(mob, state.plan, state.edgeIndex,
                    destination.getUUID(), destination.position(), profile);
            // On a long route MOVE may have been acquired hundreds of ticks
            // before a nudge spoiled a narrow turn. Only recent progress can
            // defer the next native retry, even if no repair suffix is left.
            if (repair || continuing && state.aligningLongRoute())
                state.controlledSince = Math.max(state.controlledSince, progress.lastRoute());
            clearCachedRoute(continuing ? destination.getUUID() : null);
            if (!repair) planner.cancelRequest(mob.getUUID());
            state.nextRequest = now + delay;
            validationWaiting = false;
            // A rejected precise/drop edge may still own MoveControl's previous command.
            // Stop that command in this tick, before native movement applies it again.
            hold();
        }
        private void clearCachedRoute() {
            clearCachedRoute(null);
        }
        private void clearCachedRoute(UUID continuingTarget) {
            result = PlanningResult.pending(PlanningResult.Reason.BUILD);
            state.clearRoute(continuingTarget);
        }
        /** A successful approach must not leave an unused search or pinned plan behind. */
        private void releaseApproach() {
            if (state.plan == null && !planner.hasRequest(mob.getUUID())) return;
            clearCachedRoute();
            planner.cancelRequest(mob.getUUID());
            validationWaiting = false;
            planningAlternative = null;
            unreachableTargets.clear();
        }
        private void fail(TraversalEdge edge, NavigationGraphCache.FailureEvidence evidence, long now) {
            planner.reportExecutionFailure(edge, profile, evidence); failures++;
            replan(now, evidence == NavigationGraphCache.FailureEvidence.DYNAMIC_CONGESTION ? 20 : 1);
        }
        private void chooseAlternative(LivingEntity failed) {
            List<ServerPlayer> candidates;
            try {
                candidates = context.validPlayers().get();
                if (candidates == null) candidates = List.of();
            } catch (RuntimeException unavailable) { candidates = List.of(); }
            unreachableTargets.add(failed.getUUID());
            planningAlternative = candidates.stream().filter(Objects::nonNull).filter(player -> !unreachableTargets.contains(player.getUUID())
                            && eligible(mob, player)).min(Comparator.comparingDouble(mob::distanceToSqr)).orElse(null);
            if (planningAlternative != null) replan(now(), 0);
            else {
                // All eligible candidates were conclusively exhausted. A later terrain
                // recheck must not revive the completed round's computation allowance.
                progress.retireWaiting();
                unreachableTargets.clear(); replan(now(), 40); result = PlanningResult.unreachable();
            }
        }
        private boolean engaged(LivingEntity target) {
            return target != null && !(mob instanceof Creeper)
                    && (MeleeQueue.ranged(mob) ? mob.distanceToSqr(target) <= 225 : MeleeQueue.inReach(mob, target))
                    && visible(target);
        }
        private boolean visible(LivingEntity target) {
            return nativeTerrainAvailable(target) && mob.getSensing().hasLineOfSight(target);
        }
        private boolean yieldToMeleeQueue(LivingEntity target) {
            if (controllers.size() < 2 || waitingForChunk() || result.status() == PlanningResult.Status.UNREACHABLE
                    || !MeleeQueue.nearTarget(mob, target)) return false;
            long now = now();
            if (!queue.due(now, target.getUUID())) return false;
            if (!queue.sample(now, target.getUUID(), mob.getY(), blockedByMeleeQueue(target))) return false;
            // Keep native steering and melee responsive to gaps. A fresh graph
            // path to this same occupied position cannot help the rear row.
            releaseApproach();
            state.nativeUntil = queue.nextCheck();
            return true;
        }
        private boolean blockedByMeleeQueue(LivingEntity target) {
            if (controllers.size() < 2 || !MeleeQueue.nearTarget(mob, target) || !visible(target)) return false;
            boolean blocked = false, frontEngaged = false;
            // Only room members can supply evidence. No world entity query, no chunk loads.
            for (Controller other : controllers.values()) {
                PathfinderMob peer = other.mob;
                if (peer == mob || peer.getTarget() != target || !peer.isAlive() || !peer.onGround()
                        || peer.isPassenger() || Math.abs(peer.getY() - mob.getY()) > .5) continue;
                boolean inFront = !blocked && MeleeQueue.blocks(mob.position(), target.position(),
                        peer.position(), (peer.getBbWidth() + mob.getBbWidth()) * .5);
                boolean atPlayer = !frontEngaged && MeleeQueue.inReach(peer, target);
                if ((!inFront && !atPlayer) || !context.owns(peer) || !context.contains(peer.position())
                        || peer instanceof Creeper || MeleeQueue.ranged(peer)) continue;
                blocked |= inFront;
                frontEngaged |= atPlayer && other.visible(target);
                if (blocked && frontEngaged) return true;
            }
            return false;
        }
        private boolean nativeTerrainAvailable(LivingEntity target) {
            if (target == null || target.level() != context.level()) return false;
            BlockPos targetPos = target.blockPosition();
            if (context.level().getChunkSource().getChunkNow(targetPos.getX() >> 4, targetPos.getZ() >> 4) == null)
                return false;
            // LivingEntity.hasLineOfSight returns without reading terrain beyond 128.
            Vec3 eye = mob.getEyePosition(), targetEye = target.getEyePosition();
            if (eye.distanceToSqr(targetEye) > 128 * 128) return true;
            // Match BlockGetter.traverseBlocks' endpoint extension so an eye exactly
            // on a chunk boundary cannot read the unchecked side of that boundary.
            double startX = net.minecraft.util.Mth.lerp(-1.0E-7, eye.x, targetEye.x);
            double endX = net.minecraft.util.Mth.lerp(-1.0E-7, targetEye.x, eye.x);
            double startZ = net.minecraft.util.Mth.lerp(-1.0E-7, eye.z, targetEye.z);
            double endZ = net.minecraft.util.Mth.lerp(-1.0E-7, targetEye.z, eye.z);
            int minX = net.minecraft.util.Mth.floor(Math.min(startX, endX)) >> 4;
            int maxX = net.minecraft.util.Mth.floor(Math.max(startX, endX)) >> 4;
            int minZ = net.minecraft.util.Mth.floor(Math.min(startZ, endZ)) >> 4;
            int maxZ = net.minecraft.util.Mth.floor(Math.max(startZ, endZ)) >> 4;
            for (int x = minX; x <= maxX; x++) for (int z = minZ; z <= maxZ; z++)
                if (context.level().getChunkSource().getChunkNow(x, z) == null) return false;
            return true;
        }
        private NativeMotion nativeMotion() {
            if (mob.isPassenger() || mob.isInWaterOrBubble() || mob.isInLava()) return NativeMotion.SPECIAL;
            if (mob instanceof Creeper creeper && (creeper.isIgnited() || creeper.getSwellDir() > 0
                    || mob.getTarget() != null && mob.distanceToSqr(mob.getTarget()) < 9
                    && visible(mob.getTarget()))) return NativeMotion.SPECIAL;
            NativeMotion motion = NativeMotion.CHASE;
            for (WrappedGoal wrapped : mob.goalSelector.getAvailableGoals()) {
                if (!wrapped.isRunning()) continue;
                Goal goal = wrapped.getGoal();
                if (goal instanceof WaterAvoidingRandomStrollGoal || goal.getClass() == RandomStrollGoal.class) {
                    motion = NativeMotion.STROLL;
                    continue;
                }
                if (goal != this && !(goal instanceof TerrainWaitGoal)
                        && !(goal instanceof MeleeAttackGoal) && !(goal instanceof RangedBowAttackGoal<?>)
                        && !(goal instanceof SwellGoal) && (goal instanceof DoorInteractGoal
                        || goal.getFlags().contains(Flag.MOVE) || goal.getFlags().contains(Flag.JUMP)))
                    return NativeMotion.SPECIAL;
            }
            return motion;
        }
    }
    /** A candidate for a budgeted support check, never a proof by itself. */
    static SurfaceNode intermediateStep(TraversalEdge next, Vec3 feet) {
        if (next.action() != TraversalEdge.Action.STEP) return null;
        Vec3 from = next.from().feet(), to = next.to().feet();
        if (to.y - from.y != 1 || Math.abs(feet.y - from.y - .5) > NavigationTuning.EPSILON) return null;
        Vec3 middle = from.lerp(to, .5);
        if (feet.distanceToSqr(middle) > .4 * .4) return null;
        var tile = NavigationGraphCache.TileKey.at(middle);
        if (tile.equals(next.from().tile())) return new SurfaceNode(middle, next.from().version());
        if (tile.equals(next.to().tile())) return new SurfaceNode(middle, next.to().version());
        return null;
    }

    /** The live proof covers both support at the current feet and the sweep into the exit. */
    static boolean canPassOffCentre(TraversalEdge current, TraversalEdge next) {
        if (PassagePolicy.preciseExit(current, next)) return true;
        if (!current.to().equals(next.from()) || current.action() == TraversalEdge.Action.DROP
                || current.action() == TraversalEdge.Action.NATIVE_INTERACTION
                || next.action() != TraversalEdge.Action.WALK && next.action() != TraversalEdge.Action.STEP) return false;
        Vec3 feet = current.to().feet();
        return feet.x == Math.floor(feet.x) + .5 && feet.z == Math.floor(feet.z) + .5 && feet.y == Math.floor(feet.y);
    }
    /** Bounded local adoption; a distant start still falls back to the budgeted planner. */
    static int routeEntryIndex(List<TraversalEdge> edges, Vec3 position) {
        int nearest = 0;
        double best = 0.75 * 0.75;
        // This is an execution cursor adjustment, never a reachability or route-length cap.
        for (int index = 0; index < Math.min(64, edges.size()); index++) {
            TraversalEdge edge = edges.get(index);
            Vec3 from = edge.from().feet(), end = edge.to().feet();
            Vec3 delta = end.subtract(from);
            boolean local = edge.action() != TraversalEdge.Action.DROP
                    && edge.action() != TraversalEdge.Action.NATIVE_INTERACTION;
            double fraction = !local || delta.lengthSqr() < 1.0E-12 ? 0
                    : Math.max(0, Math.min(1, position.subtract(from).dot(delta) / delta.lengthSqr()));
            double distance = position.distanceToSqr(from.add(delta.scale(fraction)));
            if (distance < best - 1.0E-9) { nearest = index; best = distance; }
        }
        return nearest;
    }
    private static String key(TraversalEdge edge) {
        return edge.from().feet() + ">" + edge.to().feet() + ":" + edge.action() + ":" + edge.dependencies();
    }
}
