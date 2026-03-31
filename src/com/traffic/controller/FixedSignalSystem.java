package com.traffic.controller;

import com.traffic.model.Lane;
import com.traffic.model.Vehicle;

import java.util.List;
import java.util.logging.Logger;

/**
 * Fixed-timer traffic signal controller (baseline for comparison).
 *
 * Every GREEN phase lasts exactly {@link #fixedGreenDuration} ticks,
 * regardless of queue depth or wait times. Phases cycle in strict order:
 *
 * <pre>
 *   GREEN (fixed) → YELLOW (fixed 5t) → RED → GREEN …
 * </pre>
 *
 * This is the traditional traffic signal model. The simulation runs both
 * {@link AdaptiveSignalSystem} and this class against identical vehicle
 * streams, and {@code ComparisonEngine} diffs the resulting metrics.
 *
 * <p><b>Emergency preemption:</b> even the fixed controller supports preemption,
 * because real fixed-timer signals can be overridden by emergency responders via
 * optical/radio preemption devices. The current phase is cut short and a fixed-
 * length GREEN is granted immediately.
 */
public class FixedSignalSystem implements TrafficSignalController {

    private static final Logger LOG = Logger.getLogger(FixedSignalSystem.class.getName());

    /** Default GREEN phase duration used when no custom value is provided. */
    public static final int DEFAULT_GREEN_TICKS = 30;

    // -------------------------------------------------------------------------
    // State
    // -------------------------------------------------------------------------

    /** Unique identifier for this controller instance. */
    private final String controllerId;

    /** Immutable GREEN duration for every cycle in this run. */
    private final int fixedGreenDuration;

    /** Current FSM state. */
    private SignalState currentState;

    /** Absolute tick at which the current phase expires. */
    private long phaseEndTick;

    /**
     * Index into the lane list indicating which lane currently has GREEN.
     * The fixed controller cycles lanes in round-robin order.
     */
    private int activeLaneIndex;

    /** Total number of phase transitions (for diagnostics). */
    private long totalPhaseTransitions;

    // -------------------------------------------------------------------------
    // Constructors
    // -------------------------------------------------------------------------

    /**
     * Creates a FixedSignalSystem with the default GREEN duration.
     *
     * @param controllerId identifier matching the intersection this governs
     */
    public FixedSignalSystem(String controllerId) {
        this(controllerId, DEFAULT_GREEN_TICKS);
    }

    /**
     * Creates a FixedSignalSystem with a custom GREEN duration.
     *
     * @param controllerId      identifier matching the intersection
     * @param fixedGreenDuration GREEN phase length in ticks (clamped to valid range)
     */
    public FixedSignalSystem(String controllerId, int fixedGreenDuration) {
        this.controllerId       = controllerId;
        this.fixedGreenDuration = Math.max(MIN_GREEN_TICKS,
                                  Math.min(MAX_GREEN_TICKS, fixedGreenDuration));
        this.currentState       = SignalState.RED;
        this.phaseEndTick       = 0;
        this.activeLaneIndex    = 0;
        this.totalPhaseTransitions = 0;
    }

    // -------------------------------------------------------------------------
    // TrafficSignalController implementation
    // -------------------------------------------------------------------------

    /**
     * {@inheritDoc}
     *
     * On each tick:
     * <ul>
     *   <li>If the phase has not expired and signal is GREEN, serve the active lane.</li>
     *   <li>If the phase has expired, advance to the next state with a pre-determined
     *       fixed duration.</li>
     * </ul>
     */
    @Override
    public void onTick(long currentTick, List<Lane> lanes) {
        if (currentTick < phaseEndTick) {
            if (currentState == SignalState.GREEN) {
                serveActiveLane(currentTick, lanes);
            }
            return;
        }

        // Phase expired — advance FSM with fixed durations
        transitionPhase(currentTick, lanes);
    }

    /**
     * {@inheritDoc}
     *
     * Terminates the current phase early and grants a fixed-length GREEN
     * to the lane matching {@code laneId}.
     */
    @Override
    public void preemptForEmergency(long currentTick, String laneId) {
        LOG.info(String.format("[%s] Fixed controller preempted at tick %d for lane %s",
                controllerId, currentTick, laneId));

        // TODO: resolve laneId to the correct activeLaneIndex
        currentState  = SignalState.GREEN;
        phaseEndTick  = currentTick + fixedGreenDuration;
        totalPhaseTransitions++;
    }

    @Override
    public SignalState getCurrentState() {
        return currentState;
    }

    @Override
    public long getPhaseEndTick() {
        return phaseEndTick;
    }

    /** Always returns the same fixed value regardless of traffic conditions. */
    @Override
    public int getCurrentGreenDuration() {
        return fixedGreenDuration;
    }

    @Override
    public void reset() {
        currentState            = SignalState.RED;
        phaseEndTick            = 0;
        activeLaneIndex         = 0;
        totalPhaseTransitions   = 0;
    }

    // -------------------------------------------------------------------------
    // Internal transition logic
    // -------------------------------------------------------------------------

    /**
     * Advances the signal FSM by one state, setting a fixed duration for each phase.
     *
     * @param currentTick tick at which the transition occurs
     * @param lanes       lanes at this intersection (used to advance round-robin index)
     */
    private void transitionPhase(long currentTick, List<Lane> lanes) {
        SignalState nextState = currentState.next();
        totalPhaseTransitions++;

        switch (nextState) {
            case GREEN:
                // Advance to the next lane in round-robin order
                if (!lanes.isEmpty()) {
                    activeLaneIndex = (activeLaneIndex + 1) % lanes.size();
                }
                phaseEndTick = currentTick + fixedGreenDuration;

                LOG.fine(String.format("[%s] GREEN → lane index=%d, duration=%d ticks",
                        controllerId, activeLaneIndex, fixedGreenDuration));
                break;

            case YELLOW:
                phaseEndTick = currentTick + YELLOW_DURATION_TICKS;
                break;

            case RED:
                // RED acts as a brief hold before the next GREEN selection.
                // In a two-phase intersection the RED duration equals the opposing
                // direction's GREEN + YELLOW; here we use MIN_GREEN as a placeholder.
                phaseEndTick = currentTick + MIN_GREEN_TICKS;
                break;
        }

        currentState = nextState;
    }

    /**
     * Dequeues one vehicle per tick from the currently active lane.
     *
     * @param currentTick current tick for departure stamping
     * @param lanes       all lanes at this intersection
     */
    private void serveActiveLane(long currentTick, List<Lane> lanes) {
        if (lanes.isEmpty()) return;

        Lane active = lanes.get(activeLaneIndex % lanes.size());
        if (!active.isEmpty()) {
            Vehicle departed = active.removeVehicle(currentTick);
            LOG.finest(String.format("[%s] Departed: %s (waited %d ticks)",
                    controllerId, departed.getVehicleId(), departed.getWaitTime()));
        }
    }

    // -------------------------------------------------------------------------
    // Getters
    // -------------------------------------------------------------------------

    public String  getControllerId()         { return controllerId; }
    public int     getFixedGreenDuration()   { return fixedGreenDuration; }
    public long    getTotalPhaseTransitions(){ return totalPhaseTransitions; }

    @Override
    public String toString() {
        return String.format("FixedSignalSystem[%s, greenDuration=%d, state=%s]",
                controllerId, fixedGreenDuration, currentState);
    }
}
