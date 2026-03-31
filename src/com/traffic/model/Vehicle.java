package com.traffic.model;

/**
 * Represents a vehicle in the traffic simulation.
 *
 * Each vehicle has a type (which determines its priority), a unique ID,
 * and timestamps for tracking how long it has been waiting in a lane.
 */
public class Vehicle implements Comparable<Vehicle> {

    // -------------------------------------------------------------------------
    // Enums
    // -------------------------------------------------------------------------

    /**
     * The type of vehicle. Emergency types carry higher priority values,
     * which are used by the PriorityQueue in EmergencyDispatcher.
     *
     * Priority scale: higher number = higher urgency.
     */
    public enum VehicleType {
        CAR(0),
        BUS(1),
        POLICE(2),
        FIRE_TRUCK(3),
        AMBULANCE(4);

        private final int priority;

        VehicleType(int priority) {
            this.priority = priority;
        }

        public int getPriority() {
            return priority;
        }

        /** Returns true if this vehicle type is an emergency responder. */
        public boolean isEmergency() {
            return this == AMBULANCE || this == FIRE_TRUCK || this == POLICE;
        }
    }

    // -------------------------------------------------------------------------
    // Fields
    // -------------------------------------------------------------------------

    /** Unique identifier for this vehicle. */
    private final String vehicleId;

    /** The type (and implicitly, priority) of this vehicle. */
    private final VehicleType type;

    /** Simulation tick at which this vehicle entered the lane queue. */
    private final long arrivalTick;

    /** Simulation tick at which this vehicle departed (0 if still waiting). */
    private long departureTick;

    // -------------------------------------------------------------------------
    // Constructor
    // -------------------------------------------------------------------------

    /**
     * Creates a new Vehicle.
     *
     * @param vehicleId   unique identifier
     * @param type        the vehicle type
     * @param arrivalTick the simulation tick when this vehicle arrived
     */
    public Vehicle(String vehicleId, VehicleType type, long arrivalTick) {
        this.vehicleId    = vehicleId;
        this.type         = type;
        this.arrivalTick  = arrivalTick;
        this.departureTick = 0;
    }

    // -------------------------------------------------------------------------
    // Business logic
    // -------------------------------------------------------------------------

    /**
     * Records the tick at which this vehicle departed its lane.
     *
     * @param tick the current simulation tick
     */
    public void depart(long tick) {
        this.departureTick = tick;
    }

    /**
     * Returns how many ticks this vehicle waited in the queue.
     * Returns 0 if the vehicle has not yet departed.
     *
     * @return wait time in ticks
     */
    public long getWaitTime() {
        if (departureTick == 0) return 0;
        return departureTick - arrivalTick;
    }

    /**
     * Compares vehicles by priority descending, then by arrival tick ascending.
     * Used by PriorityQueue so higher-urgency vehicles are polled first;
     * ties are broken by FIFO order.
     */
    @Override
    public int compareTo(Vehicle other) {
        int priorityDiff = Integer.compare(other.type.getPriority(), this.type.getPriority());
        if (priorityDiff != 0) return priorityDiff;
        return Long.compare(this.arrivalTick, other.arrivalTick);
    }

    // -------------------------------------------------------------------------
    // Getters
    // -------------------------------------------------------------------------

    public String getVehicleId()    { return vehicleId; }
    public VehicleType getType()    { return type; }
    public long getArrivalTick()    { return arrivalTick; }
    public long getDepartureTick()  { return departureTick; }

    @Override
    public String toString() {
        return String.format("Vehicle[%s, type=%s, arrived=%d]",
                vehicleId, type, arrivalTick);
    }
}
