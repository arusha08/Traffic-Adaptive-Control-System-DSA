package com.traffic.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedList;
import java.util.List;
import java.util.Optional;
import java.util.Queue;

/**
 * Models a single traffic lane at an intersection.
 *
 * <h2>Data Structure</h2>
 * Backed by a {@link LinkedList} exposed through the {@link Queue} interface,
 * giving strict FIFO vehicle ordering:
 *
 * <pre>
 *   Arrival ──► [ V5 | V4 | V3 | V2 | V1 ] ──► Departure
 *                tail                      head
 * </pre>
 *
 * {@code LinkedList} is chosen over {@code ArrayDeque} because it supports
 * non-destructive iteration — the adaptive controller must scan all queued
 * vehicles to compute wait-time metrics without polling them out.
 *
 * <h2>Feature Groups</h2>
 * <ol>
 *   <li><b>Vehicle management</b>  — add and remove vehicles (enqueue / dequeue)</li>
 *   <li><b>Congestion detection</b> — ratio, discrete level, critical threshold</li>
 *   <li><b>Emergency detection</b> — scan queue for high-priority vehicle types</li>
 *   <li><b>Metrics &amp; diagnostics</b> — wait times, throughput, queue snapshot</li>
 * </ol>
 */
public class Lane {

    // =========================================================================
    // Inner types
    // =========================================================================

    /**
     * Discrete congestion level derived from the queue's fill ratio.
     *
     * <pre>
     *   FREE      0  – 24 %
     *   LIGHT    25  – 49 %
     *   MODERATE 50  – 74 %
     *   HEAVY    75  – 89 %
     *   CRITICAL 90  – 100 %
     * </pre>
     */
    public enum CongestionLevel {
        FREE,
        LIGHT,
        MODERATE,
        HEAVY,
        CRITICAL;

        /**
         * Derives the level from a fill ratio in [0.0, 1.0].
         *
         * @param ratio queue size divided by capacity
         * @return matching congestion level
         */
        public static CongestionLevel fromRatio(double ratio) {
            if (ratio < 0.25) return FREE;
            if (ratio < 0.50) return LIGHT;
            if (ratio < 0.75) return MODERATE;
            if (ratio < 0.90) return HEAVY;
            return CRITICAL;
        }
    }

    // =========================================================================
    // Constants
    // =========================================================================

    /**
     * Fill ratio above which a lane is considered critically congested.
     * The adaptive controller may extend GREEN time when this threshold is crossed.
     */
    public static final double CRITICAL_CONGESTION_THRESHOLD = 0.90;

    /** Default lane capacity used by the no-arg constructor. */
    public static final int DEFAULT_CAPACITY = 20;

    // =========================================================================
    // Fields
    // =========================================================================

    /** Human-readable identifier, e.g. "Intersection-3 NorthBound L2". */
    private final String laneId;

    /** Hard upper limit on queued vehicles. */
    private final int capacity;

    /**
     * The core FIFO structure.
     * Declared as {@code Queue<Vehicle>} (interface) — the {@code LinkedList}
     * implementation detail is hidden from callers.
     */
    private final Queue<Vehicle> queue;

    /** Cumulative count of vehicles that departed this lane successfully. */
    private long totalDepartures;

    /** Cumulative count of vehicles rejected because the lane was full. */
    private long totalRejections;

    /**
     * Tick at which the most recent emergency vehicle was detected.
     * {@code -1} means no emergency detection has occurred yet.
     */
    private long lastEmergencyDetectedTick;

    // =========================================================================
    // Constructors
    // =========================================================================

    /**
     * Creates a Lane with an explicit capacity.
     *
     * @param laneId   unique identifier (e.g. "N-S-1")
     * @param capacity maximum vehicle slots (must be ≥ 1)
     * @throws IllegalArgumentException if capacity is less than 1
     */
    public Lane(String laneId, int capacity) {
        if (capacity < 1) {
            throw new IllegalArgumentException(
                    "Lane capacity must be >= 1, got: " + capacity);
        }
        this.laneId    = laneId;
        this.capacity  = capacity;
        this.queue     = new LinkedList<>();
        this.totalDepartures           = 0;
        this.totalRejections           = 0;
        this.lastEmergencyDetectedTick = -1;
    }

