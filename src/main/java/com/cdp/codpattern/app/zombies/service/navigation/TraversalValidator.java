package com.cdp.codpattern.app.zombies.service.navigation;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.OpenDoorGoal;
import net.minecraft.world.entity.ai.navigation.GroundPathNavigation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.pathfinder.BlockPathTypes;
import net.minecraft.world.level.pathfinder.WalkNodeEvaluator;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.EntityCollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Main-thread, shape-based directed movement evidence. A cursor owns its entity collision context;
 * neither the entity nor the world is moved while exploring a hypothetical surface.
 */
public final class TraversalValidator {
    public static final double EPSILON = TraversalMath.EPSILON;
    public static final double DROP_DRIFT = 0.20;
    // A 0.6-wide body can drift this far from a centred step and still fit
    // inside one lane. Larger pushes require a new live sweep.
    static final double MOVEMENT_DRIFT = .15;
    public static final double JUMP_POSITION_TOLERANCE = 0.10;
    private static final int SHAPE_BATCH = 16;
    static final int BLOCK_BATCH = 8;
    private static final int CACHED_CELL_BATCH = 128;
    private static final double EXPOSED_STEP_COST = 2;
    // Exact vanilla Block/AirBlock collision methods do not inspect CollisionContext.
    // Keep the full entity/profile key, but avoid rereading overlapping shaft layers solely
    // because the hypothetical feet moved down one block. All subclasses retain feetY.
    private static final double CONTEXT_INDEPENDENT_FEET = Double.NEGATIVE_INFINITY;
    // Proven context-independent state snapshots have no projected-feet dependency. This separate
    // key never supplies CachedCell/path-type evidence to the general shape scan.
    private static final double FLAT_PROOF_STATE = Double.POSITIVE_INFINITY;
    private static final int MAX_LOCAL_BOXES = 1024;
    private static final int MAX_CANDIDATES = 1024;
    private static final int[] CURRENT_COLUMN = {0, 0};
    private static final int[][] DIRECTIONS = {{1,0},{-1,0},{0,1},{0,-1},{1,1},{1,-1},{-1,1},{-1,-1}};
    private final NavigationContext context;
    private final NavigationGraphCache cache;
    private long fastNeighborScans;
    private long simplifiedStairScans;
    private long readBatches,chunkChecks,reusedChunkChecks,tileVersionChecks,reusedTileVersions;
    private final long[] scanWorkUnits = new long[ScanPhase.values().length];
    private long blockReads,shapeQueries,geometryCacheHits,flatStateCacheHits;
    private long yuushyaFlatProofCells,ordinarySolidCacheWrites,ordinarySolidCacheHits,yuushyaSolidCacheHits;
    private long yuushyaShapeReads,yuushyaShapeBatchHits;

    private enum ScanPhase {
        LOCATE("locate"), CONNECTION("connection"), FLAT_PROOF("flatProof"), FLAT_EDGES("flatEdges"),
        LOCAL_SHAPE("localShape"), NATIVE_CANDIDATES("nativeCandidates"), NATIVE_EDGES("nativeEdges"),
        FINE_CANDIDATES("fineCandidates"), FINE_EDGES("fineEdges"), DROP("drop"),
        NEIGHBOR_COMPLETION("neighborCompletion"), VALIDATION("validation"),
        JUMP_VALIDATION("jumpValidation"), PROBE("probe"), STAIR_SURVEY("stairSurvey");
        private final String key;
        ScanPhase(String key) { this.key = key; }
    }

    /**
     * Lifetime counters for this validator. Each charged advance work unit belongs to exactly
     * one phase, including retries and completion bookkeeping. Read counters also include
     * synchronous scans; they count only this class's direct world/shape calls and successful
     * cell-cache lookups, not reads performed internally by Minecraft or block callbacks.
     * yuushyaShapeReads/yuushyaShapeBatchHits count only FlatProof and ordinary-solid cache
     * rechecks; initial full ShapeScan queries remain in shapeQueries, not these two counters.
     */
    public record ScanStats(Map<String,Long> workUnits,long blockReads,long shapeQueries,
            long geometryCacheHits,long flatStateCacheHits,long yuushyaFlatProofCells,
            long ordinarySolidCacheWrites,long ordinarySolidCacheHits,long yuushyaSolidCacheHits,
            long yuushyaShapeReads,long yuushyaShapeBatchHits) {
        public ScanStats { workUnits = Collections.unmodifiableMap(new LinkedHashMap<>(workUnits)); }
    }
    public ScanStats scanStats() {
        Map<String,Long> workUnits = new LinkedHashMap<>();
        for (ScanPhase phase : ScanPhase.values()) workUnits.put(phase.key,scanWorkUnits[phase.ordinal()]);
        return new ScanStats(workUnits,blockReads,shapeQueries,geometryCacheHits,flatStateCacheHits,
                yuushyaFlatProofCells,ordinarySolidCacheWrites,ordinarySolidCacheHits,yuushyaSolidCacheHits,
                yuushyaShapeReads,yuushyaShapeBatchHits);
    }
    private void recordScanWork(ScanPhase phase) { scanWorkUnits[phase.ordinal()]++; }

    void advanceSurvey(StairSurvey survey) {
        recordScanWork(ScanPhase.STAIR_SURVEY);
        blockReads += survey.advance(context);
    }

    public long fastNeighborScans() { return fastNeighborScans; }
    public long simplifiedStairScans() { return simplifiedStairScans; }
    public record SliceReadStats(long batches,long chunkChecks,long reusedChunkChecks,
            long tileVersionChecks,long reusedTileVersions) { }
    public SliceReadStats sliceReadStats() {
        return new SliceReadStats(readBatches,chunkChecks,reusedChunkChecks,tileVersionChecks,reusedTileVersions);
    }

    public enum Verdict { CLEAR, BLOCKED, WAITING_CHUNK, UNKNOWN, STALE, NATIVE_INTERACTION }
    public enum ScanStatus { PENDING, COMPLETE, WAITING_CHUNK, RESOURCE_LIMITED }
    public record NeighborBatch(List<TraversalEdge> edges, ScanStatus status, int workUsed) {
        public NeighborBatch { edges = List.copyOf(edges); }
    }
    public record ValidationBatch(Verdict verdict, ScanStatus status, int workUsed) { }
    public record LocateBatch(@Nullable SurfaceNode node,ScanStatus status,int workUsed) { }
    public record ProbeBatch(long fingerprint,ScanStatus status,int workUsed) { }
    public record ShapeEvidence(AABB area,double feetY,long fingerprint) { }

    public TraversalValidator(NavigationContext context, NavigationGraphCache cache) {
        this.context = context;
        this.cache = cache;
    }

    /** Submit this cursor to the same room/server geometry budget as neighbour generation. */
    public ValidationCursor beginValidation(Mob mob, TraversalEdge edge, MovementProfile profile) {
        return new ValidationCursor(mob,edge,profile,0);
    }
    /** The movement scan contains the actual standing body and its support. */
    ValidationCursor beginPassage(Mob mob, TraversalEdge edge, MovementProfile profile, double tolerance) {
        if (!(tolerance > 0) || edge.action() != TraversalEdge.Action.STEP && !PassagePolicy.levelApproach(edge))
            throw new IllegalArgumentException("Through validation requires a level move or step and arrival tolerance");
        return new ValidationCursor(mob,edge,profile,tolerance);
    }
    public ValidationCursor beginStanding(Mob mob,SurfaceNode target,MovementProfile profile,double tolerance) {
        return new ValidationCursor(mob,target,profile,tolerance);
    }

    /** A jump has separate evidence: the vertical DROP proof does not include its rising arc. */
    public JumpCursor beginJumpValidation(Mob mob, TraversalEdge edge, MovementProfile profile, DropJump.Plan plan) {
        return new JumpCursor(mob, edge, profile, plan);
    }

    public boolean jumpSnapshotApplies(Mob mob, DropJump.Plan plan) {
        if (plan == null || !context.owns(mob) || !mob.onGround() || !finite(mob.position())) return false;
        Vec3 delta = mob.position().subtract(plan.origin());
        return Math.abs(delta.y) <= EPSILON
                && delta.x * delta.x + delta.z * delta.z
                <= (JUMP_POSITION_TOLERANCE + EPSILON) * (JUMP_POSITION_TOLERANCE + EPSILON);
    }

    public boolean jumpSnapshotApplies(JumpCursor cursor) { return jumpSnapshotApplies(cursor.mob, cursor.plan); }

    public ValidationBatch advanceJumpValidation(JumpCursor cursor, int workUnits, long deadlineNanos) {
        int used = 0;
        while (!cursor.done && used < workUnits && System.nanoTime() < deadlineNanos) {
            used++;
            recordScanWork(ScanPhase.JUMP_VALIDATION);
            if (!jumpSnapshotApplies(cursor)) { cursor.finish(Verdict.UNKNOWN); break; }
            if (!cursor.samplesReserved) {
                if (!cursor.memory.reserve(cursor.plan.samples().size()))
                    return new ValidationBatch(Verdict.UNKNOWN, ScanStatus.RESOURCE_LIMITED, used);
                cursor.samplesReserved = true;
            }
            if (!cursor.inputReady || cursor.provisionalClear || cursor.evidenceRevision != cache.revision()) {
                cursor.verifyEvidenceBatch();
                continue;
            }
            if (cursor.scan == null) {
                Vec3 from = cursor.plan.samples().get(cursor.segment - 1), to = cursor.plan.samples().get(cursor.segment);
                if (!finite(from) || !finite(to)) { cursor.finish(Verdict.BLOCKED); break; }
                // Speed factors can act through the block below the feet even before landing.
                AABB area = bodyAt(cursor.envelope, from).minmax(bodyAt(cursor.envelope, to)).expandTowards(0, -0.51, 0);
                cursor.scan = new ShapeScan(cursor.mob, area, from.y);
                cursor.scan.jumpMotionChecks = true;
            }
            if (!cursor.scan.done) {
                cursor.scan.advance();
                if (cursor.scan.waiting) return new ValidationBatch(Verdict.WAITING_CHUNK, ScanStatus.WAITING_CHUNK, used);
                if (cursor.scan.limited) return new ValidationBatch(Verdict.UNKNOWN, ScanStatus.RESOURCE_LIMITED, used);
                continue;
            }
            if (cursor.scanDependencies == null) cursor.scanDependencies = cursor.scan.dependencies.entrySet().iterator();
            int retained = 0;
            while (retained < BLOCK_BATCH && (cursor.nextDependency != null || cursor.scanDependencies.hasNext())) {
                if (cursor.nextDependency == null) cursor.nextDependency = cursor.scanDependencies.next();
                var dependency = cursor.nextDependency;
                Long previous = cursor.dependencies.get(dependency.getKey());
                if (previous != null && !previous.equals(dependency.getValue())) { cursor.finish(Verdict.STALE); break; }
                if (previous == null) {
                    if (!cursor.memory.reserve(1)) return new ValidationBatch(Verdict.UNKNOWN, ScanStatus.RESOURCE_LIMITED, used);
                    cursor.dependencies.put(dependency.getKey(), dependency.getValue());
                }
                cursor.nextDependency = null; retained++;
            }
            if (cursor.done) break;
            if (cursor.nextDependency != null || cursor.scanDependencies.hasNext()) continue;
            Vec3 from = cursor.plan.samples().get(cursor.segment - 1), to = cursor.plan.samples().get(cursor.segment);
            if (cursor.scan.jumpMotionBlocked || !clearSweep(from, to, cursor.envelope, cursor.scan)) {
                cursor.finish(Verdict.BLOCKED); break;
            }
            boolean last = cursor.segment == cursor.plan.samples().size() - 1;
            if (last) {
                // Earlier contacts are rejected by the segment sweeps; this is the first proven support.
                for (double dx : new double[]{-JUMP_POSITION_TOLERANCE, 0, JUMP_POSITION_TOLERANCE})
                    for (double dz : new double[]{-JUMP_POSITION_TOLERANCE, 0, JUMP_POSITION_TOLERANCE})
                        if (!standing(to.add(dx, 0, dz), cursor.profile, cursor.scan)) cursor.finish(Verdict.BLOCKED);
                if (cursor.done) break;
            }
            cursor.scan.close(); cursor.scan = null; cursor.scanDependencies = null;
            if (last) { cursor.provisionalClear = true; cursor.restartEvidenceCheck(); }
            else cursor.segment++;
        }
        return new ValidationBatch(cursor.verdict, cursor.done ? ScanStatus.COMPLETE : ScanStatus.PENDING, used);
    }

