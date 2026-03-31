package com.traffic.model;

/**
 * Represents a directed road segment — an edge in the {@link com.traffic.graph.TrafficGraph}.
 *
 * Each road connects a source intersection to a destination intersection and
 * carries two weights used by Dijkstra's algorithm:
 * <ul>
 *   <li>{@code baseTravelTime} — static distance/speed-limit cost</li>
 *   <li>{@code congestionFactor} — dynamic multiplier updated each tick;
 *       effective weight = baseTravelTime × (1 + congestionFactor)</li>
 * </ul>
 */
public class Road {

    // -------------------------------------------------------------------------
    // Fields
    // -------------------------------------------------------------------------

    /** Source intersection ID (tail of directed edge). */
    private final int fromId;

    /** Destination intersection ID (head of directed edge). */
    private final int toId;

    /**
     * Base travel time in arbitrary time units (e.g. seconds).
     * Represents ideal free-flow conditions with no congestion.
     */
    private final int baseTravelTime;

    /**
     * Dynamic congestion multiplier, updated by {@code TrafficGraph.updateCongestion()}.
     * 0.0 = no extra delay; 1.0 = travel time doubles; 2.0 = triples; etc.
     */
    private double congestionFactor;

    /** Human-readable road name for display. */
    private final String name;

    // -------------------------------------------------------------------------
    // Constructor
    // -------------------------------------------------------------------------

    /**
     * Creates a directed Road edge.
     *
     * @param fromId         source intersection ID
     * @param toId           destination intersection ID
     * @param baseTravelTime free-flow travel time (must be > 0)
     * @param name           display name (e.g. "Main St North")
     */
    public Road(int fromId, int toId, int baseTravelTime, String name) {
        if (baseTravelTime <= 0)
            throw new IllegalArgumentException("baseTravelTime must be > 0");
        this.fromId          = fromId;
        this.toId            = toId;
        this.baseTravelTime  = baseTravelTime;
        this.congestionFactor = 0.0;
        this.name            = name;
    }

    // -------------------------------------------------------------------------
    // Effective weight (used by Dijkstra)
    // -------------------------------------------------------------------------

    /**
     * Returns the effective travel time factoring in current congestion.
     *
     * <pre>
     *   effectiveTime = baseTravelTime × (1 + congestionFactor)
     * </pre>
     *
     * @return effective travel time (always >= baseTravelTime)
     */
    public double getEffectiveWeight() {
        return baseTravelTime * (1.0 + congestionFactor);
    }

    // -------------------------------------------------------------------------
    // Getters / setters
    // -------------------------------------------------------------------------

    public int    getFromId()          { return fromId; }
    public int    getToId()            { return toId; }
    public int    getBaseTravelTime()  { return baseTravelTime; }
    public double getCongestionFactor(){ return congestionFactor; }
    public String getName()            { return name; }

    /**
     * Updates the congestion factor for this road segment.
     *
     * @param factor new congestion factor (clamped to [0.0, 5.0])
     */
    public void setCongestionFactor(double factor) {
        this.congestionFactor = Math.max(0.0, Math.min(5.0, factor));
    }

    @Override
    public String toString() {
        return String.format("Road['%s' %d→%d | base=%d | congestion=%.2f | effective=%.1f]",
                name, fromId, toId, baseTravelTime, congestionFactor, getEffectiveWeight());
    }
}
