package com.cdp.codpattern.app.zombies.service.navigation;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.level.pathfinder.Node;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/** Adapts a validated edge to vanilla movement. Cursor completion never proves arrival. */
final class NativeSegment {
    private static final double APPROACH = .8;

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
