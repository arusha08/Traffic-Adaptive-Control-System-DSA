package com.traffic.controller;

import com.traffic.model.Lane;
import com.traffic.model.Vehicle;
import com.traffic.model.Vehicle.VehicleType;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.PriorityQueue;
import java.util.logging.Logger;

/**
 * Handles emergency vehicle detection, prioritisation, and signal preemption.
 *
 * <h2>Core data structure — PriorityQueue</h2>
 * Emergency vehicles are held in a {@link PriorityQueue} ordered by
 * {@link Vehicle#compareTo}, which sorts descending by type priority then
 * ascending by arrival tick:
 *
 * <pre>
 *   Priority order (highest → lowest):
 *     AMBULANCE (4) → FIRE_TRUCK (3) → POLICE (2)
 *
 *   Tie-break: earlier arrival tick wins (FIFO within same type)
 *
 *   Heap head always == highest-urgency vehicle nearest its destination
 * </pre>
 *
 * <h2>How preemption works</h2>
 * <ol>
 *   <li>Every tick the simulation calls {@link #onTick(long, List, TrafficSignalController)}.</li>
 *   <li>The dispatcher scans each lane for emergency vehicles via
 *       {@link Lane#detectEmergencyVehicle(long)}.</li>
 *   <li>Any found are registered into the {@code PriorityQueue}.</li>
 *   <li>The heap is polled — if the top vehicle is still in a lane,
 *       {@link TrafficSignalController#preemptForEmergency} is called on
 *       the controller, forcing an immediate GREEN for that lane.</li>
 *   <li>Once the vehicle departs, it is removed from the heap and the
 *       controller resumes normal adaptive/fixed operation.</li>
 * </ol>
 *
 * <h2>Priority rules (hard-coded per spec)</h2>
 * <ul>
 *   <li>AMBULANCE  — highest priority; always preempts other emergency types</li>
 *   <li>FIRE_TRUCK — second; preempts police</li>
 *   <li>POLICE     — lowest emergency tier; preempts all civilian traffic</li>
 * </ul>
 */
public class EmergencyDispatcher {

    private static final Logger LOG = Logger.getLogger(EmergencyDispatcher.class.getName());

    // =========================================================================
    // Inner types
    // =========================================================================

    /**
     * Outcome of a single dispatch evaluation returned by {@link #onTick}.
     * Lets the simulation engine log or react to what happened this tick.
     */
    public enum DispatchResult {
        /** No emergency vehicles detected — normal signal operation continues. */
        NO_EMERGENCY,
        /** An emergency vehicle was registered into the priority queue. */
        EMERGENCY_REGISTERED,
        /** The signal was preempted to give GREEN to an emergency vehicle's lane. */
        SIGNAL_PREEMPTED,
        /** The active emergency vehicle has departed; normal operation resumes. */
        EMERGENCY_CLEARED
    }

    // =========================================================================
    // Constants
    // =========================================================================

    /**
     * Number of ticks an emergency preemption GREEN lasts.
     * Long enough to let the vehicle clear the intersection.
     */
    public static final int PREEMPTION_GREEN_DURATION = 60;

    /**
     * How many ticks after preemption before the dispatcher will re-evaluate.
     * Prevents repeated preemption triggers for the same vehicle.
     */
    private static final long PREEMPTION_COOLDOWN_TICKS = 10;

    // =========================================================================
    // Fields
    // =========================================================================

    /** Identifier of the intersection this dispatcher governs. */
    private final String intersectionId;

    /**
     * The priority queue of active emergency vehicles.
     *
     * Ordering: {@link Vehicle#compareTo} — highest priority type first,
     * then FIFO by arrival tick within the same type.
     *
     * Only emergency vehicles ({@link VehicleType#isEmergency()} == true)
     * are ever inserted here.
     */
    private final PriorityQueue<Vehicle> emergencyQueue;

    /**
     * Maps vehicleId → laneId so the dispatcher knows which lane to preempt
     * when it pops a vehicle from the priority queue.
     */
    private final Map<String, String> vehicleLaneMap;

