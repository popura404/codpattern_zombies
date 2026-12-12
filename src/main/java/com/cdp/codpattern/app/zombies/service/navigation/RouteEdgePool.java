package com.cdp.codpattern.app.zombies.service.navigation;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Interns equal immutable values from independently proved routes in one room.
 * This is storage, never a source of neighbours, permissions, or reachability.
 * Equality includes the directed endpoints, versions, action, control points,
 * cost and all dependent tile versions.
 */
final class RouteEdgePool {
    // Bound the work of dropping a whole route outside a scheduler slice.
    private static final int MAX_SHARED_STEPS = 160;
    private final Map<TraversalEdge, Entry> entries = new HashMap<>();
    private final NavigationGraphCache.TransientLease payload;

    RouteEdgePool(NavigationGraphCache.TransientLease payload) {
        this.payload = payload;
    }

    private static final class Entry {
        final TraversalEdge edge;
        int owners;
        Entry(TraversalEdge edge) { this.edge = edge; }
    }

    /** One reference list per route, shared by the planner and its execution cursor. */
    final class References implements AutoCloseable {
        private final List<Entry> held = new ArrayList<>();

        // Called once per unique, fully charged edge while refining a route.
        TraversalEdge intern(TraversalEdge proved, NavigationGraphCache.TransientLease route) {
            if (held.size() >= MAX_SHARED_STEPS) return proved;
            int size = NavigationGraphCache.edgeTransientEntries(proved);
            Entry entry = entries.get(proved);
            if (entry == null) {
                // One pool index and one route reference. Never delay publication
                // to create a new pool entry when there is no spare capacity.
                if (!route.reserve(2)) return proved;
                if (!route.transferTo(payload, size + 1)) throw new IllegalStateException("Closed route pool");
                entry = new Entry(proved);
                entries.put(proved, entry);
            } else {
                // The existing payload stays charged. Keep one reference here.
                route.release(size - 1);
            }
            entry.owners++;
            held.add(entry);
            return entry.edge;
        }

        @Override public void close() {
            for (Entry entry : held) {
                if (--entry.owners != 0) continue;
                entries.remove(entry.edge);
                payload.release(NavigationGraphCache.edgeTransientEntries(entry.edge) + 1);
            }
            held.clear();
        }
    }
}