    /**
     * Creates a Lane with {@link #DEFAULT_CAPACITY} (20 vehicles).
     *
     * @param laneId unique identifier for this lane
     */
    public Lane(String laneId) {
        this(laneId, DEFAULT_CAPACITY);
    }

    // =========================================================================
    // FEATURE 1 — Vehicle management
    // =========================================================================

    /**
     * Adds a vehicle to the <em>tail</em> of the queue (the arrival end).
     *
     * <p>Fails gracefully when the lane is at capacity so the caller can
     * redirect or log the overflow without a thrown exception.
     *
     * <pre>
     *   Before: [ V3 | V2 | V1 ]   addVehicle(V4)
     *   After:  [ V4 | V3 | V2 | V1 ]
     * </pre>
     *
     * @param vehicle the arriving vehicle; must not be {@code null}
     * @return {@code true} if enqueued; {@code false} if the lane is full
     * @throws IllegalArgumentException if {@code vehicle} is {@code null}
     */
    public boolean addVehicle(Vehicle vehicle) {
        if (vehicle == null) {
            throw new IllegalArgumentException("Vehicle must not be null.");
        }

        if (isFull()) {
            totalRejections++;
            return false;         // lane is at capacity — caller must handle redirect
        }

        // Queue.offer() never throws; it returns false only if capacity-bounded,
        // which we already guard above, so the return value here is always true.
        return queue.offer(vehicle);
    }

    /**
     * Removes and returns the vehicle at the <em>head</em> of the queue
     * (the vehicle that has been waiting the longest — the next to depart).
     *
     * <p>Stamps the vehicle's departure tick before returning it, so
     * {@link Vehicle#getWaitTime()} can be called on the returned object.
     *
     * <pre>
     *   Before: [ V4 | V3 | V2 | V1 ]   removeVehicle(tick=50)
     *   After:  [ V4 | V3 | V2 ]         returns V1 (departed at tick 50)
     * </pre>
     *
     * @param currentTick simulation tick at which the departure occurs
     * @return the departing {@link Vehicle}, or {@code null} if the lane is empty
     */
    public Vehicle removeVehicle(long currentTick) {
        // Queue.poll() returns null on empty — no exception needed
        Vehicle vehicle = queue.poll();

        if (vehicle != null) {
            vehicle.depart(currentTick);   // stamp departure time for metrics
            totalDepartures++;
        }

        return vehicle;
    }

    /**
     * Peeks at the head vehicle <em>without</em> removing it.
     *
     * <p>Use this to inspect the next departure candidate, for example before
     * deciding whether to issue an emergency preemption signal.
     *
     * @return the head vehicle wrapped in an {@link Optional}, or
     *         {@link Optional#empty()} if the lane is empty
     */
    public Optional<Vehicle> peekNextVehicle() {
        return Optional.ofNullable(queue.peek());
    }

    /**
     * Clears all vehicles from the lane without recording departures.
     *
     * <p><b>Simulation resets only.</b> Do not call this during a live run;
     * it discards all wait-time information for queued vehicles.
     */
    public void clear() {
        queue.clear();
    }

    // =========================================================================
    // FEATURE 2 — Congestion detection
    // =========================================================================

    /**
     * Returns the fill ratio of this lane as a value in [0.0, 1.0].
     *
     * <pre>
     *   ratio = currentQueueSize / capacity
     * </pre>
     *
     * A ratio of {@code 1.0} means the lane is completely full and will
     * reject new arrivals until at least one vehicle departs.
     *
     * @return congestion ratio in [0.0, 1.0]
     */
    public double getCongestionRatio() {
        return (double) queue.size() / capacity;
    }