    public final class JumpCursor implements AutoCloseable {
        private final Mob mob;
        private final TraversalEdge edge;
        private final MovementProfile profile, envelope;
        private final DropJump.Plan plan;
        private final NavigationGraphCache.TransientLease memory = cache.transientLease();
        private final Map<NavigationGraphCache.TileKey, Long> dependencies = new HashMap<>();
        private Iterator<Map.Entry<NavigationGraphCache.TileKey, Long>> checkingInput, checkingGeometry, scanDependencies;
        private Map.Entry<NavigationGraphCache.TileKey, Long> nextDependency;
        private ShapeScan scan;
        private int segment = 1;
        private boolean done, inputReady, provisionalClear, samplesReserved;
        private Verdict verdict = Verdict.UNKNOWN;
        private long evidenceRevision = Long.MIN_VALUE;

        private JumpCursor(Mob mob, TraversalEdge edge, MovementProfile profile, DropJump.Plan plan) {
            this.mob = mob; this.edge = edge; this.profile = profile; this.plan = plan;
            envelope = new MovementProfile(profile.width() + 2 * JUMP_POSITION_TOLERANCE, profile.height(),
                    profile.stepHeight(), profile.canOpenDoors(), profile.canPassDoors(), profile.allowDrops(), profile.collisionContext());
            if (plan == null || edge.action() != TraversalEdge.Action.DROP || edge.controlPoints().size() < 2
                    || plan.samples().size() < 2 || !finite(plan.origin()) || !finite(plan.departure()) || !finite(plan.landing())
                    || !finite(plan.samples().get(0)) || !finite(plan.samples().get(plan.samples().size() - 1))
                    || plan.origin().distanceToSqr(plan.samples().get(0)) > EPSILON * EPSILON
                    || plan.departure().distanceToSqr(edge.controlPoints().get(1)) > EPSILON * EPSILON
                    || plan.landing().distanceToSqr(edge.to().feet()) > EPSILON * EPSILON
                    || Math.abs(plan.samples().get(plan.samples().size() - 1).y - plan.landing().y) > EPSILON
                    || plan.samples().get(plan.samples().size() - 1).distanceToSqr(plan.landing())
                            > (DROP_DRIFT + EPSILON) * (DROP_DRIFT + EPSILON))
                finish(Verdict.BLOCKED);
        }
        private void finish(Verdict value) { verdict = value; done = true; }
        private void restartEvidenceCheck() {
            evidenceRevision = cache.revision(); inputReady = false;
            checkingInput = edge.dependencies().entrySet().iterator();
            checkingGeometry = dependencies.entrySet().iterator();
        }
        private void verifyEvidenceBatch() {
            if (evidenceRevision != cache.revision()) restartEvidenceCheck();
            int checked = 0;
            while (checked++ < BLOCK_BATCH) {
                Iterator<Map.Entry<NavigationGraphCache.TileKey, Long>> source = checkingInput.hasNext() ? checkingInput : checkingGeometry;
                if (!source.hasNext()) {
                    inputReady = true;
                    if (provisionalClear) finish(Verdict.CLEAR);
                    return;
                }
                var dependency = source.next();
                if (!cache.valid(dependency.getKey(), dependency.getValue())) { finish(Verdict.STALE); return; }
            }
        }
        @Override public void close() {
            if (scan != null) { scan.close(); scan = null; }
            memory.close(); dependencies.clear();
            checkingInput = null; checkingGeometry = null; scanDependencies = null; nextDependency = null;
        }
    }

    public boolean recheckJumpValidationEvidence(JumpCursor cursor) {
        if (!cursor.done || cursor.verdict != Verdict.CLEAR || cursor.evidenceRevision == cache.revision()) return false;
        cursor.done = false; cursor.verdict = Verdict.UNKNOWN; cursor.restartEvidenceCheck(); return true;
    }

    public void releaseJumpValidationGeometry(JumpCursor cursor) {
        if (!cursor.done) throw new IllegalStateException("Unfinished jump evidence");
        if (cursor.scan != null) { cursor.scan.close(); cursor.scan = null; }
        if (cursor.verdict != Verdict.CLEAR) cursor.close();
    }

    public ValidationBatch advanceValidation(ValidationCursor cursor,int workUnits,long deadlineNanos) {
        int used=0;
        while (!cursor.done && used<workUnits && System.nanoTime()<deadlineNanos) {
            used++;
            recordScanWork(ScanPhase.VALIDATION);
            if (!context.owns(cursor.mob) || !sameDeparture(cursor)) {
                cursor.verdict=Verdict.UNKNOWN; cursor.done=true; break;
            }
            if (!cursor.inputReady || cursor.provisionalVerdict!=null || cursor.evidenceRevision!=cache.revision()) {
                cursor.verifyEvidenceBatch();
                continue;
            }
            if (!cursor.scan.done) {
                cursor.scan.advance();
                if (cursor.scan.waiting) return new ValidationBatch(Verdict.WAITING_CHUNK,ScanStatus.WAITING_CHUNK,used);
                if (cursor.scan.limited) return new ValidationBatch(Verdict.UNKNOWN,ScanStatus.RESOURCE_LIMITED,used);
                continue;
            }
            if (cursor.standingTarget!=null) {
                boolean supported = isStanding(cursor.mob,cursor.standingTarget,cursor.profile,cursor.tolerance)
                        && standing(cursor.mob.position(),cursor.profile,cursor.scan);
                if (!supported || cursor.edge == null) {
                    cursor.finish(supported ? Verdict.CLEAR : Verdict.BLOCKED);
                    continue;
                }
                // A through step must independently pass the sweep below as well.
            }
            if (cursor.edge.action()!=TraversalEdge.Action.DROP) {
                if (cursor.mob.position().distanceToSqr(cursor.edge.to().feet())<=EPSILON*EPSILON) {
                    cursor.finish(standing(cursor.mob.position(),cursor.profile,cursor.scan)?Verdict.CLEAR:Verdict.BLOCKED);
                    continue;
                }
                TraversalEdge checked=localEdge(cursor.mob,node(cursor.mob.position()),cursor.edge.to().feet(),
                        cursor.profile,cursor.scan,cursor.edge.action()==TraversalEdge.Action.STEP);
                // A push may invalidate this particular approach without changing the map.
                // Only a failed standing test at the planned destination contradicts the
                // saved endpoint. Use the same fresh scan at the same projected height.
                if (checked == null && PassagePolicy.levelApproach(cursor.edge)
                        && Math.abs(cursor.actual.y - cursor.edge.to().feet().y) <= EPSILON)
                    cursor.blockedDestination = !standing(cursor.edge.to().feet(), cursor.profile, cursor.scan);
                cursor.finish(checked==null?Verdict.BLOCKED:
                        checked.action()==TraversalEdge.Action.NATIVE_INTERACTION?Verdict.NATIVE_INTERACTION:Verdict.CLEAR);
                continue;
            }
            if (cursor.drop==null) {
                Vec3 departure=cursor.edge.controlPoints().get(1);
                if (!clearSweep(cursor.mob.position(),departure,cursor.profile,cursor.scan)
                        || supported(departure,cursor.profile,cursor.scan.boxes)) {
                    cursor.verdict=Verdict.BLOCKED; cursor.done=true; continue;
                }
                cursor.drop=new DropCursor(cursor.mob,cursor.edge.from(),departure,cursor.profile,cursor.scan.dependencies);
                continue;
            }
            TraversalEdge checked=cursor.drop.advance();
            if (cursor.drop.scan!=null && cursor.drop.scan.waiting)
                return new ValidationBatch(Verdict.WAITING_CHUNK,ScanStatus.WAITING_CHUNK,used);
            if (cursor.drop.limited || cursor.drop.scan!=null && cursor.drop.scan.limited)
                return new ValidationBatch(Verdict.UNKNOWN,ScanStatus.RESOURCE_LIMITED,used);
            if (cursor.drop.done) {
                cursor.finish(checked!=null && checked.to().feet().distanceToSqr(cursor.edge.to().feet())<EPSILON*EPSILON
                        ? Verdict.CLEAR : Verdict.BLOCKED);
            }
        }
        return new ValidationBatch(cursor.verdict,cursor.done?ScanStatus.COMPLETE:ScanStatus.PENDING,used);
    }

    public final class ValidationCursor implements AutoCloseable {
        private final Mob mob;
        private final TraversalEdge edge;
        private final SurfaceNode standingTarget;
        private final double tolerance;
        private final MovementProfile profile;
        private final Vec3 actual;
        private final ShapeScan scan;
        private DropCursor drop;
        private boolean done;
        private Verdict verdict=Verdict.UNKNOWN;
        private Verdict provisionalVerdict;
        private Iterator<Map.Entry<NavigationGraphCache.TileKey,Long>> checkingInput,checkingLocal,checkingDrop;
        private boolean inputReady, standingChecked, blockedDestination;
        private long evidenceRevision=Long.MIN_VALUE;

        boolean blockedDestination() { return done && verdict == Verdict.BLOCKED && blockedDestination; }
        @Override public void close() {
            scan.close(); if (drop!=null) drop.close(); checkingInput=null;checkingLocal=null;checkingDrop=null;
        }
        // Package-private diagnostic used by the real multi-frame arrival regression.
        boolean verifyingEvidence() { return provisionalVerdict!=null && !done; }
        private void finish(Verdict result) {
            if (result==Verdict.CLEAR || result==Verdict.NATIVE_INTERACTION) {
                provisionalVerdict=result; restartEvidenceCheck();
            } else { verdict=result; done=true; }
        }
        private void restartEvidenceCheck() {
            evidenceRevision=cache.revision();
            inputReady=false;
            standingChecked=false;
            checkingInput=edge==null?java.util.Collections.emptyIterator():edge.dependencies().entrySet().iterator();
            checkingLocal=scan.dependencies.entrySet().iterator();
            checkingDrop=drop==null?java.util.Collections.emptyIterator():drop.dependencies.entrySet().iterator();
        }
        private void verifyEvidenceBatch() {
            if (evidenceRevision!=cache.revision()) restartEvidenceCheck();
            int checked=0;
            while (checked<BLOCK_BATCH) {
                if (!inputReady) {
                    if (standingTarget != null && !standingChecked) {
                        checked++;
                        if (!cache.valid(standingTarget.tile(),standingTarget.version())) {
                            verdict=Verdict.STALE;done=true;return;
                        }
                        standingChecked = true;
                        continue;
                    }
                    if (checkingInput.hasNext()) {
                        var input=checkingInput.next();checked++;
                        if (!cache.valid(input.getKey(),input.getValue())) {
                            verdict=Verdict.STALE;done=true;return;
                        }
                        continue;
                    } else inputReady=true;
                }
                if (provisionalVerdict==null) return;
                if (checked>=BLOCK_BATCH) return;
                var next=checkingLocal.hasNext()?checkingLocal:checkingDrop;
                if (!next.hasNext()) {
                    verdict=provisionalVerdict;done=true;return;
                }
                var dependency=next.next();checked++;
                if (!cache.valid(dependency.getKey(),dependency.getValue())) {
                    verdict=Verdict.UNKNOWN;done=true;return;
                }
            }
        }
        private ValidationCursor(Mob mob,TraversalEdge edge,MovementProfile profile,double tolerance) {
            this.mob=mob; this.edge=edge; this.profile=profile; actual=mob.position();
            standingTarget = tolerance > 0 ? edge.from() : null;
            this.tolerance = tolerance;
            Vec3 end=edge.action()==TraversalEdge.Action.DROP ? edge.controlPoints().get(1) : edge.to().feet();
            AABB bounds = edge.action() == TraversalEdge.Action.DROP
                    ? bodyAt(profile,actual).minmax(bodyAt(profile,end)).expandTowards(0,1.25,0).inflate(0.25)
                    : movementBounds(profile, actual, end, MOVEMENT_DRIFT);
            scan=new ShapeScan(mob,bounds,actual.y);
            if (actual.distanceToSqr(end)>9 || !mob.onGround()) { done=true; verdict=Verdict.UNKNOWN; }
        }
        private ValidationCursor(Mob mob,SurfaceNode target,MovementProfile profile,double tolerance) {
            this.mob=mob; edge=null; standingTarget=target; this.profile=profile;
            this.tolerance=tolerance; actual=mob.position();
            scan=new ShapeScan(mob,bodyAt(profile,actual).inflate(0.25),actual.y);
            if (!isStanding(mob,target,profile,tolerance)) { done=true; verdict=Verdict.BLOCKED; }
        }
    }

    /**
     * Local execution checks from the live body to a fixed endpoint. Only
     * the departure can drift. A change of support height restarts the proof
     * in advanceValidation. A jump lifts the departure, never the higher end
     * by a second jump. ShapeScan still reads its full one-block border.
     */
    static AABB movementBounds(MovementProfile profile, Vec3 from, Vec3 end, double drift) {
        AABB start = bodyAt(profile, from);
        if (drift > 0) start = start.inflate(drift + EPSILON, 0, drift + EPSILON);
        if (end.y > from.y) start = start.expandTowards(0, 1.25, 0);
        return start.minmax(bodyAt(profile, end));
    }

