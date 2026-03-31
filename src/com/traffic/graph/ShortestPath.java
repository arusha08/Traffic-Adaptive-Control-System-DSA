package com.traffic.graph;

import com.traffic.model.Intersection;

import java.util.Collections;
import java.util.List;

/**
 * Immutable result returned by {@link TrafficGraph#dijkstra}.
 *
 * Contains the ordered list of intersection IDs forming the path and the
 * total effective cost (congestion-weighted travel time).
 */
public class ShortestPath {

    // -------------------------------------------------------------------------
    // Fields
    // -------------------------------------------------------------------------

    /** Ordered intersection IDs from source to target. Empty if no path. */
    private final List<Integer> path;

    /** Total effective travel cost (sum of effective road weights along path). */
    private final double totalCost;

    /** True when no path exists between the requested nodes. */
    private final boolean unreachable;

    // -------------------------------------------------------------------------
    // Constructors
    // -------------------------------------------------------------------------

    /** Creates a valid shortest path result. */
    ShortestPath(List<Integer> path, double totalCost) {
        this.path        = Collections.unmodifiableList(path);
        this.totalCost   = totalCost;
        this.unreachable = false;
    }

    /** Factory method for the "no path exists" case. */
    static ShortestPath noPath(int sourceId, int targetId) {
        return new ShortestPath(Collections.emptyList(), Double.MAX_VALUE) {
            @Override public boolean isUnreachable() { return true; }
        };
    }

    // -------------------------------------------------------------------------
    // API
    // -------------------------------------------------------------------------

    /** Returns the ordered list of intersection IDs along the path. */
    public List<Integer> getPath() { return path; }

    /** Returns the total congestion-weighted cost of this path. */
    public double getTotalCost()   { return totalCost; }

    /** Returns true if no route exists between source and target. */
    public boolean isUnreachable() { return unreachable; }

    /** Returns true if a valid path was found. */
    public boolean exists() { return !isUnreachable() && !path.isEmpty(); }

    /**
     * Formats the path as a human-readable arrow string.
     *
     * @param graph used to look up intersection names (may be null for ID-only output)
     * @return e.g. "A → B → C  (cost: 14.5)"
     */
    public String format(TrafficGraph graph) {
        if (isUnreachable() || path.isEmpty()) return "(no path)";

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < path.size(); i++) {
            int id = path.get(i);
            if (graph != null) {
                Intersection node = graph.getIntersection(id);
                sb.append(node != null ? node.getName() : "Node-" + id);
            } else {
                sb.append("Node-").append(id);
            }
            if (i < path.size() - 1) sb.append(" → ");
        }
        sb.append(String.format("  (cost: %.1f)", totalCost));
        return sb.toString();
    }

    @Override
    public String toString() {
        return format(null);
    }
}