    /**
     * Returns the discrete {@link CongestionLevel} for the current queue state.
     *
     * <p>More expressive than the raw ratio for control decisions:
     * <ul>
     *   <li>{@code CRITICAL} → request an extended GREEN phase immediately</li>
     *   <li>{@code HEAVY}    → score this lane higher in the adaptive algorithm</li>
     *   <li>{@code FREE}     → deprioritize; let other phases run first</li>
     * </ul>
     *
     * @return the congestion level
     */
    public CongestionLevel getCongestionLevel() {
        return CongestionLevel.fromRatio(getCongestionRatio());
    }

    /**
     * Returns {@code true} if the congestion ratio meets or exceeds
     * {@link #CRITICAL_CONGESTION_THRESHOLD} (90 %).
     *
     * <p>The adaptive controller polls this flag each tick to decide whether
     * to extend the current GREEN phase rather than cycling to the next lane.
     *
     * @return {@code true} if this lane is critically congested
     */
    public boolean isCriticallyCongested() {
        return getCongestionRatio() >= CRITICAL_CONGESTION_THRESHOLD;
    }

    /**
     * Returns {@code true} if the lane has reached its maximum capacity.
     * New arrivals will be rejected until space is freed.
     *
     * @return {@code true} if full
     */
    public boolean isFull() {
        return queue.size() >= capacity;
    }

    /**
     * Returns {@code true} if there are no vehicles currently waiting.
     *
     * @return {@code true} if empty
     */
    public boolean isEmpty() {
        return queue.isEmpty();
    }

    /**
     * Returns the number of free slots remaining in this lane.
     *
     * @return available capacity ({@code 0} means the lane is full)
     */
    public int availableCapacity() {
        return capacity - queue.size();
    }

    // =========================================================================
    // FEATURE 3 — Emergency vehicle detection
    // =========================================================================

    /**
     * Scans the entire queue for the emergency vehicle closest to the head.
     *
     * <p>Iterates <em>non-destructively</em> — no vehicles are removed.
     * Returns the first emergency vehicle encountered (closest to departure),
     * because that vehicle reaches the signal soonest and needs a green corridor first.
     *
     * <p>Updates {@link #lastEmergencyDetectedTick} when a vehicle is found, so
     * the dispatcher can determine how recently this lane had an active emergency.
     *
     * @param currentTick current simulation tick
     * @return the emergency vehicle nearest the head, or {@link Optional#empty()}
     *         if no emergency vehicles are present
     */
    public Optional<Vehicle> detectEmergencyVehicle(long currentTick) {
        Vehicle found = null;

        for (Vehicle v : queue) {
            if (v.getType().isEmergency()) {
                found = v;   // first match = closest to head = most urgent departure
                break;
            }
        }

        if (found != null) {
            lastEmergencyDetectedTick = currentTick;
        }

        return Optional.ofNullable(found);
    }