    /** Arrival proves one actual standing body, unlike a movement proof's complete swept edge. */
    public boolean arrivalSnapshotApplies(ValidationCursor cursor) {
        return cursor.standingTarget==null || isStanding(cursor.mob,cursor.standingTarget,cursor.profile,cursor.tolerance)
                && sameDeparture(cursor);
    }

    /** A waiting body can be pushed farther than a narrow exit permits. */
    boolean canResume(ValidationCursor cursor) {
        if (cursor.edge != null && cursor.edge.action() == TraversalEdge.Action.PRECISE_MOVE)
            return cursor.mob.onGround() && cursor.mob.position().distanceToSqr(cursor.actual) <= EPSILON * EPSILON;
        return sameDeparture(cursor);
    }

    boolean sameDeparture(ValidationCursor cursor) {
        if (!cursor.mob.onGround()) return false;
        if (cursor.edge == null || cursor.edge.action() == TraversalEdge.Action.DROP)
            return Math.abs(cursor.mob.getY() - cursor.actual.y) <= EPSILON
                    && cursor.mob.position().distanceToSqr(cursor.actual) <= .04;
        // A live walk permits horizontal drift only. Keeping the height exact
        // avoids reading a second layer below every integer-height floor.
        return cursor.mob.getY() == cursor.actual.y
                && cursor.mob.position().distanceToSqr(cursor.actual) <= MOVEMENT_DRIFT * MOVEMENT_DRIFT;
    }

    /** Reuse never synchronously walks a deep shaft's dependency map. */
    public boolean recheckValidationEvidence(ValidationCursor cursor) {
        if (!cursor.done || cursor.verdict!=Verdict.CLEAR && cursor.verdict!=Verdict.NATIVE_INTERACTION
                || cursor.evidenceRevision==cache.revision()) return false;
        cursor.done=false;cursor.verdict=Verdict.UNKNOWN;cursor.restartEvidenceCheck();return true;
    }

    /** Completed positive evidence keeps only its already charged dependency entries. */
    public void releaseValidationGeometry(ValidationCursor cursor) {
        if (!cursor.done) throw new IllegalStateException("Unfinished validation geometry");
        if (cursor.verdict==Verdict.CLEAR || cursor.verdict==Verdict.NATIVE_INTERACTION) {
            cursor.scan.releaseGeometry();
            if (cursor.drop!=null && cursor.drop.scan!=null) {
                cursor.drop.scan.close();cursor.drop.scan=null;
            }
        } else cursor.close();
    }

    public boolean versionsMatch(TraversalEdge edge) {
        for (var dependency : edge.dependencies().entrySet())
            if (cache.version(dependency.getKey())!=dependency.getValue()) return false;
        return true;
    }

    public LocateCursor beginLocate(Mob mob,Vec3 approximate,MovementProfile profile) {
        return new LocateCursor(mob,approximate,profile);
    }

    public ProbeCursor beginProbe(Mob mob,TraversalEdge edge,MovementProfile profile) {
        return new ProbeCursor(mob,edge,profile);
    }
    public ProbeCursor beginProbe(Mob mob,ShapeEvidence evidence) { return new ProbeCursor(mob,evidence); }
    @Nullable public ShapeEvidence validationEvidence(ValidationCursor cursor) {
        if (!cursor.done || !cursor.scan.done || cursor.verdict==Verdict.UNKNOWN
                || cursor.verdict==Verdict.WAITING_CHUNK) return null;
        return new ShapeEvidence(cursor.scan.area,cursor.scan.feetY,cursor.scan.fingerprint);
    }
    public ProbeBatch advanceProbe(ProbeCursor cursor,int workUnits,long deadlineNanos) {
        int used=0;
        while (!cursor.scan.done && used<workUnits && System.nanoTime()<deadlineNanos) {
            used++; recordScanWork(ScanPhase.PROBE); cursor.scan.advance();
            if (cursor.scan.waiting) return new ProbeBatch(0,ScanStatus.WAITING_CHUNK,used);
            if (cursor.scan.limited) return new ProbeBatch(0,ScanStatus.RESOURCE_LIMITED,used);
        }
        return new ProbeBatch(cursor.scan.fingerprint,cursor.scan.done?ScanStatus.COMPLETE:ScanStatus.PENDING,used);
    }
    public final class ProbeCursor implements AutoCloseable {
        private final ShapeScan scan;
        @Override public void close() { scan.close(); }
        private ProbeCursor(Mob mob,ShapeEvidence evidence) {
            scan=new ShapeScan(mob,evidence.area(),evidence.feetY(),false);
        }
        private ProbeCursor(Mob mob,TraversalEdge edge,MovementProfile profile) {
            AABB bounds=bodyAt(profile,edge.from().feet()).minmax(bodyAt(profile,edge.to().feet()));
            for (Vec3 control : edge.controlPoints()) bounds=bounds.minmax(bodyAt(profile,control));
            if (edge.action()==TraversalEdge.Action.DROP) bounds=bounds.inflate(DROP_DRIFT,0,DROP_DRIFT);
            // A probe streams boxes into its digest. Deep shafts do not accumulate per-height geometry.
            scan=new ShapeScan(mob,bounds,edge.from().feet().y,false);
        }
    }

    public LocateBatch advanceLocate(LocateCursor cursor,int workUnits,long deadlineNanos) {
        int used=0;
        while (!cursor.done && used<workUnits && System.nanoTime()<deadlineNanos) {
            used++;
            recordScanWork(ScanPhase.LOCATE);
            if (!cursor.scan.done) {
                cursor.scan.advance();
                if (cursor.scan.waiting) return new LocateBatch(null,ScanStatus.WAITING_CHUNK,used);
                if (cursor.scan.limited) return new LocateBatch(null,ScanStatus.RESOURCE_LIMITED,used);
                continue;
            }
            if (cursor.index>=cursor.scan.boxes.size()) { cursor.done=true; continue; }
            AABB box=cursor.scan.boxes.get(cursor.index++);
            for (Vec3 point : List.of(cursor.approximate,new Vec3(Mth.floor(cursor.approximate.x)+0.5,
                    cursor.approximate.y,Mth.floor(cursor.approximate.z)+0.5))) {
                Vec3 feet=new Vec3(point.x,box.maxY,point.z);
                double distance=feet.distanceToSqr(cursor.approximate);
                if (Math.abs(feet.y-cursor.approximate.y)<=1.25 && distance<cursor.best
                        && standing(feet,cursor.profile,cursor.scan)) {
                    cursor.result=node(feet); cursor.best=distance;
                }
            }
        }
        return new LocateBatch(cursor.result,cursor.done?ScanStatus.COMPLETE:ScanStatus.PENDING,used);
    }

    public final class LocateCursor implements AutoCloseable {
        private final MovementProfile profile;
        private final Vec3 approximate;
        private final ShapeScan scan;
        private int index;
        private boolean done;
        private double best=Double.POSITIVE_INFINITY;
        private SurfaceNode result;
        @Override public void close() { scan.close(); }
        private LocateCursor(Mob mob,Vec3 approximate,MovementProfile profile) {
            this.profile=profile; this.approximate=approximate;
            if (!finite(approximate)) throw new IllegalArgumentException("Nonfinite feet");
            scan=new ShapeScan(mob,bodyAt(profile,approximate).inflate(0.51,1.25,0.51),approximate.y);
        }
    }

    public NeighborCursor beginNeighbours(Mob mob, SurfaceNode from, MovementProfile profile, long geometryVersion) {
        return new NeighborCursor(mob, from, profile, true);
    }

    /** A first pass may defer fractional exits; its result must never be cached as complete adjacency. */
    public NeighborCursor beginCoarseNeighbours(Mob mob, SurfaceNode from, MovementProfile profile, long geometryVersion) {
        return new NeighborCursor(mob, from, profile, false);
    }

    public ConnectionCursor beginConnection(Mob mob,SurfaceNode from,Vec3 destination,MovementProfile profile) {
        return new ConnectionCursor(mob,from,destination,profile,false);
    }

    /** Only intermediate planning steps can reuse this mob's versioned neighbour cells.
     * Final connections and live execution always sample the level directly. */
    ConnectionCursor beginSuggestedStep(Mob mob, SurfaceNode from, Vec3 destination, MovementProfile profile) {
        return new ConnectionCursor(mob, from, destination, profile, true);
    }
    public NeighborBatch advanceConnection(ConnectionCursor cursor,int workUnits,long deadlineNanos) {
        int used=0;
        while (!cursor.done && used<workUnits && System.nanoTime()<deadlineNanos) {
            used++;
            recordScanWork(ScanPhase.CONNECTION);
            if (!cursor.scan.done) {
                cursor.scan.advance();
                if (cursor.scan.waiting) return new NeighborBatch(List.of(),ScanStatus.WAITING_CHUNK,used);
                if (cursor.scan.limited) return new NeighborBatch(List.of(),ScanStatus.RESOURCE_LIMITED,used);
                continue;
            }
            TraversalEdge edge=localEdge(cursor.mob,cursor.from,cursor.destination,cursor.profile,cursor.scan);
            if (edge==null && cursor.from.feet().distanceToSqr(cursor.destination)<=EPSILON*EPSILON
                    && standing(cursor.destination,cursor.profile,cursor.scan))
                edge=new TraversalEdge(cursor.from,node(cursor.destination),TraversalEdge.Action.WALK,
                        List.of(cursor.from.feet(),cursor.destination),0,cursor.scan.dependencies);
            if (edge != null && !cursor.outputs.retain(edge))
                return new NeighborBatch(List.of(),ScanStatus.RESOURCE_LIMITED,used);
            cursor.done=true;
            return new NeighborBatch(edge==null?List.of():List.of(edge),ScanStatus.COMPLETE,used);
        }
        return new NeighborBatch(List.of(),cursor.done?ScanStatus.COMPLETE:ScanStatus.PENDING,used);
    }
    public final class ConnectionCursor implements AutoCloseable {
        private final Mob mob;
        private final SurfaceNode from;
        private final Vec3 destination;
        private final MovementProfile profile;
        private final ShapeScan scan;
        private final EdgeOutputs outputs = new EdgeOutputs();
        private boolean done;
        @Override public void close() { scan.close(); outputs.close(); }
        public boolean transferEdge(TraversalEdge edge, NavigationGraphCache.TransientLease destination) {
            return outputs.transfer(edge, destination);
        }
        private ConnectionCursor(Mob mob, SurfaceNode from, Vec3 destination, MovementProfile profile, boolean cacheCells) {
            this.mob=mob; this.from=from; this.destination=destination; this.profile=profile;
            if (!finite(destination)) throw new IllegalArgumentException("Nonfinite destination");
            done=from.feet().distanceToSqr(destination)>2.25;
            // Both positions are fixed during planning, even for a live goal
            // connection. Only execution needs a margin for displacement.
            scan=new ShapeScan(mob,movementBounds(profile,from.feet(),destination,0),
                    from.feet().y,true,cacheCells ? profile : null);
        }
    }

    public NeighborBatch advance(NeighborCursor cursor, int workUnits) {
        return advance(cursor, workUnits, Long.MAX_VALUE);
    }

