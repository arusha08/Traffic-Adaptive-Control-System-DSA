package com.traffic.simulation;

import java.util.ArrayList;
import java.util.List;

/**
 * Collects and aggregates performance metrics for one simulation run.
 *
 * A single instance is created per run (one for adaptive, one for fixed).
 * The {@code ComparisonEngine} holds both and produces the comparison report.
 */
public class SimulationStats {

    // -------------------------------------------------------------------------
    // Fields
    // -------------------------------------------------------------------------

    /** Label identifying which system this stat set belongs to. */
    private final String systemLabel;

    /** Every individual vehicle wait time recorded (ticks). */
    private final List<Long> waitTimes;

    /** Emergency vehicle response times (ticks from arrival to departure). */
    private final List<Long> emergencyResponseTimes;

    /** Total vehicles that departed (processed through a GREEN signal). */
    private int vehiclesProcessed;

    /** Total vehicles that arrived (including those still queued at end). */
    private int vehiclesGenerated;

    /** Number of emergency preemptions that occurred. */
    private int emergencyPreemptions;

    /** Number of simulation ticks completed. */
    private long totalTicks;

    // -------------------------------------------------------------------------
    // Constructor
    // -------------------------------------------------------------------------

    public SimulationStats(String systemLabel) {
        this.systemLabel            = systemLabel;
        this.waitTimes              = new ArrayList<>();
        this.emergencyResponseTimes = new ArrayList<>();
        this.vehiclesProcessed      = 0;
        this.vehiclesGenerated      = 0;
        this.emergencyPreemptions   = 0;
        this.totalTicks             = 0;
    }

    // -------------------------------------------------------------------------
    // Recording methods (called by TrafficSimulator each tick)
    // -------------------------------------------------------------------------

    /** Records that a regular vehicle departed with the given wait time. */
    public void recordDeparture(long waitTimeTicks) {
        waitTimes.add(waitTimeTicks);
        vehiclesProcessed++;
    }

    /** Records that an emergency vehicle was served with the given response time. */
    public void recordEmergencyResponse(long responseTimeTicks) {
        emergencyResponseTimes.add(responseTimeTicks);
        waitTimes.add(responseTimeTicks);
        vehiclesProcessed++;
    }

    /** Increments the generated vehicle count. */
    public void recordVehicleGenerated() { vehiclesGenerated++; }

    /** Increments the preemption counter. */
    public void recordPreemption() { emergencyPreemptions++; }

    /** Sets the final tick count after the run completes. */
    public void setTotalTicks(long ticks) { this.totalTicks = ticks; }

    // -------------------------------------------------------------------------
    // Computed metrics
    // -------------------------------------------------------------------------

    /**
     * Average wait time across all departed vehicles (ticks).
     *
     * @return average wait ticks, or 0.0 if no vehicles have departed
     */
    public double averageWaitTime() {
        if (waitTimes.isEmpty()) return 0.0;
        long sum = 0;
        for (long t : waitTimes) sum += t;
        return (double) sum / waitTimes.size();
    }

    /**
     * Average emergency vehicle response time (ticks).
     *
     * @return average emergency response ticks, or 0.0 if none occurred
     */
    public double averageEmergencyResponseTime() {
        if (emergencyResponseTimes.isEmpty()) return 0.0;
        long sum = 0;
        for (long t : emergencyResponseTimes) sum += t;
        return (double) sum / emergencyResponseTimes.size();
    }

    /**
     * Throughput: vehicles processed per 100 ticks.
     *
     * @return throughput rate, or 0.0 if simulation has not started
     */
    public double throughput() {
        if (totalTicks == 0) return 0.0;
        return (double) vehiclesProcessed / totalTicks * 100.0;
    }

    /** Returns the maximum recorded wait time. */
    public long maxWaitTime() {
        return waitTimes.stream().mapToLong(Long::longValue).max().orElse(0L);
    }

    // -------------------------------------------------------------------------
    // Getters
    // -------------------------------------------------------------------------

    public String getSystemLabel()          { return systemLabel; }
    public int    getVehiclesProcessed()    { return vehiclesProcessed; }
    public int    getVehiclesGenerated()    { return vehiclesGenerated; }
    public int    getEmergencyPreemptions() { return emergencyPreemptions; }
    public long   getTotalTicks()           { return totalTicks; }
}
