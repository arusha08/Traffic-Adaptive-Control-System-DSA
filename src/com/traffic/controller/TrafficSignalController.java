package com.traffic.controller;

import com.traffic.model.Lane;
import com.traffic.model.Vehicle;

import java.util.List;

/**
 * Contract that every signal control algorithm must satisfy.
 *
 * The simulation engine calls {@link #onTick(long, List)} every tick.
 * Concrete implementations decide how long each GREEN phase lasts and
 * when to switch phases — the only behavioral difference between the
 * adaptive and fixed-timer strategies.
 *
 * <p>Separation of this interface from the simulation loop means both
 * controllers can be swapped in without changing any other code, enabling
 * a clean A/B comparison via {@code ComparisonEngine}.
 */
public interface TrafficSignalController {

    // -------------------------------------------------------------------------
    // Signal phase (FSM states)
    // -------------------------------------------------------------------------

    /**
     * The three phases of a traffic signal, in cycle order.
     * Each controller decides how long to stay in GREEN; YELLOW is fixed;
     * RED duration is implicitly determined by the other direction's cycle.
     */
    enum SignalState {
        GREEN,
        YELLOW,
        RED;

        /** Returns the next state in the standard cycle. */
        public SignalState next() {
            switch (this) {
                case GREEN:  return YELLOW;
                case YELLOW: return RED;
                case RED:    return GREEN;
                default:     throw new IllegalStateException("Unknown state: " + this);
            }
        }
    }

    // -------------------------------------------------------------------------
    // Core contract
    // -------------------------------------------------------------------------

    /**
     * Called once per simulation tick. The controller should:
     * <ol>
     *   <li>Check whether the current phase has expired.</li>
     *   <li>If yes, compute the duration of the next GREEN phase and transition.</li>
     *   <li>If the signal is GREEN, dequeue one vehicle per active lane.</li>
     * </ol>
     *
     * @param currentTick the current simulation tick
     * @param lanes       all lanes governed by this controller
     */
    void onTick(long currentTick, List<Lane> lanes);

    /**
     * Forces an immediate transition to GREEN, bypassing the normal phase timer.
     * Called by {@code EmergencyDispatcher} when a high-priority vehicle is detected.
     *
     * @param currentTick the tick at which preemption is triggered
     * @param laneId      the lane that must receive the green corridor
     */
    void preemptForEmergency(long currentTick, String laneId);

    /**
     * Returns the current signal state.
     *
     * @return one of {@link SignalState#GREEN}, {@link SignalState#YELLOW}, {@link SignalState#RED}
     */
    SignalState getCurrentState();

    /**
     * Returns the tick at which the current phase will end.
     * Useful for the simulation engine to schedule the next transition event.
     *
     * @return absolute tick value for end of current phase
     */
    long getPhaseEndTick();

    /**
     * Returns the computed GREEN duration for the current (or most recent) cycle.
     * For fixed controllers this is always the configured constant;
     * for adaptive controllers it varies each cycle.
     *
     * @return GREEN duration in ticks
     */
    int getCurrentGreenDuration();

    /**
     * Resets the controller to its initial state.
     * Used by {@code ComparisonEngine} when re-running the simulation with fresh data.
     */
    void reset();

    // -------------------------------------------------------------------------
    // Constants shared by all implementations
    // -------------------------------------------------------------------------

    /** Minimum allowable GREEN duration (ticks). Prevents starvation of cross traffic. */
    int MIN_GREEN_TICKS = 10;

    /** Maximum allowable GREEN duration (ticks). Prevents indefinite GREEN. */
    int MAX_GREEN_TICKS = 120;

    /** Fixed YELLOW phase duration (ticks). Same for all strategies. */
    int YELLOW_DURATION_TICKS = 5;
}