    public NeighborBatch advance(NeighborCursor cursor, int workUnits, long deadlineNanos) {
        List<TraversalEdge> ready = new ArrayList<>();
        cursor.capacityLimited=false;
        if (cursor.limited) return new NeighborBatch(List.of(),ScanStatus.RESOURCE_LIMITED,0);
        int used = 0;
        while (used < workUnits && System.nanoTime() < deadlineNanos && !cursor.done) {
            used++;
            if (cursor.flat != null && !cursor.flat.failed) {
                FlatProof flat = cursor.flat;
                if (!flat.proved) {
                    recordScanWork(ScanPhase.FLAT_PROOF);
                    flat.advance();
                    if (flat.waiting) return new NeighborBatch(ready, ScanStatus.WAITING_CHUNK, used);
                    if (flat.limited) return new NeighborBatch(ready, ScanStatus.RESOURCE_LIMITED, used);
                    continue;
                }
                recordScanWork(ScanPhase.FLAT_EDGES);
                if (flat.outputIndex < DIRECTIONS.length) {
                    int[] direction = DIRECTIONS[flat.outputIndex];
                    Vec3 from = cursor.from.feet();
                    Vec3 to = new Vec3(Mth.floor(from.x)+direction[0]+0.5,Math.rint(from.y),
                            Mth.floor(from.z)+direction[1]+0.5);
                    TraversalEdge edge = new TraversalEdge(cursor.from,node(to),TraversalEdge.Action.WALK,
                            List.of(from,to),from.distanceTo(to),flat.dependencies);
                    if (!cursor.outputs.retain(edge)) return new NeighborBatch(ready,ScanStatus.RESOURCE_LIMITED,used);
                    ready.add(edge); flat.outputIndex++;
                } else cursor.done = true;
                continue;
            }
            if (!cursor.local.done) {
                recordScanWork(ScanPhase.LOCAL_SHAPE);
                cursor.local.advance();
                if (cursor.local.waiting) return new NeighborBatch(ready, ScanStatus.WAITING_CHUNK, used);
                if (cursor.local.limited) return new NeighborBatch(ready, ScanStatus.RESOURCE_LIMITED, used);
                continue;
            }
            if (!cursor.nativeGenerated) {
                recordScanWork(ScanPhase.NATIVE_CANDIDATES);
                if (cursor.local.partialHorizontal && (cursor.includeDetail || cursor.local.lateralObstacle)
                        && cursor.columns == null)
                    cursor.columns = new TraversalColumns(cursor.from.feet(), cursor.profile);
                int end=Math.min(cursor.local.boxes.size(),cursor.nativeBoxIndex+SHAPE_BATCH);
                while (cursor.nativeBoxIndex<end) {
                    AABB box=cursor.local.boxes.get(cursor.nativeBoxIndex);
                    Set<Vec3> additions=new LinkedHashSet<>();
                    boolean support = box.maxY >= cursor.from.feet().y - 1 - EPSILON
                            && box.maxY <= cursor.from.feet().y + cursor.profile.stepHeight() + EPSILON;
                    if (support) {
                        for (int[] direction : DIRECTIONS) {
                            Vec3 feet=new Vec3(Mth.floor(cursor.from.feet().x)+direction[0]+0.5,box.maxY,
                                    Mth.floor(cursor.from.feet().z)+direction[1]+0.5);
                            if (overlapsHorizontal(bodyAt(cursor.profile,feet),box)
                                    && !cursor.nativeCandidates.contains(feet)) additions.add(feet);
                        }
                        if (!nativePoint(cursor.from.feet())) {
                            // On a stair's lower half, the centre at the current feet Y can
                            // be inside the riser. Include the same cell's higher support.
                            Vec3 centre=new Vec3(Mth.floor(cursor.from.feet().x)+0.5,box.maxY,
                                    Mth.floor(cursor.from.feet().z)+0.5);
                            if (overlapsHorizontal(bodyAt(cursor.profile,centre),box)
                                    && !cursor.nativeCandidates.contains(centre)) additions.add(centre);
                        }
                    }
                    if (cursor.nativeCandidates.size()+additions.size()>MAX_CANDIDATES) {
                        cursor.limited=true; return new NeighborBatch(ready,ScanStatus.RESOURCE_LIMITED,used);
                    }
                    if (!cursor.retainSamples(box, support, additions.size()))
                        return new NeighborBatch(ready,ScanStatus.RESOURCE_LIMITED,used);
                    cursor.nativeCandidates.addAll(additions); cursor.nativeBoxIndex++;
                }
                if (cursor.nativeBoxIndex>=cursor.local.boxes.size()) {
                    Vec3 centre=new Vec3(Mth.floor(cursor.from.feet().x)+0.5,cursor.from.feet().y,
                            Mth.floor(cursor.from.feet().z)+0.5);
                    if (!nativePoint(cursor.from.feet()) && !cursor.nativeCandidates.contains(centre)) {
                        if (cursor.nativeCandidates.size()>=MAX_CANDIDATES) {
                            cursor.limited=true; return new NeighborBatch(ready,ScanStatus.RESOURCE_LIMITED,used);
                        }
                        if (!cursor.reserve(1)) return new NeighborBatch(ready,ScanStatus.RESOURCE_LIMITED,used);
                        cursor.nativeCandidates.add(centre);
                    }
                    if (!cursor.reserve(cursor.nativeCandidates.size()))
                        return new NeighborBatch(ready,ScanStatus.RESOURCE_LIMITED,used);
                    cursor.nativePending.addAll(cursor.nativeCandidates); cursor.nativeGenerated=true;
                }
                continue;
            }
            if (cursor.nativeIndex<cursor.nativePending.size()) {
                recordScanWork(ScanPhase.NATIVE_EDGES);
                if (cursor.columns != null) {
                    int limit = Math.min(cursor.nativePending.size(), cursor.nativeIndex+SHAPE_BATCH);
                    while (cursor.nativeIndex<limit && cursor.columns.blocked(cursor.nativePending.get(cursor.nativeIndex)))
                        cursor.nativeIndex++;
                    if (cursor.nativeIndex==limit) continue;
                }
                Vec3 feet=cursor.nativePending.get(cursor.nativeIndex);
                TraversalEdge edge=localEdge(cursor.mob,cursor.from,feet,cursor.profile,cursor.local);
                if (edge!=null) {
                    if (!cursor.outputs.retain(edge)) return new NeighborBatch(ready,ScanStatus.RESOURCE_LIMITED,used);
                    ready.add(edge);
                    cursor.recordNativeExit(feet);
                }
                cursor.nativeIndex++;
                continue;
            }
            if (!cursor.generated) {
                recordScanWork(ScanPhase.FINE_CANDIDATES);
                if (cursor.columns == null && cursor.local.partialHorizontal && !cursor.canSimplifyStairs()) {
                    cursor.exhaustive=false;
                    cursor.done=true;
                    continue;
                }
                generateCandidateBatch(cursor);
                if (cursor.limited || cursor.capacityLimited) return new NeighborBatch(ready, ScanStatus.RESOURCE_LIMITED, used);
                continue;
            }
            if (cursor.candidateIndex < cursor.candidates.size()) {
                recordScanWork(ScanPhase.FINE_EDGES);
                Vec3 feet = cursor.candidates.get(cursor.candidateIndex);
                TraversalEdge edge = localEdge(cursor.mob, cursor.from, feet, cursor.profile, cursor.local);
                if (edge != null) {
                    if (!cursor.outputs.retain(edge)) return new NeighborBatch(ready,ScanStatus.RESOURCE_LIMITED,used);
                    ready.add(edge);
                }
                cursor.candidateIndex++;
                continue;
            }
            if (cursor.drop != null) {
                recordScanWork(ScanPhase.DROP);
                TraversalEdge edge = cursor.drop.advance();
                if (cursor.drop.scan != null && cursor.drop.scan.waiting)
                    return new NeighborBatch(ready, ScanStatus.WAITING_CHUNK, used);
                if (cursor.drop.limited || cursor.drop.scan != null && cursor.drop.scan.limited)
                    return new NeighborBatch(ready, ScanStatus.RESOURCE_LIMITED, used);
                if (edge != null) {
                    // A completed drop retains its final scan until this output can be handed off.
                    if (!cursor.outputs.retain(edge)) return new NeighborBatch(ready,ScanStatus.RESOURCE_LIMITED,used);
                    ready.add(edge);
                }
                if (cursor.drop.done) { cursor.drop.close(); cursor.drop = null; }
                continue;
            }
            if (cursor.dropIndex < cursor.departures.size()) {
                recordScanWork(ScanPhase.DROP);
                cursor.drop = new DropCursor(cursor.mob, cursor.from, cursor.departures.get(cursor.dropIndex++),
                        cursor.profile, cursor.local.dependencies,true);
                continue;
            }
            recordScanWork(ScanPhase.NEIGHBOR_COMPLETION);
            cursor.done = true;
        }
        return new NeighborBatch(ready, cursor.done ? ScanStatus.COMPLETE : ScanStatus.PENDING, used);
    }

    public final class NeighborCursor implements AutoCloseable {
        private final Mob mob;
        private final SurfaceNode from;
        private final MovementProfile profile;
        private final ShapeScan local;
        private final FlatProof flat;
        private final boolean includeDetail;
        private boolean exhaustive=true;
        private final List<Vec3> candidates = new ArrayList<>();
        private final Set<Vec3> nativeCandidates=new LinkedHashSet<>();
        private final List<Vec3> nativePending=new ArrayList<>();
        private final Set<Vec3> candidateSet = new LinkedHashSet<>();
        private final List<Vec3> departures = new ArrayList<>();
        private int candidateIndex, dropIndex, directionIndex,nativeBoxIndex,nativeIndex,currentHeightNativeExits;
        private boolean generated, limited, done,nativeGenerated,centredExit,simplifiedStairsCounted;
        private DropCursor drop;
        private CandidateColumn column;
        private TraversalColumns columns;
        private final NavigationGraphCache.TransientLease lease=cache.transientLease();
        private final EdgeOutputs outputs = new EdgeOutputs();
        private boolean capacityLimited;
        public boolean exhaustive() { return exhaustive; }
        @Override public void close() {
            local.close(); if (flat!=null) flat.close(); if (drop!=null) drop.close(); lease.close(); outputs.close();
            candidates.clear(); nativeCandidates.clear(); nativePending.clear(); candidateSet.clear(); departures.clear();
            column=null; columns=null;
        }
        private boolean reserve(int entries) {
            if (lease.reserve(entries)) return true; capacityLimited=true; return false;
        }
        private boolean retainSamples(AABB box, boolean support, int centres) {
            if (columns == null) return reserve(centres);
            double y = from.feet().y;
            boolean side = box.maxY >= y - EPSILON && box.minY < y + profile.height() + EPSILON
                    && (!wholeAxis(box.minX, box.maxX) || !wholeAxis(box.minZ, box.maxZ));
            // Charge every extra reference atomically. A suspended batch can retry the same box.
            if (!reserve(centres + (support ? 1 : 0) + (side ? 1 : 0))) return false;
            if (!local.doors.contains(box)) columns.index(box);
            if (side) columns.sides.add(box);
            if (support) columns.supports.add(box);
            return true;
        }
        private void recordNativeExit(Vec3 feet) {
            if (Math.abs(feet.y-from.feet().y)>EPSILON) return;
            int dx=Mth.floor(feet.x)-Mth.floor(from.feet().x);
            int dz=Mth.floor(feet.z)-Mth.floor(from.feet().z);
            if (dx==0 && dz==0) { centredExit=true; return; }
            for (int i=0;i<DIRECTIONS.length;i++)
                if (dx==DIRECTIONS[i][0] && dz==DIRECTIONS[i][1]) {
                    currentHeightNativeExits|=1<<i; return;
                }
        }
        private boolean canSimplifyStairs() {
            return local.partialHorizontal && local.onlyCoplanarStairPartials && !local.shapeAboveFeet
                    && local.hazards.isEmpty() && currentHeightNativeExits==(1<<DIRECTIONS.length)-1
                    && (nativePoint(from.feet()) || centredExit);
        }
        public boolean transferEdge(TraversalEdge edge, NavigationGraphCache.TransientLease destination) {
            return outputs.transfer(edge, destination);
        }
        private NeighborCursor(Mob mob, SurfaceNode from, MovementProfile profile, boolean includeDetail) {
            this.mob = mob;
            this.from = from;
            this.profile = profile;
            this.includeDetail = includeDetail;
            double radius = 1.5 + profile.width() / 2;
            Vec3 p = from.feet();
            local = new ShapeScan(mob, new AABB(p.x-radius, p.y-1.01, p.z-radius,
                    p.x+radius, p.y+profile.height()+Math.max(1.25,profile.stepHeight()), p.z+radius),p.y,true,profile);
            flat = nativePoint(p) && Math.abs(p.y-Math.rint(p.y))<EPSILON && profile.width()<=1
                    && profile.height()<=3 && profile.stepHeight()<=1.25 ? new FlatProof(from,profile,local) : null;
        }
    }

    /** Proves ordinary open full-cube floor using the complete original scan's read halo. */
    private final class FlatProof implements AutoCloseable {
        private final SurfaceNode from;
        private final MovementProfile profile;
        private final ShapeScan bounds;
        private final int floorY,clearThroughY;
        private final Map<NavigationGraphCache.TileKey,Long> dependencies = new HashMap<>();
        private final NavigationGraphCache.TransientLease lease = cache.transientLease();
        private final BlockPos.MutableBlockPos position = new BlockPos.MutableBlockPos();
        private final NavigationGraphCache.CellReader states;
        private int x,y,z,outputIndex;
        private boolean failed,proved,waiting,limited;