    /**
     * Tick at which the most recent preemption was issued.
     * Used to enforce {@link #PREEMPTION_COOLDOWN_TICKS}.
     */
    private long lastPreemptionTick;

    /**
     * Running count of preemptions issued by this dispatcher (diagnostics).
     */
    private long totalPreemptions;

    /**
     * Log of every preemption event for the metrics reporter.
     * Each entry is a human-readable summary string.
     */
    private final List<String> preemptionLog;

    // =========================================================================
    // Constructor
    // =========================================================================

    /**
     * Creates a new EmergencyDispatcher for the given intersection.
     *
     * @param intersectionId identifier of the intersection being managed
     */
    public EmergencyDispatcher(String intersectionId) {
        this.intersectionId  = intersectionId;
        // PriorityQueue uses Vehicle.compareTo: highest urgency → head of heap
        this.emergencyQueue  = new PriorityQueue<>();
        this.vehicleLaneMap  = new HashMap<>();
        this.lastPreemptionTick = -1;
        this.totalPreemptions   = 0;
        this.preemptionLog      = new ArrayList<>();
    }

    // =========================================================================
    // Main tick hook — called by TrafficSimulator every tick
    // =========================================================================

    /**
     * Evaluates emergency vehicle state and issues signal preemptions as needed.
     *
     * <p>Call sequence every tick:
     * <ol>
     *   <li>Scan all lanes for emergency vehicles and register any new ones.</li>
     *   <li>Remove vehicles from the queue that have already departed.</li>
     *   <li>If an active emergency vehicle remains and cooldown has elapsed,
     *       preempt the signal.</li>
     *   <li>Return a {@link DispatchResult} describing what happened.</li>
     * </ol>
     *
     * @param currentTick the current simulation tick
     * @param lanes       all lanes at this intersection
     * @param controller  the signal controller to preempt when needed
     * @return the outcome of this dispatch evaluation
     */
    public DispatchResult onTick(long currentTick,
                                 List<Lane> lanes,
                                 TrafficSignalController controller) {

        // Step 1 — Scan lanes and register any new emergency vehicles
        boolean newRegistration = scanAndRegister(currentTick, lanes);

        // Step 2 — Purge vehicles that have already left their lane
        purgedeparted(lanes);

        // Step 3 — Nothing in the queue means all clear
        if (emergencyQueue.isEmpty()) {
            if (lastPreemptionTick >= 0) {
                // We had an active emergency that just cleared
                LOG.info(String.format("[%s] Emergency cleared at tick %d",
                        intersectionId, currentTick));
                lastPreemptionTick = -1;
                return DispatchResult.EMERGENCY_CLEARED;
            }
            return DispatchResult.NO_EMERGENCY;
        }

        // Step 4 — Check cooldown before issuing another preemption
        if (currentTick - lastPreemptionTick < PREEMPTION_COOLDOWN_TICKS) {
            // Still within cooldown window — let the active GREEN run
            return newRegistration
                    ? DispatchResult.EMERGENCY_REGISTERED
                    : DispatchResult.NO_EMERGENCY;
        }

        // Step 5 — Preempt: grant GREEN to the highest-priority vehicle's lane
        Vehicle topVehicle = emergencyQueue.peek();
        String  targetLane = vehicleLaneMap.get(topVehicle.getVehicleId());

        if (targetLane != null) {
            controller.preemptForEmergency(currentTick, targetLane);
            lastPreemptionTick = currentTick;
            totalPreemptions++;

            String logEntry = buildPreemptionLogEntry(currentTick, topVehicle, targetLane);
            preemptionLog.add(logEntry);
            LOG.info(logEntry);

            return DispatchResult.SIGNAL_PREEMPTED;
        }

        return newRegistration
                ? DispatchResult.EMERGENCY_REGISTERED
                : DispatchResult.NO_EMERGENCY;
    }

    // =========================================================================
    // Manual registration — for use by tests or direct injection
    // =========================================================================

