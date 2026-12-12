package com.cdp.codpattern.app.zombies.service.navigation;

import com.cdp.codpattern.app.zombies.service.ZombiesNavigationProgressTracker;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Objects;

/** Independent movement, route, combat and finite waiting clocks; no world access. */
public final class RouteProgress {
    private static final double VERIFIED_DISTANCE = 1.5;
    private static final long SEARCH_LEASE_TICKS = 160;
    private static final long SEARCH_HARD_LIMIT_TICKS = 3200;
    private static final long SEARCH_NODE_BATCH = 16;
    private final ZombiesNavigationProgressTracker motion;
    private final ArrayDeque<String> history = new ArrayDeque<>();
    private final ArrayDeque<String> portals = new ArrayDeque<>();
    private final LinkedHashMap<String, Double> furthest = new LinkedHashMap<>();
    private long lastRoute, lastCombat, waitingUntil;
    private long searchGeneration, observedSearchNodes, creditedSearchNodes, searchWaitingUntil;
    private String targetContext;
    private double targetX, targetY, targetZ;
    private boolean targetObserved, loop, waitingSpent;
    private double routeX, routeY, routeZ;
    private double lowestCreditedY, highestCreditedY;
    private int confirmedSteps;
    private long handoffUntil;

    public RouteProgress(long now, double x, double y, double z) {
        motion = new ZombiesNavigationProgressTracker(now, x, y, z);
        lastRoute = lastCombat = now;
        lowestCreditedY = highestCreditedY = y;
    }

    public void sample(long now, double x, double y, double z) {
        motion.sample(now, x, y, z);
    }