        FlatProof(SurfaceNode from,MovementProfile profile,ShapeScan bounds) {
            this.from=from; this.profile=profile; this.bounds=bounds;
            states = cache.new CellReader(profile, FLAT_PROOF_STATE, position);
            floorY=(int)Math.rint(from.feet().y)-1;
            clearThroughY=Math.max(Mth.ceil(from.feet().y+profile.height()),
                    Mth.ceil(from.feet().y+profile.stepHeight()));
            x=bounds.minX; y=bounds.minY; z=bounds.minZ;
            // All eight outputs and the straight sweeps stay inside this rectangle.
            AABB swept=bodyAt(profile,from.feet()).inflate(1,0,1);
            failed=floorY<context.level().getMinBuildHeight() || !inside(swept);
        }
        void advance() {
            waiting=false; limited=false;
            int reads=0,cells=0;
            ReadSlice readSlice=new ReadSlice();
            while (!failed && !proved && reads<BLOCK_BATCH && cells<CACHED_CELL_BATCH) {
                if (y>bounds.maxY) {
                    // A multi-slice proof cannot publish mixed revisions after a block event.
                    if (!cache.valid(dependencies) || !cache.valid(from.tile(),from.version())) {
                        fail(); return;
                    }
                    proved=true; fastNeighborScans++; return;
                }
                BlockPos pos=position.set(x,y,z);
                if (!readSlice.loaded(pos)) { waiting=true; return; }
                long version=readSlice.version(pos);
                NavigationGraphCache.TileKey tile=readSlice.tile;
                if (version<0) { limited=true; return; }
                if (!dependencies.containsKey(tile)) {
                    if (!lease.reserve(1)) { limited=true; return; }
                    dependencies.put(tile,version);
                }
                BlockState state=(BlockState)states.read(tile);
                boolean cachedState=state!=null;
                if (state==null) {
                    pos = pos.immutable();
                    blockReads++;
                    state=context.level().getBlockState(pos); reads++;
                } else flatStateCacheHits++;
                cells++;
                boolean air=plainAir(state);
                OrdinaryBlockClassifier.BehaviorKind kind=air ? OrdinaryBlockClassifier.BehaviorKind.UNSUPPORTED
                        : readSlice.ordinarySolidKind(state,pos);
                boolean solid=kind!=OrdinaryBlockClassifier.BehaviorKind.UNSUPPORTED;
                if (kind==OrdinaryBlockClassifier.BehaviorKind.YUUSHYA_STATE_SHAPE) yuushyaFlatProofCells++;
                if (!cachedState && (solid || air))
                    cache.putGeometryCell(profile,FLAT_PROOF_STATE,pos,tile,state);
                // Only behavior-proven full cubes qualify as floor support. Unknown
                // shapes/path hooks fall back, and reloadable tags are rechecked even
                // for cached states and the three ordinary air states.
                if ((!solid && !air) || air && OrdinaryBlockClassifier.hasSpecialPathTags(state)
                        || !state.getFluidState().isEmpty()
                        || y==floorY && !solid || y>floorY && y<=clearThroughY && !air) {
                    fail(); return;
                }
                if (++x>bounds.maxX) { x=bounds.minX; if (++z>bounds.maxZ) { z=bounds.minZ; y++; } }
            }
        }
        private boolean plainAir(BlockState state) {
            return state.getBlock().getClass()==net.minecraft.world.level.block.AirBlock.class
                    && (state==Blocks.AIR.defaultBlockState() || state==Blocks.CAVE_AIR.defaultBlockState()
                            || state==Blocks.VOID_AIR.defaultBlockState());
        }
        private void fail() { failed=true; close(); }
        @Override public void close() { lease.close(); dependencies.clear(); }
    }

    /** Output memory stays charged while crossing the geometry/search boundary. */
    private final class EdgeOutputs implements AutoCloseable {
        private final NavigationGraphCache.TransientLease lease = cache.transientLease();
        private final Map<TraversalEdge, Integer> allocations = new java.util.IdentityHashMap<>();
        boolean retain(TraversalEdge edge) {
            int entries = NavigationGraphCache.edgeTransientEntries(edge);
            if (!lease.reserve(entries)) return false;
            allocations.put(edge, entries); return true;
        }
        boolean transfer(TraversalEdge edge, NavigationGraphCache.TransientLease destination) {
            Integer entries = allocations.get(edge);
            if (entries == null || !lease.transferTo(destination, entries)) return false;
            allocations.remove(edge); return true;
        }
        @Override public void close() { allocations.clear(); lease.close(); }
    }

    /** Local acquisition is deliberately bounded; finding a remote floor belongs to the drop cursor. */
    @Nullable
    public SurfaceNode locate(Mob mob, Vec3 approximate, MovementProfile profile) {
        if (!finite(approximate)) return null;
        AABB region = bodyAt(profile, approximate).inflate(0.51, 1.25, 0.51);
        ShapeScan scan = immediateScan(mob, region, approximate.y);
        if (scan == null) return null;
        try {
        SurfaceNode nearest = null;
        double best = Double.POSITIVE_INFINITY;
        List<Vec3> points = List.of(approximate, new Vec3(Mth.floor(approximate.x)+0.5,
                approximate.y, Mth.floor(approximate.z)+0.5));
        for (AABB box : scan.boxes) for (Vec3 point : points) {
            Vec3 feet = new Vec3(point.x, box.maxY, point.z);
            double distance = feet.distanceToSqr(approximate);
            if (Math.abs(feet.y-approximate.y) <= 1.25 && distance < best && standing(feet, profile, scan)) {
                nearest = node(feet);
                best = distance;
            }
        }
        return nearest;
        } finally { scan.close(); }
    }

    /** Cheap arrival prefilter only. Complete an arrival with beginStanding's budgeted shape proof. */
    public boolean isStanding(Mob mob, SurfaceNode node, MovementProfile profile, double tolerance) {
        return mob.onGround() && Math.abs(mob.getY()-node.feet().y)<=EPSILON
                && mob.position().distanceToSqr(node.feet())<=tolerance*tolerance
                && inside(bodyAt(profile,mob.position()));
    }

    /** Synchronous compatibility diagnostic. Production uses beginValidation/advanceValidation;
     * this helper can walk the full input dependency map and must not run in entity execution. */
    public Verdict validateExecution(Mob mob, TraversalEdge edge, MovementProfile profile) {
        if (!context.owns(mob) || !finite(mob.position())) return Verdict.BLOCKED;
        for (var dependency : edge.dependencies().entrySet())
            if (cache.version(dependency.getKey()) != dependency.getValue()) return Verdict.UNKNOWN;
        Vec3 actual = mob.position();
        if (edge.action() == TraversalEdge.Action.DROP) {
            Vec3 end = mob.onGround() ? edge.controlPoints().get(1)
                    : new Vec3(actual.x, Math.max(edge.to().feet().y, actual.y-1), actual.z);
            if (actual.distanceToSqr(end) > 9) return Verdict.UNKNOWN;
            AABB area = bodyAt(profile, actual).minmax(bodyAt(profile, end));
            if (!inside(area)) return Verdict.BLOCKED;
            if (!loaded(area.inflate(1))) return Verdict.WAITING_CHUNK;
            ShapeScan scan = immediateScan(mob, area, actual.y);
            if (scan == null) return Verdict.UNKNOWN;
            try { return clearSweep(actual, end, profile, scan) ? Verdict.CLEAR : Verdict.BLOCKED; }
            finally { scan.close(); }
        }
        if (!mob.onGround() && edge.action() == TraversalEdge.Action.STEP) return Verdict.UNKNOWN;
        if (actual.distanceToSqr(edge.to().feet()) > 9) return Verdict.UNKNOWN;
        AABB area = bodyAt(profile, actual).minmax(bodyAt(profile, edge.to().feet()))
                .expandTowards(0, 1.25, 0);
        if (!loaded(area.inflate(1))) return Verdict.WAITING_CHUNK;
        ShapeScan scan = immediateScan(mob, area, actual.y);
        if (scan == null) return Verdict.UNKNOWN;
        try {
            TraversalEdge checked=localEdge(mob,node(actual),edge.to().feet(),profile,scan,
                    edge.action()==TraversalEdge.Action.STEP);
            return checked==null?Verdict.BLOCKED:
                    checked.action()==TraversalEdge.Action.NATIVE_INTERACTION?Verdict.NATIVE_INTERACTION:Verdict.CLEAR;
        } finally { scan.close(); }
    }

    /** Controller must cease extra lateral acceleration when relying on this residual-drag bound. */
    public boolean validateDropDrift(Mob mob, TraversalEdge edge, MovementProfile profile) {
        if (edge.action() != TraversalEdge.Action.DROP || edge.controlPoints().size() < 3) return false;
        Vec3 velocity = mob.getDeltaMovement();
        Vec3 departure = edge.controlPoints().get(1);
        if (mob.onGround()) return TraversalMath.residualDrift(velocity.x)<=DROP_DRIFT+EPSILON
                && TraversalMath.residualDrift(velocity.z)<=DROP_DRIFT+EPSILON;
        // Signed residual motion may move an off-centre departure INTO the proven envelope.
        // Checking |offset| + |drift| would incorrectly reject that common edge departure.
        double endX=mob.getX()+velocity.x/(1.0-0.91),endZ=mob.getZ()+velocity.z/(1.0-0.91);
        return Math.min(mob.getX(),endX)>=departure.x-DROP_DRIFT-EPSILON
                && Math.max(mob.getX(),endX)<=departure.x+DROP_DRIFT+EPSILON
                && Math.min(mob.getZ(),endZ)>=departure.z-DROP_DRIFT-EPSILON
                && Math.max(mob.getZ(),endZ)<=departure.z+DROP_DRIFT+EPSILON;
    }

    /** Coordinate extraction, support enumeration, and columns each retain their own cursor. */
    private void generateCandidateBatch(NeighborCursor cursor) {
        Vec3 origin = cursor.from.feet();
        double half = cursor.profile.width()/2;
        // Whole-cell horizontal shapes need only the centres already tested above,
        // including the current cell when acquisition began off-centre. Carrying an
        // arbitrary acquisition/stair offset into every adjacent empty cell creates
        // parallel copies of the same open floor and repeats the column scans for
        // each copy. Exact sweeps and support checks still prove every connection
        // from the actual off-centre origin to its centred destination.
        // A stair support touching the soles is not itself a body obstruction.
        // However, its partial top can require an off-centre route around a gap.
        // Omit fractional candidates only after every adjacent centre (and the
        // current centre for an off-centre origin) already has a proven connection.
        // Keep all original shapes for those support/sweep proofs and execution.
        boolean simplifyStairs=cursor.canSimplifyStairs();
        if (simplifyStairs && !cursor.simplifiedStairsCounted) {
            simplifiedStairScans++; cursor.simplifiedStairsCounted=true;
        }
        if (!cursor.local.partialHorizontal || simplifyStairs) {
            if (cursor.directionIndex<4) {
                if (maybeDeparture(cursor,DIRECTIONS[cursor.directionIndex])) cursor.directionIndex++;
            }
            else cursor.generated=true;
            return;
        }
        // A single-cell dogleg may require a lateral correction before the next column.
        if (cursor.directionIndex > DIRECTIONS.length) {
            if (!cursor.reserve(cursor.candidateSet.size())) return;
            cursor.candidates.addAll(cursor.candidateSet); cursor.generated=true; return;
        }
        boolean sameCell = cursor.directionIndex == DIRECTIONS.length;
        int[] direction = sameCell ? CURRENT_COLUMN : DIRECTIONS[cursor.directionIndex];
        if (cursor.column==null) {
            CandidateColumn next=new CandidateColumn(origin,direction);
            if (cursor.columns.blocked(next.cellX, next.cellZ)) {
                if (sameCell || maybeDeparture(cursor,direction)) cursor.directionIndex++;
                return;
            }
            if (!cursor.reserve(next.xs.size()+next.zs.size())) return;
            cursor.column=next;
        }
        CandidateColumn column=cursor.column;
        int cellX=column.cellX,cellZ=column.cellZ;
        Set<Double> xs=column.xs,zs=column.zs;
        if (!column.coordinatesDone) {
            int end=Math.min(cursor.columns.sides.size(),column.boxIndex+SHAPE_BATCH);
            while (column.boxIndex<end) {
                AABB box=cursor.columns.sides.get(column.boxIndex);
                Set<Double> newXs=new LinkedHashSet<>(),newZs=new LinkedHashSet<>();
                if (box.maxX >= cellX - 1 && box.minX <= cellX + 2 && box.maxZ >= cellZ - 1 && box.minZ <= cellZ + 2) {
                    boolean tall = box.maxY > origin.y + cursor.profile.stepHeight() + EPSILON;
                    if (!wholeAxis(box.minX, box.maxX))
                        TraversalColumns.sample(newXs, box.minX, box.maxX, half, cellX, tall);
                    if (!wholeAxis(box.minZ, box.maxZ))
                        TraversalColumns.sample(newZs, box.minZ, box.maxZ, half, cellZ, tall);
                }
                newXs.removeAll(xs); newZs.removeAll(zs);
                if ((xs.size()+newXs.size())*(zs.size()+newZs.size())>256) { cursor.limited=true; return; }
                if (!cursor.reserve(newXs.size()+newZs.size())) return;
                xs.addAll(newXs); zs.addAll(newZs); column.boxIndex++;
            }
            if (column.boxIndex >= cursor.columns.sides.size()) {
                column.coordinatesDone = true;
                // With no offsets the earlier centre pass already tested every possible height.
                column.boxIndex = xs.size() == 1 && zs.size() == 1 ? cursor.columns.supports.size() : 0;
            }
            return;
        }
        if (column.boxIndex<cursor.columns.supports.size()) {
            // At most sixteen support boxes and 256 coordinate/shape pairs in one work unit.
            int boxBudget=Math.min(SHAPE_BATCH,256/(xs.size()*zs.size()));
            int end=Math.min(cursor.columns.supports.size(),column.boxIndex+boxBudget);
            while (column.boxIndex<end) {
                AABB box=cursor.columns.supports.get(column.boxIndex);
                Set<Vec3> additions=new LinkedHashSet<>();
                for (double x : xs) for (double z : zs) {
                    if (x+half<=box.minX+EPSILON || x-half>=box.maxX-EPSILON
                            || z+half<=box.minZ+EPSILON || z-half>=box.maxZ-EPSILON) continue;
                    Vec3 feet=new Vec3(x,box.maxY,z);
                    if (!cursor.nativeCandidates.contains(feet) && !cursor.candidateSet.contains(feet)
                            && !cursor.columns.blocked(feet)) additions.add(feet);
                }
                if (cursor.candidateSet.size()+additions.size()>MAX_CANDIDATES) { cursor.limited=true; return; }
                if (!cursor.reserve(additions.size())) return;
                cursor.candidateSet.addAll(additions); column.boxIndex++;
            }
            return;
        }
        if (!sameCell && !maybeDeparture(cursor,direction)) return;
        cursor.lease.release(column.xs.size()+column.zs.size());
        cursor.directionIndex++; cursor.column=null;
    }