    /**
     * Manually registers an emergency vehicle into the priority queue.
     *
     * <p>Normally called automatically by {@link #onTick}, but exposed for
     * testing and for scenarios where a vehicle is added directly to a lane
     * outside the normal simulation loop.
     *
     * <p>Silently ignores non-emergency vehicle types to prevent misuse.
     *
     * @param vehicle the vehicle to register
     * @param laneId  the lane in which this vehicle is currently waiting
     * @return {@code true} if registered; {@code false} if the vehicle type
     *         is not an emergency type or the vehicle is already registered
     */
    public boolean registerEmergencyVehicle(Vehicle vehicle, String laneId) {
        if (vehicle == null || !vehicle.getType().isEmergency()) {
            return false;   // only emergency types enter the priority queue
        }

        if (vehicleLaneMap.containsKey(vehicle.getVehicleId())) {
            return false;   // already registered — avoid duplicates in heap
        }

        emergencyQueue.offer(vehicle);
        vehicleLaneMap.put(vehicle.getVehicleId(), laneId);

        LOG.fine(String.format("[%s] Registered: %s in lane %s (heap size=%d)",
                intersectionId, vehicle, laneId, emergencyQueue.size()));

        return true;
    }

    /**
     * Removes an emergency vehicle from the priority queue and the lane map.
     *
     * <p>Called when a vehicle has been confirmed departed so the heap stays
     * consistent with actual lane state.
     *
     * @param vehicleId the ID of the vehicle to deregister
     * @return {@code true} if the vehicle was found and removed
     */
    public boolean deregisterEmergencyVehicle(String vehicleId) {
        String laneId = vehicleLaneMap.remove(vehicleId);
        if (laneId == null) return false;

        // PriorityQueue.removeIf is O(n) but emergency queues stay small
        boolean removed = emergencyQueue.removeIf(
                v -> v.getVehicleId().equals(vehicleId));

        if (removed) {
            LOG.fine(String.format("[%s] Deregistered: vehicleId=%s (heap size=%d)",
                    intersectionId, vehicleId, emergencyQueue.size()));
        }
        return removed;
    }

    // =========================================================================
    // Priority queue inspection — used by controller and tests
    // =========================================================================

    /**
     * Returns the highest-priority emergency vehicle currently in the queue
     * without removing it.
     *
     * <p>The heap guarantee: AMBULANCE always surfaces before FIRE_TRUCK,
     * which always surfaces before POLICE. Within the same type, the vehicle
     * with the earliest arrival tick appears first.
     *
     * @return an {@link Optional} containing the top-priority vehicle,
     *         or empty if no emergency vehicles are active
     */
    public Optional<Vehicle> peekHighestPriority() {
        return Optional.ofNullable(emergencyQueue.peek());
    }

    /**
     * Returns the lane ID that will receive the next preemption GREEN.
     *
     * @return an {@link Optional} containing the target lane ID,
     *         or empty if no emergency vehicles are active
     */
    public Optional<String> peekTargetLane() {
        Vehicle top = emergencyQueue.peek();
        if (top == null) return Optional.empty();
        return Optional.ofNullable(vehicleLaneMap.get(top.getVehicleId()));
    }

    /**
     * Returns {@code true} if any emergency vehicle is currently registered.
     *
     * @return {@code true} if the priority queue is non-empty
     */
    public boolean hasActiveEmergency() {
        return !emergencyQueue.isEmpty();
    }

    /**
     * Returns the number of emergency vehicles currently being tracked.
     *
     * @return size of the priority queue
     */
    public int activeEmergencyCount() {
        return emergencyQueue.size();
    }

    /**
     * Returns {@code true} if an AMBULANCE specifically is in the queue.
     *
     * <p>Ambulances have the highest priority (4) and trigger the most
     * aggressive preemption response.
     *
     * @return {@code true} if an ambulance is active
     */
    public boolean hasAmbulance() {
        return emergencyQueue.stream()
                .anyMatch(v -> v.getType() == VehicleType.AMBULANCE);
    }