    public void target(String context, double x, double y, double z) {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) return;
        // Compare with the last meaningful destination, not accumulated per-tick motion.
        // Boundary jitter and jumping in place must not repeatedly forgive old circuits.
        if (!targetObserved || !Objects.equals(context, targetContext)
                || square(x-targetX) + square(y-targetY) + square(z-targetZ) >= 4.0) {
            history.clear(); portals.clear(); furthest.clear(); loop = false;
            targetContext = context;
            targetX = x; targetY = y; targetZ = z;
        }
        targetObserved = true;
    }

    /** Distance is projection along a particular directed edge, independent of plan ID. */
    public boolean advance(long now, String edge, double distance, double x, double y, double z) {
        if (!Double.isFinite(distance)) return false;
        double before = furthest.getOrDefault(edge, 0.0);
        if (loop && !furthest.containsKey(edge)) { loop = false; history.clear(); }
        if (loop || distance < before + 0.2 - 1.0E-8) return false;
        if (!motion.credit(now, x, y, z)) return false;
        recordMovement(now, edge, distance, y);
        return true;
    }

    void beginRoute(double x, double y, double z) {
        routeX = x; routeY = y; routeZ = z;
        confirmedSteps = 0;
        handoffUntil = 0;
    }

    /**
     * Lateral pushing can swamp the short-window net movement ratio. A second
     * source of evidence is net displacement through consecutive, physically
     * verified arrivals on one plan. An already credited edge earns nothing.
     */
    void verifiedArrival(long now, String edge, double edgeLength, double x, double y, double z) {
        double displacement = square(x-routeX) + square(y-routeY) + square(z-routeZ);
        // A push may switch lanes and force a replan halfway up a flight.
        // A supported landing beyond the entire credited height interval is
        // independent evidence across plans, only towards the target floor.
        // Neither moving the target nor replanning resets that interval.
        double knownY = Math.max(lowestCreditedY, Math.min(highestCreditedY, y));
        boolean newHeight = targetObserved && Math.abs(knownY - targetY) - Math.abs(y - targetY) >= VERIFIED_DISTANCE;
        if (!newHeight && (++confirmedSteps < 2 || displacement < VERIFIED_DISTANCE * VERIFIED_DISTANCE)) {
            // A single verified departure may consume the remainder of the
            // original wait for one scan. It cannot earn progress or extra time.
            if (displacement >= .5 * .5 && !loop && !furthest.containsKey(edge))
                handoffUntil = Math.min(waitingUntil, now + 80);
            return;
        }
        beginRoute(x, y, z);
        if (!loop && !furthest.containsKey(edge)) recordMovement(now, edge, edgeLength, y);
    }

    private void recordMovement(long now, String edge, double distance, double y) {
        lowestCreditedY = Math.min(lowestCreditedY, y);
        highestCreditedY = Math.max(highestCreditedY, y);
        furthest.put(edge, distance);
        while (furthest.size() > 256) furthest.remove(furthest.keySet().iterator().next());
        useful(now);
    }

    public void completed(long now, String edge) {
        loop |= repeated(history, edge);
        // Completion alone is not progress: the position/projection sampler supplies it.
    }

    public void portal(String transition) { loop |= repeated(portals, transition); }

    private static boolean repeated(ArrayDeque<String> sequence, String edge) {
        if (!sequence.isEmpty() && sequence.peekLast().equals(edge)) return false;
        sequence.addLast(edge);
        while (sequence.size() > 128) sequence.removeFirst();
        var values = new ArrayList<>(sequence);
        for (int length = 2; length * 2 <= values.size(); length++) {
            int start = values.size() - 2 * length;
            boolean same = true;
            for (int i = 0; i < length; i++) {
                if (!values.get(start+i).equals(values.get(start+length+i))) { same = false; break; }
            }
            if (same) return true;
        }
        return false;
    }

    public void engagement(long now) { lastCombat = now; useful(now); }
    private void useful(long now) {
        lastRoute = now; waitingSpent = false; waitingUntil = 0;
        clearSearchActivity();
    }
    public void waiting(long now) {
        if (!waitingSpent) {
            waitingUntil = Math.max(lastRoute, lastCombat) + 640;
            waitingSpent = true;
        }
    }
    /** A short bounded lease for one continuously advancing search, never route progress. */
    public void searchActivity(long now, long generation, long discoveredNodes, boolean active) {
        if (generation <= 0 || discoveredNodes < 0 || !waitingSpent || waitingUntil == 0
                || now < Math.max(lastRoute, lastCombat) || now >= planningWaitUntil()) return;
        if (searchGeneration == 0) {
            searchGeneration = generation;
            observedSearchNodes = creditedSearchNodes = discoveredNodes;
            return;
        }
        // Restarts, target changes and replacement jobs cannot buy a new allowance.
        if (generation != searchGeneration || discoveredNodes < observedSearchNodes) return;
        if (!active) {
            observedSearchNodes = creditedSearchNodes = discoveredNodes;
            return;
        }
        if (discoveredNodes == observedSearchNodes) return;
        observedSearchNodes = discoveredNodes;
        if (discoveredNodes - creditedSearchNodes < SEARCH_NODE_BATCH) return;
        creditedSearchNodes = discoveredNodes;
        long hardDeadline = Math.max(lastRoute, lastCombat) + SEARCH_HARD_LIMIT_TICKS;
        searchWaitingUntil = Math.max(searchWaitingUntil, Math.min(hardDeadline, now + SEARCH_LEASE_TICKS));
    }
    private void clearSearchActivity() {
        searchGeneration = observedSearchNodes = creditedSearchNodes = searchWaitingUntil = handoffUntil = 0;
    }
    /** A conclusive exhausted target round ends its allowance; rechecking alone cannot reopen it. */
    public void retireWaiting() {
        waitingUntil = 0;
        waitingSpent = true;
        clearSearchActivity();
    }
    public long lastRoute() { return lastRoute; }
    public long lastCombat() { return lastCombat; }
    public long waitingUntil() { return waitingUntil; }
    public long planningWaitUntil() { return planningWaitUntil(true); }
    /** Keep only the earned lease through READY/validation handoff until real movement or expiry. */
    public long planningWaitUntil(boolean waitingForPlanning) {
        return Math.max(waitingForPlanning ? waitingUntil : handoffUntil, searchWaitingUntil);
    }
    public boolean loopDetected() { return loop; }
    public int historySize() { return history.size() + portals.size(); }
    private static double square(double n) { return n*n; }
}