    private boolean maybeDeparture(NeighborCursor cursor,int[] direction) {
        if (cursor.profile.allowDrops() && (direction[0]==0 || direction[1]==0)) {
            Vec3 origin=cursor.from.feet();
            Vec3 departure=new Vec3(Mth.floor(origin.x)+direction[0]+0.5,origin.y,
                    Mth.floor(origin.z)+direction[1]+0.5);
            if (inside(bodyAt(cursor.profile,departure).inflate(DROP_DRIFT,0,DROP_DRIFT))
                    && clearSweep(origin,departure,cursor.profile,cursor.local)
                    && !supported(departure,cursor.profile,cursor.local.boxes)) {
                List<TraversalMath.Interval> support=supportIntervals(origin,departure,cursor.profile,cursor.local.boxes);
                double prefix=TraversalMath.supportedPrefix(support);
                // Walking off the current platform cannot cross one gap and regain another platform.
                if (prefix>EPSILON && prefix<1-EPSILON
                        && support.stream().noneMatch(interval -> interval.start()>prefix+EPSILON)) {
                    if (!cursor.reserve(1)) return false;
                    cursor.departures.add(departure);
                }
            }
        }
        return true;
    }

    private static final class CandidateColumn {
        final int cellX,cellZ;
        final Set<Double> xs=new LinkedHashSet<>(),zs=new LinkedHashSet<>();
        int boxIndex;
        boolean coordinatesDone;
        CandidateColumn(Vec3 origin,int[] direction) {
            cellX=Mth.floor(origin.x)+direction[0]; cellZ=Mth.floor(origin.z)+direction[1];
            xs.add(cellX+0.5); zs.add(cellZ+0.5);
            if (direction[0]==0 && direction[1]!=0) xs.add(origin.x);
            if (direction[1]==0 && direction[0]!=0) zs.add(origin.z);
        }
    }

    @Nullable
    private TraversalEdge localEdge(Mob mob, SurfaceNode from, Vec3 to, MovementProfile profile, ShapeScan scan) {
        return localEdge(mob,from,to,profile,scan,false);
    }

    @Nullable
    private TraversalEdge localEdge(Mob mob,SurfaceNode from,Vec3 to,MovementProfile profile,ShapeScan scan,
            boolean executionStep) {
        Vec3 start = from.feet();
        double dy = to.y-start.y;
        boolean interaction=Math.abs(dy)<=EPSILON && profile.canOpenDoors() && scan.doorAbility
                && crossesDoor(start,to,profile,scan);
        if (!standing(to,profile,scan,interaction) || start.distanceToSqr(to)<EPSILON*EPSILON) return null;
        TraversalEdge.Action action;
        List<Vec3> controls;
        if (Math.abs(dy) <= EPSILON) {
            if (!clearSweep(start,to,profile,scan,interaction)
                    || TraversalMath.supportedPrefix(supportIntervals(start,to,profile,scan.boxes)) < 1-EPSILON) return null;
            if (interaction) action = TraversalEdge.Action.NATIVE_INTERACTION;
            else if (nativePoint(start) && nativePoint(to) && !scan.raisedAtFeet(start) && !scan.raisedAtFeet(to))
                action = TraversalEdge.Action.WALK;
            else action = TraversalEdge.Action.PRECISE_MOVE;
            controls = List.of(start,to);
        } else if (dy > 0 && dy <= profile.stepHeight()+EPSILON) {
            // Native step/jump has a vertical lift, a horizontal phase, then contact with the new floor.
            // It is NOT a diagonal translation of the old body. Ordinary full-block jumps need apex clearance.
            double rise = dy <= mob.maxUpStep()+EPSILON ? dy : Math.max(dy,1.25);
            Vec3 raised = start.add(0,rise,0), aboveEnd = new Vec3(to.x,start.y+rise,to.z);
            if (!clearSweep(start,raised,profile,scan) || !clearSweep(raised,aboveEnd,profile,scan)
                    || !clearSweep(aboveEnd,to,profile,scan)) return null;
            // Reserve the headroom above the traversed support as well as the three control segments.
            if (!clearSweep(new Vec3(start.x,to.y,start.z),to,profile,scan)) return null;
            action = stepAction(mob,start,to,profile,scan,executionStep);
            if (action == null) return null;
            controls = List.of(start,raised,aboveEnd,to);
        } else if (dy < 0 && dy >= -1-EPSILON) {
            Vec3 aboveEnd = new Vec3(to.x,start.y,to.z);
            if (!clearSweep(start,aboveEnd,profile,scan) || !clearSweep(aboveEnd,to,profile,scan)) return null;
            action = stepAction(mob,start,to,profile,scan,executionStep);
            if (action == null) return null;
            controls = List.of(start,aboveEnd,to);
        } else return null;
        double setupCost=action==TraversalEdge.Action.STEP?0.5:
                action==TraversalEdge.Action.PRECISE_MOVE?0.35:action==TraversalEdge.Action.NATIVE_INTERACTION?1:0;
        if (action == TraversalEdge.Action.PRECISE_MOVE && scan.cacheProfile != null && scan.partialHorizontal)
            setupCost += TraversalColumns.sideCost(bodyAt(profile, to), scan.boxes);
        // During neighbour selection, prefer a landing with room to be pushed
        // sideways. Use only support already in the scan. A lone stair remains
        // fully traversable and this preference never changes a live verdict.
        if (action == TraversalEdge.Action.STEP && dy > 0 && scan.cacheProfile != null
                && !hasLateralSupport(to, scan.boxes)) setupCost += EXPOSED_STEP_COST;
        return new TraversalEdge(from,node(to),action,controls,start.distanceTo(to)+setupCost,scan.dependencies);
    }

    static boolean hasLateralSupport(Vec3 feet, List<AABB> boxes) {
        return supportsPoint(boxes, feet.x - 1, feet.y, feet.z) && supportsPoint(boxes, feet.x + 1, feet.y, feet.z)
                || supportsPoint(boxes, feet.x, feet.y, feet.z - 1) && supportsPoint(boxes, feet.x, feet.y, feet.z + 1);
    }

    private static boolean supportsPoint(List<AABB> boxes, double x, double y, double z) {
        for (AABB box : boxes)
            if (Math.abs(box.maxY - y) <= EPSILON && box.minX <= x && box.maxX >= x
                    && box.minZ <= z && box.maxZ >= z) return true;
        return false;
    }

    @Nullable
    private static TraversalEdge.Action stepAction(Mob mob,Vec3 from,Vec3 to,MovementProfile profile,
            ShapeScan scan,boolean executionStep) {
        if ((executionStep || nativePoint(from)) && nativePoint(to)) return TraversalEdge.Action.STEP;
        // A native Path rounds X/Z to cell centres, which can place its first node
        // inside a stair. Small supported steps instead use the exact MoveControl
        // destination and the entity's ordinary movement/collision handling.
        if (Math.abs(to.y-from.y)>mob.maxUpStep()+EPSILON) return null;
        List<TraversalMath.Interval> support=new ArrayList<>();
        double half=profile.width()/2-EPSILON;
        for (AABB box : scan.boxes) {
            if (box.maxY<Math.min(from.y,to.y)-EPSILON || box.maxY>Math.max(from.y,to.y)+EPSILON) continue;
            var interval=TraversalMath.overlap(from.x,from.z,to.x-from.x,to.z-from.z,
                    box.minX-half,box.maxX+half,box.minZ-half,box.maxZ+half);
            if (interval!=null) support.add(interval);
        }
        return TraversalMath.supportedPrefix(support)>=1-EPSILON ? TraversalEdge.Action.PRECISE_MOVE : null;
    }

    private final class DropCursor implements AutoCloseable {
        final Mob mob;
        final SurfaceNode from;
        final Vec3 departure;
        final MovementProfile profile;
        final TraversalMath.DropScanRange range;
        final boolean planningCache;
        final Map<NavigationGraphCache.TileKey,Long> dependencies = new HashMap<>();
        ShapeScan scan;
        boolean done,limited;
        private final NavigationGraphCache.TransientLease lease=cache.transientLease();
        private final Map<NavigationGraphCache.TileKey,Long> initial;
        @Override public void close() { if (scan!=null) scan.close(); lease.close(); dependencies.clear(); }
        DropCursor(Mob mob, SurfaceNode from, Vec3 departure, MovementProfile profile,
                Map<NavigationGraphCache.TileKey,Long> initial) {
            this(mob,from,departure,profile,initial,false);
        }
        DropCursor(Mob mob,SurfaceNode from,Vec3 departure,MovementProfile profile,
                Map<NavigationGraphCache.TileKey,Long> initial,boolean planningCache) {
            this.mob=mob; this.from=from; this.departure=departure; this.profile=profile;
            this.planningCache=planningCache;
            this.initial=initial;
            range = new TraversalMath.DropScanRange(from.feet().y,
                    Math.max(context.bounds().minY,context.level().getMinBuildHeight()));
        }
        @Nullable TraversalEdge advance() {
            limited=false;
            for (var entry : initial.entrySet()) if (!dependencies.containsKey(entry.getKey())) {
                if (!lease.reserve(1)) { limited=true; return null; }
                dependencies.put(entry.getKey(),entry.getValue());
            }
            if (range.done()) { done=true; return null; }
            Vec3 high = new Vec3(departure.x,range.top(),departure.z);
            Vec3 low = new Vec3(departure.x,range.bottom(),departure.z);
            if (scan == null) {
                scan = new ShapeScan(mob,bodyAt(profile,high).minmax(bodyAt(profile,low))
                        .inflate(DROP_DRIFT,0,DROP_DRIFT),high.y,true,planningCache?profile:null);
                return null;
            }
            if (!scan.done) { scan.advance(); return null; }
            for (var entry : scan.dependencies.entrySet()) if (!dependencies.containsKey(entry.getKey())) {
                if (!lease.reserve(1)) { limited=true; return null; }
                dependencies.put(entry.getKey(),entry.getValue());
            }
            double firstY = Double.NEGATIVE_INFINITY;
            AABB footprint = bodyAt(profile,low);
            for (AABB box : scan.boxes) {
                if (box.maxY <= high.y+EPSILON && box.maxY >= low.y-EPSILON
                        && overlapsHorizontal(footprint,box)) firstY=Math.max(firstY,box.maxY);
            }
            if (Double.isFinite(firstY)) {
                // Never skip an inconvenient first contact and choose a more attractive floor below it.
                done=true;
                Vec3 landing = new Vec3(departure.x,firstY,departure.z);
                if (from.feet().y-firstY < 1-EPSILON) return null;
                if (!clearDriftSweep(high,landing,profile,scan)) return null;
                for (double dx : new double[]{-DROP_DRIFT,0,DROP_DRIFT})
                    for (double dz : new double[]{-DROP_DRIFT,0,DROP_DRIFT})
                        if (!standing(landing.add(dx,0,dz),profile,scan)) return null;
                return new TraversalEdge(from,node(landing),TraversalEdge.Action.DROP,
                        List.of(from.feet(),departure,landing),from.feet().distanceTo(landing)+1,dependencies);
            }
            if (!clearDriftSweep(high,low,profile,scan)) { done=true; return null; }
            range.advance(); scan.close(); scan=null;
            return null;
        }
    }