    // =========================================================================
    // Private helpers
    // =========================================================================

    /**
     * Scans all lanes for emergency vehicles and registers any new ones.
     *
     * @param currentTick current simulation tick
     * @param lanes       lanes to scan
     * @return {@code true} if at least one new vehicle was registered
     */
    private boolean scanAndRegister(long currentTick, List<Lane> lanes) {
        boolean registered = false;

        for (Lane lane : lanes) {
            Optional<Vehicle> found = lane.detectEmergencyVehicle(currentTick);

            if (found.isPresent()) {
                Vehicle ev = found.get();
                boolean isNew = registerEmergencyVehicle(ev, lane.getLaneId());
                if (isNew) {
                    registered = true;
                    LOG.info(String.format(
                        "[%s] NEW emergency detected: %s in lane=%s at tick=%d",
                        intersectionId, ev.getType(), lane.getLaneId(), currentTick));
                }
            }
        }

        return registered;
    }

    /**
     * Removes from the priority queue any vehicles no longer present in any lane.
     *
     * <p>A vehicle is considered departed when it no longer appears in the
     * snapshot of any lane. This is checked by vehicle ID.
     *
     * @param lanes current lanes to check against
     */
    private void purgedeparted(List<Lane> lanes) {
        if (emergencyQueue.isEmpty()) return;

        // Collect all vehicle IDs currently in any lane
        java.util.Set<String> presentIds = new java.util.HashSet<>();
        for (Lane lane : lanes) {
            for (Vehicle v : lane.getQueueSnapshot()) {
                presentIds.add(v.getVehicleId());
            }
        }

        // Deregister any tracked vehicle no longer in a lane
        List<String> toRemove = new ArrayList<>();
        for (Vehicle ev : emergencyQueue) {
            if (!presentIds.contains(ev.getVehicleId())) {
                toRemove.add(ev.getVehicleId());
            }
        }

        for (String id : toRemove) {
            deregisterEmergencyVehicle(id);
            LOG.fine(String.format("[%s] Auto-deregistered departed vehicle: %s",
                    intersectionId, id));
        }
    }

    /**
     * Builds a human-readable preemption log entry.
     *
     * @param tick    tick at which preemption occurred
     * @param vehicle the vehicle that triggered preemption
     * @param laneId  the lane that received GREEN
     * @return formatted log string
     */
    private String buildPreemptionLogEntry(long tick, Vehicle vehicle, String laneId) {
        return String.format(
            "[%s] PREEMPT tick=%-6d | type=%-10s | priority=%d | lane=%s | vehicleId=%s",
            intersectionId,
            tick,
            vehicle.getType(),
            vehicle.getType().getPriority(),
            laneId,
            vehicle.getVehicleId()
        );
    }

    // =========================================================================
    // Reset & diagnostics
    // =========================================================================

    /**
     * Resets the dispatcher to its initial state.
     * Used by {@code ComparisonEngine} when re-running the simulation.
     */
    public void reset() {
        emergencyQueue.clear();
        vehicleLaneMap.clear();
        lastPreemptionTick = -1;
        totalPreemptions   = 0;
        preemptionLog.clear();
    }

    /** Returns the total number of preemptions issued since creation or last reset. */
    public long getTotalPreemptions() { return totalPreemptions; }

    /** Returns an unmodifiable view of the preemption event log. */
    public List<String> getPreemptionLog() {
        return Collections.unmodifiableList(preemptionLog);
    }

    /** Returns the identifier of the intersection this dispatcher governs. */
    public String getIntersectionId() { return intersectionId; }

    @Override
    public String toString() {
        return String.format(
            "EmergencyDispatcher[%s | active=%d | preemptions=%d | topPriority=%s]",
            intersectionId,
            emergencyQueue.size(),
            totalPreemptions,
            emergencyQueue.isEmpty() ? "NONE" : emergencyQueue.peek().getType()
        );
    }
}