    /**
     * Returns {@code true} if at least one emergency vehicle is queued in this lane.
     *
     * <p>Cheaper than {@link #detectEmergencyVehicle} when only a boolean answer
     * is needed (e.g. in a tight per-tick loop).
     *
     * @return {@code true} if an emergency vehicle is present
     */
    public boolean hasEmergencyVehicle() {
        for (Vehicle v : queue) {
            if (v.getType().isEmergency()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns the highest-priority {@link Vehicle.VehicleType} among all emergency
     * vehicles currently in the queue.
     *
     * <p>Useful when multiple emergency types are queued simultaneously and the
     * dispatcher needs to gauge the overall urgency of this lane.
     *
     * <pre>
     *   Queue: [ BUS | POLICE | CAR | AMBULANCE ]
     *   Returns: Optional[AMBULANCE]  (priority 4 > POLICE priority 2)
     * </pre>
     *
     * @return the most urgent emergency type, or {@link Optional#empty()} if none
     */
    public Optional<Vehicle.VehicleType> getHighestEmergencyType() {
        return queue.stream()
                .filter(v -> v.getType().isEmergency())
                .map(Vehicle::getType)
                .max((a, b) -> Integer.compare(a.getPriority(), b.getPriority()));
    }

    /**
     * Counts the number of emergency vehicles currently in the queue.
     *
     * @return count of emergency vehicles ({@code 0} if none)
     */
    public long countEmergencyVehicles() {
        return queue.stream()
                .filter(v -> v.getType().isEmergency())
                .count();
    }

    // =========================================================================
    // FEATURE 4 — Wait-time metrics & diagnostics
    // =========================================================================

    /**
     * Returns the current queue depth (number of waiting vehicles).
     *
     * @return number of vehicles in the queue
     */
    public int size() {
        return queue.size();
    }

    /**
     * Computes the average wait time across all vehicles currently in the queue.
     * Iterates non-destructively; does not poll any vehicles.
     *
     * <pre>
     *   avgWait = Σ(currentTick − vehicle.arrivalTick) / queueSize
     * </pre>
     *
     * @param currentTick current simulation tick
     * @return average wait time in ticks, or {@code 0.0} if the lane is empty
     */
    public double getAverageWaitTime(long currentTick) {
        if (queue.isEmpty()) return 0.0;

        long totalWait = 0;
        for (Vehicle v : queue) {
            totalWait += (currentTick - v.getArrivalTick());
        }
        return (double) totalWait / queue.size();
    }

    /**
     * Returns the wait time of the head vehicle — the one that has been queued longest.
     *
     * <p>Used as the {@code maxWait} term in the adaptive controller's scoring:
     * <pre>
     *   score = α × depth + β × maxWait
     * </pre>
     *
     * @param currentTick current simulation tick
     * @return maximum wait time in ticks, or {@code 0} if the lane is empty
     */
    public long getMaxWaitTime(long currentTick) {
        Vehicle head = queue.peek();
        if (head == null) return 0;
        return currentTick - head.getArrivalTick();
    }

    /**
     * Returns an immutable snapshot of all vehicles currently in the queue,
     * ordered from head (longest-waiting) to tail (most-recently arrived).
     *
     * <p>Intended for logging, reporting, and debugging.
     * Mutating the returned list has no effect on the live queue.
     *
     * @return unmodifiable ordered list of queued vehicles
     */
    public List<Vehicle> getQueueSnapshot() {
        return Collections.unmodifiableList(new ArrayList<>(queue));
    }

    // =========================================================================
    // Getters
    // =========================================================================

    /** Returns the unique lane identifier. */
    public String getLaneId() { return laneId; }

    /** Returns the maximum vehicle capacity of this lane. */
    public int getCapacity()  { return capacity; }

    /**
     * Returns the total count of vehicles that successfully departed this lane.
     * Divide by elapsed simulation time for a throughput-per-tick value.
     */
    public long getTotalDepartures() { return totalDepartures; }

    /**
     * Returns the total count of vehicles rejected due to a full lane.
     * Persistently high rejection counts suggest capacity or timing issues.
     */
    public long getTotalRejections() { return totalRejections; }

    /**
     * Returns the simulation tick at which an emergency vehicle was last
     * detected in this lane, or {@code -1} if none has ever been detected.
     */
    public long getLastEmergencyDetectedTick() { return lastEmergencyDetectedTick; }

    // =========================================================================
    // toString
    // =========================================================================

    /**
     * Returns a compact diagnostic string for logging and debugging.
     *
     * <p>Example output:
     * <pre>
     *   Lane[N-S-1 | queued=17/20 | HEAVY | emergency=true]
     * </pre>
     */
    @Override
    public String toString() {
        return String.format(
            "Lane[%s | queued=%d/%d | %s | emergency=%b]",
            laneId,
            queue.size(),
            capacity,
            getCongestionLevel(),
            hasEmergencyVehicle()
        );
    }
}
