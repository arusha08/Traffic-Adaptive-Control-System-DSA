package com.traffic.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Represents a road intersection — a node in the {@link com.traffic.graph.TrafficGraph}.
 *
 * Each intersection owns a set of {@link Lane}s (one per incoming direction)
 * and a congestion level that the graph uses as a vertex weight in Dijkstra's
 * shortest-path computation.
 */
public class Intersection {

    // -------------------------------------------------------------------------
    // Fields
    // -------------------------------------------------------------------------

    /** Unique numeric ID — used as the vertex index in the adjacency list. */
    private final int id;

    /** Human-readable name, e.g. "Main St & 5th Ave". */
    private final String name;

    /**
     * Lanes attached to this intersection.
     * Each lane models one incoming direction (North, South, East, West).
     */
    private final List<Lane> lanes;

    /**
     * Current congestion level at this intersection, in [0.0, 1.0].
     * 0.0 = free-flowing; 1.0 = completely jammed.
     * Updated each tick by the simulation engine and used as an additive
     * penalty on outgoing edge weights in Dijkstra's algorithm.
     */
    private double congestionLevel;

    // -------------------------------------------------------------------------
    // Constructor
    // -------------------------------------------------------------------------

    /**
     * Creates an Intersection node.
     *
     * @param id   unique vertex ID (non-negative)
     * @param name descriptive name for display
     */
    public Intersection(int id, String name) {
        if (id < 0) throw new IllegalArgumentException("Intersection id must be >= 0");
        this.id              = id;
        this.name            = name;
        this.lanes           = new ArrayList<>();
        this.congestionLevel = 0.0;
    }

    // -------------------------------------------------------------------------
    // Lane management
    // -------------------------------------------------------------------------

    /**
     * Attaches a lane to this intersection.
     *
     * @param lane the lane to add
     */
    public void addLane(Lane lane) {
        if (lane != null) lanes.add(lane);
    }

    /** Returns all lanes at this intersection (unmodifiable). */
    public List<Lane> getLanes() {
        return Collections.unmodifiableList(lanes);
    }

    /** Returns the total number of vehicles currently queued across all lanes. */
    public int totalQueuedVehicles() {
        int total = 0;
        for (Lane lane : lanes) total += lane.size();
        return total;
    }

    /** Returns true if any lane at this intersection holds an emergency vehicle. */
    public boolean hasEmergencyVehicle() {
        for (Lane lane : lanes) {
            if (lane.hasEmergencyVehicle()) return true;
        }
        return false;
    }

    // -------------------------------------------------------------------------
    // Congestion
    // -------------------------------------------------------------------------

    /**
     * Recomputes congestion as the average fill ratio across all lanes.
     * Called by the simulation engine each tick after vehicles are added/removed.
     */
    public void refreshCongestion() {
        if (lanes.isEmpty()) { congestionLevel = 0.0; return; }
        double sum = 0.0;
        for (Lane lane : lanes) sum += lane.getCongestionRatio();
        congestionLevel = sum / lanes.size();
    }

    /**
     * Manually overrides the congestion level (used by tests and graph updates).
     *
     * @param level value in [0.0, 1.0]
     */
    public void setCongestionLevel(double level) {
        this.congestionLevel = Math.max(0.0, Math.min(1.0, level));
    }

    // -------------------------------------------------------------------------
    // Getters
    // -------------------------------------------------------------------------

    public int    getId()              { return id; }
    public String getName()            { return name; }
    public double getCongestionLevel() { return congestionLevel; }

    @Override
    public String toString() {
        return String.format("Intersection[id=%d, name='%s', congestion=%.0f%%, lanes=%d]",
                id, name, congestionLevel * 100, lanes.size());
    }
}