    private boolean clearDriftSweep(Vec3 from, Vec3 to, MovementProfile profile, ShapeScan scan) {
        MovementProfile envelope = new MovementProfile(profile.width()+2*DROP_DRIFT,profile.height(),
                profile.stepHeight(),profile.canOpenDoors(),profile.canPassDoors(),profile.allowDrops(),profile.collisionContext());
        return clearSweep(from,to,envelope,scan);
    }

    private record CachedCell(List<AABB> boxes,BlockPathTypes type,boolean fluid,boolean ordinaryStair) {
        private static final CachedCell OPEN = new CachedCell(List.of(), BlockPathTypes.OPEN, false, false);
        private static final CachedCell WALKABLE = new CachedCell(List.of(), BlockPathTypes.WALKABLE, false, false);

        static CachedCell of(List<AABB> boxes, BlockPathTypes type, boolean fluid, boolean stair) {
            if (!fluid && !stair && boxes.isEmpty()) {
                if (type == BlockPathTypes.OPEN) return OPEN;
                if (type == BlockPathTypes.WALKABLE) return WALKABLE;
            }
            return new CachedCell(boxes, type, fluid, stair);
        }
    }

    /** The two canonical vanilla shapes need no moved voxel grid or box enumeration. */
    static List<AABB> collisionBoxes(VoxelShape shape, BlockPos position) {
        if (shape == Shapes.empty()) return List.of();
        if (shape == Shapes.block()) return List.of(new AABB(position));
        return shape.move(position.getX(), position.getY(), position.getZ()).toAabbs();
    }
    /** New ordinary-solid entries recheck state tags and audited geometry on every cache hit. */
    private record OrdinarySolidCell(BlockState state,OrdinaryBlockClassifier.BehaviorKind kind,CachedCell cell) { }

    /** A work unit reads eight world cells or 128 memoized cells, processing at most sixteen boxes. */
    private final class ShapeScan implements AutoCloseable {
        final Mob mob;
        final AABB area;
        final AABB inclusionBounds;
        final double feetY;
        final List<AABB> boxes = new ArrayList<>();
        final List<AABB> hazards = new ArrayList<>();
        final Set<AABB> doors=new LinkedHashSet<>();
        final boolean doorAbility;
        final boolean retainGeometry;
        final MovementProfile cacheProfile;
        private final BlockPos.MutableBlockPos position = new BlockPos.MutableBlockPos();
        private final BlockPos.MutableBlockPos pathPosition = new BlockPos.MutableBlockPos();
        private final NavigationGraphCache.CellReader independentCells, projectedCells;
        long fingerprint=0xcbf29ce484222325L;
        final Map<NavigationGraphCache.TileKey,Long> dependencies = new HashMap<>();
        final int minX,maxX,minY,maxY,minZ,maxZ;
        int x,y,z,boxIndex;
        List<AABB> pending = List.of();
        boolean done,waiting,limited,hardLimited,pendingDoor,partialHorizontal;
        private long raisedFeetCells, pendingFeetCell;
        boolean pendingOrdinaryStair,shapeAboveFeet,lateralObstacle;
        boolean onlyCoplanarStairPartials=true;
        boolean jumpMotionChecks,jumpMotionBlocked;
        private final NavigationGraphCache.TransientLease lease=cache.transientLease();

        // Vanilla MOVE_TO tests the highest shape anywhere in the feet block.
        // Keep this separate from physical sweep boxes. A thin lip outside the
        // sweep can still cause a jump, including on a short suggested step.
        private boolean raisedAtFeet(Vec3 feet) {
            return raisedFeetCells != 0 && (raisedFeetCells & cellBit(Mth.floor(feet.x), Mth.floor(feet.z))) != 0;
        }

        private long cellBit(int columnX, int columnZ) {
            int index = (columnX - minX) * (maxZ - minZ + 1) + columnZ - minZ;
            // Local walks fit in 64 cells. Larger scans conservatively share the last bit.
            return 1L << Math.min(Long.SIZE - 1, index);
        }

        private boolean reserve(int entries) {
            if (lease.reserve(entries)) return true; limited=true; return false;
        }
        @Override public void close() {
            lease.close(); boxes.clear(); hazards.clear(); doors.clear(); dependencies.clear(); pending=List.of();
        }
        void releaseGeometry() {
            lease.release(boxes.size()+hazards.size()+doors.size()+pending.size());
            boxes.clear();hazards.clear();doors.clear();pending=List.of();boxIndex=0;
        }
        ShapeScan(Mob mob,AABB area,double feetY) {
            this(mob,area,feetY,true);
        }
        ShapeScan(Mob mob,AABB area,double feetY,boolean retainGeometry) {
            this(mob,area,feetY,retainGeometry,null);
        }
        ShapeScan(Mob mob,AABB area,double feetY,boolean retainGeometry,MovementProfile cacheProfile) {
            this.mob=mob; this.area=area; this.feetY=feetY;
            inclusionBounds = area.inflate(EPSILON);
            this.retainGeometry=retainGeometry;
            this.cacheProfile=cacheProfile;
            independentCells = cacheProfile == null ? null
                    : cache.new CellReader(cacheProfile, CONTEXT_INDEPENDENT_FEET, position);
            projectedCells = cacheProfile == null ? null : cache.new CellReader(cacheProfile, feetY, position);
            doorAbility=mob.getNavigation() instanceof GroundPathNavigation ground && ground.getNodeEvaluator().canOpenDoors()
                    && mob.goalSelector.getAvailableGoals().stream().anyMatch(goal -> goal.getGoal() instanceof OpenDoorGoal);
            // The one-block read extension includes fences, moving shapes, and neighbour lookups.
            minX=Mth.floor(area.minX)-1; maxX=Mth.floor(area.maxX)+1;
            minY=Math.max(context.level().getMinBuildHeight(),Mth.floor(area.minY)-1);
            maxY=Math.min(context.level().getMaxBuildHeight()-1,Mth.floor(area.maxY)+1);
            minZ=Mth.floor(area.minZ)-1; maxZ=Mth.floor(area.maxZ)+1;
            x=minX;y=minY;z=minZ;
        }
        void advance() {
            waiting=false; limited=hardLimited;
            if (hardLimited) return;
            int blocks=0,shapes=0,cells=0;
            ReadSlice readSlice=new ReadSlice();
            ProjectedCollisionContext collision = null;
            while (!done && blocks<BLOCK_BATCH && shapes<SHAPE_BATCH && cells<CACHED_CELL_BATCH) {
                if (boxIndex < pending.size()) {
                    AABB box=pending.get(boxIndex);
                    boolean included=box.intersects(inclusionBounds);
                    if (included && retainGeometry) {
                        if (boxes.size()>=MAX_LOCAL_BOXES) { hardLimited=limited=true; return; }
                        if (!reserve(1+(pendingDoor && !doors.contains(box)?1:0))) return;
                    }
                    boxIndex++; shapes++;
                    if (pendingFeetCell != 0 && box.maxY > feetY + EPSILON) raisedFeetCells |= pendingFeetCell;
                    if (included) {
                        fingerprint=hashBox(fingerprint,box);
                        if (box.maxY>feetY+EPSILON) shapeAboveFeet=true;
                        if (box.maxY>=feetY-EPSILON && box.minY<area.maxY
                                && (!wholeAxis(box.minX,box.maxX) || !wholeAxis(box.minZ,box.maxZ))) {
                            partialHorizontal=true;
                            // A vertical slab can close every cell centre through a doorway.
                            // Include side positions immediately, even on a climb's first pass.
                            if (pendingFeetCell != 0 && !pendingDoor && !pendingOrdinaryStair
                                    && box.maxY > feetY + EPSILON) lateralObstacle = true;
                            if (!pendingOrdinaryStair || Math.abs(box.maxY-feetY)>EPSILON)
                                onlyCoplanarStairPartials=false;
                        }
                        if (pendingDoor) fingerprint=(fingerprint^0x646f6f72L)*0x100000001b3L;
                        if (retainGeometry) { boxes.add(box); if (pendingDoor) doors.add(box); }
                    }
                    continue;
                }
                lease.release(pending.size()); pending=List.of(); boxIndex=0;
                if (y>maxY) { done=true; break; }
                BlockPos pos=position.set(x,y,z);
                if (!readSlice.loaded(pos)) { waiting=true; return; }
                long version=readSlice.version(pos);
                NavigationGraphCache.TileKey tile=readSlice.tile;
                if (version<0) { limited=true; return; }
                if (!dependencies.containsKey(tile)) {
                    if (!reserve(1)) return;
                    dependencies.put(tile,version);
                }
                Object independentCached = independentCells == null ? null : independentCells.read(tile);
                CachedCell cell=cachedCell(independentCached,pos,readSlice);
                if (cell==null && projectedCells!=null && !(independentCached instanceof OrdinarySolidCell))
                    cell=cachedCell(projectedCells.read(tile),pos,readSlice);
                if (cell==null) {
                    // A fresh general scan may invoke an unknown mod's callbacks. Never
                    // reuse an earlier Yuushya observation across those calls.
                    readSlice.clearOrdinaryShapes();
                    pos = pos.immutable(); // callbacks and persistent keys must never see the moving probe
                    blockReads++;
                    var state=context.level().getBlockState(pos);
                    if (jumpMotionChecks && new AABB(pos).intersects(area)
                            && (state.getBlock().getSpeedFactor() != 1.0F || state.is(Blocks.COBWEB)
                            || state.is(Blocks.SCAFFOLDING) || state.is(BlockTags.CLIMBABLE)))
                        jumpMotionBlocked = true;
                    BlockPathTypes type=WalkNodeEvaluator.getBlockPathTypeStatic(context.level(),pathPosition.set(pos));
                    shapeQueries++;
                    if (collision == null || !collision.matches(mob)) collision = new ProjectedCollisionContext(mob, feetY);
                    VoxelShape shape=state.getCollisionShape(context.level(),pos,collision);
                    List<AABB> shapeBoxes=collisionBoxes(shape,pos);
                    // The third-party callback itself is indivisible; reject its oversized result
                    // before retaining it across a scheduler slice.
                    if (shapeBoxes.size()>MAX_LOCAL_BOXES) { hardLimited=limited=true; return; }
                    boolean ordinaryStair=state.getBlock().getClass()==StairBlock.class
                            && BuiltInRegistries.BLOCK.getKey(state.getBlock()).getNamespace().equals("minecraft");
                    cell=CachedCell.of(shapeBoxes,type,!state.getFluidState().isEmpty(),ordinaryStair);
                    if (cacheProfile!=null && shapeBoxes.size()<=SHAPE_BATCH) {
                        Class<?> blockClass=state.getBlock().getClass();
                        if (blockClass.getName().startsWith("net.minecraft.world.level.block.")) {
                            boolean independent=blockClass==net.minecraft.world.level.block.Block.class
                                    || blockClass==net.minecraft.world.level.block.AirBlock.class;
                            cache.putGeometryCell(cacheProfile,independent?CONTEXT_INDEPENDENT_FEET:feetY,pos,tile,cell);
                        } else if (type==BlockPathTypes.BLOCKED) {
                            OrdinaryBlockClassifier.BehaviorKind kind=OrdinaryBlockClassifier.ordinarySolidKind(state,shape);
                            if (kind!=OrdinaryBlockClassifier.BehaviorKind.UNSUPPORTED
                                    && cache.putGeometryCell(cacheProfile,CONTEXT_INDEPENDENT_FEET,pos,tile,
                                    new OrdinarySolidCell(state,kind,cell))) ordinarySolidCacheWrites++;
                        }
                    }
                    blocks++;
                } else geometryCacheHits++;
                boolean hazard=dangerous(cell.type()) || cell.fluid();
                if (!reserve(cell.boxes().size()+(hazard && retainGeometry?1:0))) return;
                cells++;
                BlockPathTypes type=cell.type();
                pendingDoor=doorAbility && type==BlockPathTypes.DOOR_WOOD_CLOSED;
                pendingFeetCell = y == Mth.floor(feetY) && !cell.boxes().isEmpty() && type != BlockPathTypes.DOOR_OPEN
                        && type != BlockPathTypes.DOOR_WOOD_CLOSED && type != BlockPathTypes.DOOR_IRON_CLOSED
                        && type != BlockPathTypes.FENCE ? cellBit(x, z) : 0;
                pendingOrdinaryStair=cell.ordinaryStair();
                if (hazard) {
                    AABB hazardBox=new AABB(pos);
                    if (retainGeometry) hazards.add(hazardBox);
                    if (hazardBox.intersects(area.expandTowards(0,-0.01,0)))
                        fingerprint=(hashBox(fingerprint,hazardBox)^type.ordinal())*0x100000001b3L;
                }
                pending=cell.boxes(); boxIndex=0;
                if (++x>maxX) { x=minX; if (++z>maxZ) { z=minZ; y++; } }
            }
            if (y>maxY && boxIndex>=pending.size()) {
                lease.release(pending.size()); pending=List.of(); boxIndex=0; done=true;
            }
        }
        private CachedCell cachedCell(Object cached,BlockPos pos,ReadSlice readSlice) {
            if (cached instanceof OrdinarySolidCell solid) {
                // Cache age and tile invalidation were already checked by geometryCell().
                // Do not refresh observedTick here. A reloaded danger tag or changed actual
                // Yuushya shape must fall through to a fresh world read and full shape scan.
                if (readSlice.ordinarySolidKind(solid.state(),pos)!=solid.kind()) return null;
                ordinarySolidCacheHits++;
                if (solid.kind()==OrdinaryBlockClassifier.BehaviorKind.YUUSHYA_STATE_SHAPE) yuushyaSolidCacheHits++;
                return solid.cell();
            }
            return cached instanceof CachedCell cell ? cell : null;
        }
    }

