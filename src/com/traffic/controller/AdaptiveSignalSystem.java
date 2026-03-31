package com.traffic.controller;

import com.traffic.model.Lane;
import com.traffic.model.Vehicle;

import java.util.*;
import java.util.logging.Logger;

/**
 * Adaptive traffic signal controller.
 *
 * Instead of using a fixed GREEN duration, this controller computes a score
 * for each lane on every cycle using:
 *
 * <pre>
 *   score = α × queueDepth + β × maxWaitTime
 * </pre>
 *
 * The phase with the highest cumulative score across its lanes wins the next
 * GREEN, and the GREEN duration is scaled proportionally to that score,
 * clamped between {@link TrafficSignalController#MIN_GREEN_TICKS} and
 * {@link TrafficSignalController#MAX_GREEN_TICKS}.
 *
 * <p><b>Emergency preemption:</b> when {@link #preemptForEmergency} is called,
 * the current phase is immediately terminated and the requested lane's phase
 * receives a full-length GREEN regardless of its score.
 */
public class AdaptiveSignalSystem implements TrafficSignalController {

    private static final Logger LOG = Logger.getLogger(AdaptiveSignalSystem.class.getName());

    // -------------------------------------------------------------------------
    // Tuning parameters
    // -------------------------------------------------------------------------

    /** Weight applied to queue depth in the scoring function. */
    private static final double ALPHA = 1.5;

    /** Weight applied to maximum wait time in the scoring function. */
    private static final double BETA = 2.0;

    /** Scale factor: converts raw score into GREEN ticks. */
    private static final double SCORE_SCALE = 0.8;

    // -------------------------------------------------------------------------
    // State
    // -------------------------------------------------------------------------

    /** Unique identifier for this controller (maps to an intersection). */
    private final String controllerId;

    /** Current FSM state of the signal. */
    private SignalState currentState;

    /** Absolute tick at which the current phase expires. */
    private long phaseEndTick;

    /** The GREEN duration computed at the start of the current cycle. */
    private int currentGreenDuration;

    /**
     * Tracks which lane is currently receiving GREEN.
     * In a two-phase system this alternates between two directions.
     */
    private String activeLaneId;

    /** History of GREEN durations for diagnostics and reporting. */
    private final List<Integer> greenDurationHistory;

    // -------------------------------------------------------------------------
    // Constructor
    // -------------------------------------------------------------------------

    /**
     * Creates a new AdaptiveSignalSystem.
     *
     * @param controllerId identifier matching the intersection this governs
     */
    public AdaptiveSignalSystem(String controllerId) {
        this.controllerId        = controllerId;
        this.currentState        = SignalState.RED;
        this.phaseEndTick        = 0;
        this.currentGreenDuration = MIN_GREEN_TICKS;
        this.activeLaneId        = null;
        this.greenDurationHistory = new ArrayList<>();
    }

    // -------------------------------------------------------------------------
    // TrafficSignalController implementation
    // -------------------------------------------------------------------------

    /**
     * {@inheritDoc}
     *
     * On each tick:
     * <ol>
     *   <li>If the current phase has not expired, dequeue vehicles if GREEN.</li>
     *   <li>If the phase has expired, score all lanes, select the highest-scoring
     *       lane, compute GREEN duration, and transition to the next state.</li>
     * </ol>
     */
    @Override
    public void onTick(long currentTick, List<Lane> lanes) {
        if (currentTick < phaseEndTick) {
            // Phase still active — serve vehicles if we are GREEN
            if (currentState == SignalState.GREEN) {
                serveActiveLane(currentTick, lanes);
            }
            return;
        }

        // Phase expired — transition FSM
        transitionPhase(currentTick, lanes);
    }

    /**
     * {@inheritDoc}
     *
     * Immediately ends the current phase and grants GREEN to the lane
     * associated with the given {@code laneId} for a full MAX_GREEN_TICKS.
     */
    @Override
    public void preemptForEmergency(long currentTick, String laneId) {
        LOG.info(String.format("[%s] Emergency preemption at tick %d for lane %s",
                controllerId, currentTick, laneId));

        activeLaneId         = laneId;
        currentState         = SignalState.GREEN;
        currentGreenDuration = MAX_GREEN_TICKS;
        phaseEndTick         = currentTick + MAX_GREEN_TICKS;
    }

    @Override
    public SignalState getCurrentState() {
        return currentState;
    }

    @Override
    public long getPhaseEndTick() {
        return phaseEndTick;
    }

    @Override
    public int getCurrentGreenDuration() {
        return currentGreenDuration;
    }

    @Override
    public void reset() {
        currentState         = SignalState.RED;
        phaseEndTick         = 0;
        currentGreenDuration = MIN_GREEN_TICKS;
        activeLaneId         = null;
        greenDurationHistory.clear();
    }

