package com.cdp.codpattern.app.zombies.service.navigation;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.control.MoveControl;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Adapts a validated edge to vanilla movement. Cursor completion never proves arrival. */
final class NativeSegment {
    private static final double APPROACH = .8;
    // Current motion plus roughly half a tick of residual ground motion
    // while the next turn is being checked. This affects aim only.
    private static final double STEERING_LOOKAHEAD = 1.5;
    private static final double LANE_LOOKAHEAD = .125;

    private NativeSegment() { }

    static boolean finishPrecisely(RouteExecutionState.Phase phase, Path path, TraversalEdge edge,
            Vec3 position, boolean onGround) {
        if (!onGround || phase != RouteExecutionState.Phase.PRECISE
                && (path == null || !path.isDone() || !sameSegment(path, edge))) return false;
        Vec3 end = edge.to().feet();
        // Vanilla can finish a diagonal by per-axis proximity before entering
        // the radial arrival tolerance. Continue steering on this proven edge.
        if (edge.action() == TraversalEdge.Action.WALK || edge.action() == TraversalEdge.Action.STEP)
            return Math.abs(position.x - end.x) < APPROACH && Math.abs(position.z - end.z) < APPROACH
                    && Math.abs(position.y - end.y) < APPROACH;
        return position.distanceToSqr(end) < APPROACH * APPROACH;
    }

    /**
     * Vanilla MOVE_TO requests a jump when the highest shape in the feet cell is
     * above the soles. That also fires beside a wall occupying just part of the
     * cell. Steer using the standard forward input on these proved ground moves.
     * The entity still handles acceleration, step height and collision itself.
     */
    static void steerPrecise(Mob mob, TraversalEdge edge) {
        Vec3 feet = edge.to().feet();
        MoveControl control = mob.getMoveControl();
        if (control.getClass() != MoveControl.class || !mob.onGround()
                || Math.abs(feet.y - mob.getY()) > mob.maxUpStep() + TraversalValidator.EPSILON) {
            control.setWantedPosition(feet.x, feet.y, feet.z, 1.15);
            return;
        }
        // Aim from the predicted position. At a narrow entrance even
        // one tick of coasting during a handoff can spoil alignment.
        Vec3 drift = mob.getDeltaMovement();
        double dx = feet.x - mob.getX() - STEERING_LOOKAHEAD * drift.x;
        double dz = feet.z - mob.getZ() - STEERING_LOOKAHEAD * drift.z;
        // Steer towards a nearby point on a straight segment. Aiming a
        // whole block ahead can turn a lateral push at the entrance into
        // repeated contact with the wall before the mob can correct it.
        Vec3 from = edge.from().feet();
        if (from.y == feet.y) {
            if (from.z == feet.z) dx = aimAlong(dx, feet.x - from.x);
            if (from.x == feet.x) dz = aimAlong(dz, feet.z - from.z);
        }
        mob.setYRot((float) Math.toDegrees(Math.atan2(dz, dx)) - 90);
        control.strafe(1, 0);
    }

    /** From the predicted position, aim along the segment, never beyond either endpoint. */
    static double aimAlong(double remaining, double span) {
        if (span > 0 && remaining > LANE_LOOKAHEAD) return Math.max(LANE_LOOKAHEAD, remaining - span);
        if (span < 0 && remaining < -LANE_LOOKAHEAD) return Math.min(-LANE_LOOKAHEAD, remaining - span);
        return remaining;
    }

    /** Called only when replacing a command, never on successive ticks of a live segment. */
    static Path install(PathNavigation navigation, TraversalEdge edge, boolean onGround) {
        // moveTo keeps a coordinate-equivalent path, including a spent cursor
        // or an outdated departure node from before a push.
        if (navigation.getPath() != null) navigation.stop();
        if (!navigation.moveTo(validatedPath(edge, onGround), 1.15)) return null;
        Path actual = navigation.getPath();
        return sameSegment(actual, edge) && !actual.isDone() ? actual : null;
    }

    /** Immutable edge evidence is reusable. Each native consumer owns its mutable path and nodes. */
    static Path shortPath(TraversalEdge edge) {
        List<Node> nodes = new ArrayList<>(2);
        nodes.add(node(edge.from().feet()));
        nodes.add(node(edge.to().feet()));
        return new Path(nodes, nodePosition(edge.to().feet()), true);
    }

    static Path validatedPath(TraversalEdge edge, boolean onGround) {
        Path path = shortPath(edge);
        // Validation swept from the actual feet to the destination. Steering
        // back to the planned departure could cross unvalidated space after a
        // push. A door handoff still needs its native approach node.
        if (onGround && (edge.action() == TraversalEdge.Action.WALK || edge.action() == TraversalEdge.Action.STEP))
            path.advance();
        return path;
    }

    static boolean sameSegment(Path path, TraversalEdge edge) {
        if (path == null || path.getNodeCount() == 0 || path.getNodeCount() > 2) return false;
        if (!matches(path.getEndNode(), edge.to().feet())) return false;
        return path.getNodeCount() == 1 || matches(path.getNode(0), edge.from().feet())
                || matches(path.getNode(0), edge.to().feet());
    }

    private static boolean matches(Node node, Vec3 feet) {
        return node.x == Mth.floor(feet.x) && node.y == Mth.ceil(feet.y) && node.z == Mth.floor(feet.z);
    }

    private static BlockPos nodePosition(Vec3 feet) {
        return new BlockPos(Mth.floor(feet.x), Mth.ceil(feet.y), Mth.floor(feet.z));
    }

    private static Node node(Vec3 feet) {
        BlockPos pos = nodePosition(feet);
        return new Node(pos.getX(), pos.getY(), pos.getZ());
    }
}