    private static final class ProjectedCollisionContext extends EntityCollisionContext {
        private final ItemStack held;
        ProjectedCollisionContext(Mob mob,double feetY) {
            this(mob, feetY, mob.getMainHandItem());
        }
        private ProjectedCollisionContext(Mob mob, double feetY, ItemStack held) {
            super(mob.isDescending(),feetY,held,mob::canStandOnFluid,mob);
            this.held = held;
        }
        // Only reused in one synchronous work unit for this mob at one projected height.
        boolean matches(Mob mob) {
            return isDescending() == mob.isDescending() && held == mob.getMainHandItem();
        }
    }

    @Nullable private ShapeScan immediateScan(Mob mob,AABB area,double feetY) {
        if (!loaded(area.inflate(2))) return null;
        ShapeScan scan=new ShapeScan(mob,area,feetY);
        for (int batches=0;!scan.done && batches<128;batches++) {
            scan.advance(); if (scan.waiting || scan.limited) { scan.close(); return null; }
        }
        if (!scan.done) { scan.close(); return null; }
        return scan;
    }

    private boolean standing(Vec3 feet,MovementProfile profile,ShapeScan scan) {
        return standing(feet,profile,scan,false);
    }
    private boolean standing(Vec3 feet,MovementProfile profile,ShapeScan scan,boolean allowDoors) {
        return inside(bodyAt(profile,feet)) && supported(feet,profile,scan.boxes)
                && clearSweep(feet,feet,profile,scan,allowDoors);
    }

    private static boolean supported(Vec3 feet,MovementProfile profile,List<AABB> boxes) {
        AABB body=bodyAt(profile,feet);
        for (AABB box : boxes)
            if (Math.abs(box.maxY-feet.y)<=EPSILON && overlapsHorizontal(body,box)) return true;
        return false;
    }

    private boolean clearSweep(Vec3 from,Vec3 to,MovementProfile profile,ShapeScan scan) {
        return clearSweep(from,to,profile,scan,false);
    }
    private boolean clearSweep(Vec3 from,Vec3 to,MovementProfile profile,ShapeScan scan,boolean allowDoors) {
        AABB start = bodyAt(profile, from).deflate(EPSILON);
        AABB end = from.equals(to) ? start : bodyAt(profile, to).deflate(EPSILON);
        AABB bounds = start == end ? start : start.minmax(end);
        if (!inside(bounds)) return false;
        for (AABB box : scan.boxes) {
            if (allowDoors && scan.doors.contains(box)) continue;
            if (intersectsSweep(start, end, bounds, box)) return false;
        }
        if (scan.hazards.isEmpty()) return true;
        AABB swept=bounds.expandTowards(0,-0.01,0);
        for (AABB hazard : scan.hazards) if (hazard.intersects(swept)) return false;
        return true;
    }

    static boolean intersectsSweep(AABB start, AABB end, AABB bounds, AABB box) {
        if (start == end) return start.intersects(box);
        // A conservative bound including vanilla clip's 1e-7 face tolerance.
        // Avoid allocating a dilated box and clip workspace for every floor block.
        double pad = EPSILON * .5;
        if (!box.intersects(bounds.minX - pad, bounds.minY - pad, bounds.minZ - pad,
                bounds.maxX + pad, bounds.maxY + pad, bounds.maxZ + pad)) return false;
        return start.intersects(box) || end.intersects(box)
                || box.inflate(start.getXsize()/2, start.getYsize()/2, start.getZsize()/2)
                    .clip(start.getCenter(), end.getCenter()).isPresent();
    }

    private static boolean crossesDoor(Vec3 from,Vec3 to,MovementProfile profile,ShapeScan scan) {
        if (scan.doors.isEmpty()) return false;
        AABB start=bodyAt(profile,from).deflate(EPSILON),end=bodyAt(profile,to).deflate(EPSILON);
        AABB bounds = start.minmax(end);
        for (AABB door : scan.doors) if (intersectsSweep(start, end, bounds, door)) return true;
        return false;
    }

    private static List<TraversalMath.Interval> supportIntervals(Vec3 from,Vec3 to,
            MovementProfile profile,List<AABB> boxes) {
        List<TraversalMath.Interval> result=new ArrayList<>();
        double half=profile.width()/2-EPSILON;
        for (AABB box : boxes) if (Math.abs(box.maxY-from.y)<=EPSILON) {
            var interval=TraversalMath.overlap(from.x,from.z,to.x-from.x,to.z-from.z,
                    box.minX-half,box.maxX+half,box.minZ-half,box.maxZ+half);
            if (interval!=null) result.add(interval);
        }
        return result;
    }

    private static boolean dangerous(BlockPathTypes type) {
        return type==BlockPathTypes.LAVA || type==BlockPathTypes.WATER || type==BlockPathTypes.DAMAGE_FIRE
                || type==BlockPathTypes.DANGER_FIRE || type==BlockPathTypes.DAMAGE_OTHER
                || type==BlockPathTypes.DANGER_OTHER || type==BlockPathTypes.POWDER_SNOW
                || type==BlockPathTypes.DANGER_POWDER_SNOW || type==BlockPathTypes.DAMAGE_CAUTIOUS;
    }

    private static long hashBox(long hash,AABB box) {
        hash=(hash^Double.doubleToLongBits(box.minX))*0x100000001b3L;
        hash=(hash^Double.doubleToLongBits(box.minY))*0x100000001b3L;
        hash=(hash^Double.doubleToLongBits(box.minZ))*0x100000001b3L;
        hash=(hash^Double.doubleToLongBits(box.maxX))*0x100000001b3L;
        hash=(hash^Double.doubleToLongBits(box.maxY))*0x100000001b3L;
        return (hash^Double.doubleToLongBits(box.maxZ))*0x100000001b3L;
    }

    private SurfaceNode node(Vec3 feet) {
        return new SurfaceNode(feet,cache.version(NavigationGraphCache.TileKey.at(feet)));
    }
    private static boolean nativePoint(Vec3 p) {
        return Math.abs(p.x-Mth.floor(p.x)-0.5)<EPSILON && Math.abs(p.z-Mth.floor(p.z)-0.5)<EPSILON;
    }
    private static boolean wholeAxis(double min,double max) {
        return Math.abs(max-min-1)<EPSILON && Math.abs(min-Math.rint(min))<EPSILON;
    }
    public static AABB bodyAt(MovementProfile profile,Vec3 feet) {
        double half=profile.width()/2;
        return new AABB(feet.x-half,feet.y,feet.z-half,feet.x+half,feet.y+profile.height(),feet.z+half);
    }
    private boolean inside(AABB body) {
        AABB bounds=context.bounds();
        return body.minX>=bounds.minX-EPSILON && body.maxX<=bounds.maxX+EPSILON
                && body.minZ>=bounds.minZ-EPSILON && body.maxZ<=bounds.maxZ+EPSILON
                && body.minY>=Math.max(bounds.minY,context.level().getMinBuildHeight())-EPSILON
                && body.maxY<=Math.min(bounds.maxY,context.level().getMaxBuildHeight())+EPSILON;
    }
    private boolean loaded(AABB area) {
        for (int x=Mth.floor(area.minX)>>4;x<=Mth.floor(area.maxX)>>4;x++)
            for (int z=Mth.floor(area.minZ)>>4;z<=Mth.floor(area.maxZ)>>4;z++)
                if (!context.level().hasChunkAt(new BlockPos(x<<4,context.level().getMinBuildHeight(),z<<4))) return false;
        return true;
    }
    /**
     * A single bounded, synchronous scan batch can reuse adjacent read checks. This
     * object never survives an advance call: chunk availability and the read observer
     * must be checked again when the cursor resumes, even within the same game tick.
     */
    private final class ReadSlice {
        private final long[] loadedChunks=new long[4];
        private int loadedCount;
        private long chunkRevision=cache.revision();
        private NavigationGraphCache.TileKey tile;
        private long tileVersion,tileRevision;
        private final OrdinaryBlockClassifier.Batch ordinaryBlocks=new OrdinaryBlockClassifier.Batch();
        private long ordinaryRevision=cache.revision();

        private ReadSlice() { readBatches++; }

        private void clearOrdinaryShapes() { ordinaryBlocks.clear(); }

        private OrdinaryBlockClassifier.BehaviorKind ordinarySolidKind(BlockState state,BlockPos pos) {
            if (ordinaryRevision!=cache.revision()) {
                ordinaryBlocks.clear();
                ordinaryRevision=cache.revision();
            }
            long reads=ordinaryBlocks.shapeReads(),hits=ordinaryBlocks.shapeBatchHits();
            // Only the exact vanilla Block class is guaranteed to need no external shape callback here.
            BlockPos query = state.getBlock().getClass() == net.minecraft.world.level.block.Block.class
                    ? pos : pos.immutable();
            OrdinaryBlockClassifier.BehaviorKind kind=ordinaryBlocks.classify(state,context.level(),query);
            yuushyaShapeReads+=ordinaryBlocks.shapeReads()-reads;
            yuushyaShapeBatchHits+=ordinaryBlocks.shapeBatchHits()-hits;
            return kind;
        }

        private boolean loaded(BlockPos position) {
            if (chunkRevision!=cache.revision()) {
                loadedCount=0;
                chunkRevision=cache.revision();
            }
            // Match loaded(new AABB(position).inflate(1)) exactly, including the
            // upper boundary at position+2 needed by neighbouring shape/path hooks.
            int minX=(position.getX()-1)>>4,maxX=(position.getX()+2)>>4;
            int minZ=(position.getZ()-1)>>4,maxZ=(position.getZ()+2)>>4;
            for (int x=minX;x<=maxX;x++) for (int z=minZ;z<=maxZ;z++) {
                long key=((long)x<<32)^(z&0xffffffffL);
                boolean known=false;
                for (int i=0;i<loadedCount;i++) if (loadedChunks[i]==key) { known=true; break; }
                if (known) { reusedChunkChecks++; continue; }
                chunkChecks++;
                if (!context.level().hasChunkAt(new BlockPos(x<<4,context.level().getMinBuildHeight(),z<<4)))
                    return false;
                // Larger scan batches simply fall back to fresh checks beyond four chunks.
                if (loadedCount<loadedChunks.length) loadedChunks[loadedCount++]=key;
            }
            return true;
        }

        private long version(BlockPos position) {
            int size=NavigationTuning.TILE_SIZE;
            int x=Math.floorDiv(position.getX(),size),y=Math.floorDiv(position.getY(),size),
                    z=Math.floorDiv(position.getZ(),size);
            if (tile!=null && tile.x()==x && tile.y()==y && tile.z()==z && tileRevision==cache.revision()) {
                reusedTileVersions++;
                return tileVersion;
            }
            tile=new NavigationGraphCache.TileKey(x,y,z);
            // version() also informs the active planner's read observer. The first
            // read of each tile in every batch must go through it.
            tileVersionChecks++;
            tileVersion=cache.version(tile);
            tileRevision=cache.revision();
            return tileVersion;
        }
    }
    private static boolean overlapsHorizontal(AABB a,AABB b) {
        return a.maxX>b.minX+EPSILON && a.minX<b.maxX-EPSILON
                && a.maxZ>b.minZ+EPSILON && a.minZ<b.maxZ-EPSILON;
    }
    private static boolean finite(Vec3 p) { return p!=null && Double.isFinite(p.x+p.y+p.z); }
}