    // -------------------------------------------------------------------------
    // Core adaptive logic
    // -------------------------------------------------------------------------

    /**
     * Scores every lane and selects the phase (lane) that should receive GREEN next.
     * Then transitions the FSM to the appropriate next state.
     *
     * @param currentTick current simulation tick
     * @param lanes       all lanes at this intersection
     */
    private void transitionPhase(long currentTick, List<Lane> lanes) {
        SignalState nextState = currentState.next();

        switch (nextState) {
            case GREEN:
                Lane bestLane = selectBestLane(currentTick, lanes);
                if (bestLane != null) {
                    activeLaneId         = bestLane.getLaneId();
                    currentGreenDuration = computeGreenDuration(currentTick, bestLane);
                    phaseEndTick         = currentTick + currentGreenDuration;
                    greenDurationHistory.add(currentGreenDuration);

                    LOG.fine(String.format(
                        "[%s] GREEN → lane=%s, duration=%d ticks",
                        controllerId, activeLaneId, currentGreenDuration));
                }
                break;

            case YELLOW:
                phaseEndTick = currentTick + YELLOW_DURATION_TICKS;
                break;

            case RED:
                // RED duration is managed by the opposite phase's GREEN — 
                // set a short holding duration here; the next GREEN computation
                // will naturally take over on the following transition.
                phaseEndTick = currentTick + MIN_GREEN_TICKS;
                break;
        }

        currentState = nextState;
    }

    /**
     * Selects the lane with the highest congestion score.
     *
     * <pre>
     *   score = α × queue.size() + β × lane.getMaxWaitTime(tick)
     * </pre>
     *
     * @param currentTick tick used to compute wait times
     * @param lanes       candidate lanes
     * @return the highest-scoring lane, or {@code null} if all lanes are empty
     */
    private Lane selectBestLane(long currentTick, List<Lane> lanes) {
        Lane bestLane  = null;
        double bestScore = -1;

        for (Lane lane : lanes) {
            if (lane.isEmpty()) continue;

            double score = (ALPHA * lane.size())
                         + (BETA  * lane.getMaxWaitTime(currentTick));

            if (score > bestScore) {
                bestScore = score;
                bestLane  = lane;
            }
        }

        return bestLane;
    }

    /**
     * Computes how many ticks the GREEN phase should last for the given lane.
     *
     * The raw score is scaled by {@code SCORE_SCALE} and then clamped to
     * [{@link #MIN_GREEN_TICKS}, {@link #MAX_GREEN_TICKS}].
     *
     * @param currentTick tick used to compute wait times
     * @param lane        the lane about to receive GREEN
     * @return GREEN duration in ticks
     */
    private int computeGreenDuration(long currentTick, Lane lane) {
        double rawScore = (ALPHA * lane.size())
                        + (BETA  * lane.getMaxWaitTime(currentTick));

        int duration = (int) Math.round(rawScore * SCORE_SCALE);
        return Math.max(MIN_GREEN_TICKS, Math.min(MAX_GREEN_TICKS, duration));
    }

    /**
     * Dequeues one vehicle from the currently active lane per tick while GREEN.
     *
     * @param currentTick current simulation tick
     * @param lanes       all lanes at this intersection
     */
    private void serveActiveLane(long currentTick, List<Lane> lanes) {
        if (activeLaneId == null) return;

        for (Lane lane : lanes) {
            if (lane.getLaneId().equals(activeLaneId) && !lane.isEmpty()) {
                Vehicle departed = lane.removeVehicle(currentTick);
                LOG.finest(String.format("[%s] Departed: %s (waited %d ticks)",
                        controllerId, departed.getVehicleId(), departed.getWaitTime()));
                break;
            }
        }
    }

    // -------------------------------------------------------------------------
    // Diagnostics
    // -------------------------------------------------------------------------

    /**
     * Returns the average GREEN duration across all cycles in this run.
     * Useful for comparing against the fixed-timer baseline.
     *
     * @return average GREEN ticks, or 0.0 if no cycles have completed
     */
    public double getAverageGreenDuration() {
        if (greenDurationHistory.isEmpty()) return 0.0;
        return greenDurationHistory.stream()
                .mapToInt(Integer::intValue)
                .average()
                .orElse(0.0);
    }

    /** Returns an unmodifiable view of the GREEN duration history. */
    public List<Integer> getGreenDurationHistory() {
        return Collections.unmodifiableList(greenDurationHistory);
    }

    @Override
    public String toString() {
        return String.format("AdaptiveSignalSystem[%s, state=%s, phaseEnds=%d]",
                controllerId, currentState, phaseEndTick);
    }
}
