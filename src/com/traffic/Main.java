package com.traffic;

import com.traffic.controller.AdaptiveSignalSystem;
import com.traffic.controller.FixedSignalSystem;
import com.traffic.graph.ShortestPath;
import com.traffic.graph.TrafficGraph;
import com.traffic.model.Intersection;
import com.traffic.model.Lane;
import com.traffic.model.Road;
import com.traffic.simulation.ComparisonEngine;
import com.traffic.simulation.SimulationStats;
import com.traffic.simulation.TrafficSimulator;

import java.util.Arrays;
import java.util.List;

/**
 * Entry point for the Smart Adaptive Traffic Signal System.
 *
 * <h2>What this program demonstrates</h2>
 * <ol>
 *   <li>A graph-based road network (4 intersections, 6 directed roads)</li>
 *   <li>Dijkstra's shortest path with congestion-weighted edges</li>
 *   <li>Adaptive signal control — GREEN duration scales with queue depth</li>
 *   <li>Fixed-timer signal control — constant 30-tick GREEN phases</li>
 *   <li>Emergency vehicle PriorityQueue preemption (ambulance priority)</li>
 *   <li>Side-by-side performance comparison</li>
 * </ol>
 *
 * <h2>Road network layout</h2>
 * <pre>
 *    [0] City Center ──(5)──► [1] North Gate ──(4)──► [3] East Hub
 *         │                        │                       ▲
 *        (10)                     (3)                      │
 *         ▼                        ▼                      (2)
 *    [2] West End  ──────────────────────────────────────►
 *
 *   (Numbers in parentheses = base travel time)
 * </pre>
 *
 * Run:  javac -d out src/...  &&  java -cp out com.traffic.Main
 */
public class Main {

    // =========================================================================
    // Simulation settings
    // =========================================================================

    /** Total ticks per simulation run. 300 ticks ≈ 5 simulated minutes. */
    private static final int TOTAL_TICKS = 300;

    /** Number of lanes per intersection. */
    private static final int LANES_PER_INTERSECTION = 2;

    /** Max vehicles each lane can hold simultaneously. */
    private static final int LANE_CAPACITY = 15;

    // =========================================================================
    // Main
    // =========================================================================

    public static void main(String[] args) {

        printSystemHeader();

        // ------------------------------------------------------------------
        // STEP 1 — Build the road network graph
        // ------------------------------------------------------------------
        System.out.println("\n[1] Building traffic network graph...");
        TrafficGraph graph = buildGraph();
        graph.displayGraph();

        // ------------------------------------------------------------------
        // STEP 2 — Demonstrate Dijkstra shortest path
        // ------------------------------------------------------------------
        System.out.println("\n[2] Dijkstra shortest-path demo...");
        demonstrateDijkstra(graph);

        // ------------------------------------------------------------------
        // STEP 3 — Create intersections with lanes
        // ------------------------------------------------------------------
        System.out.println("\n[3] Creating intersection lanes...");
        List<Intersection> intersections = buildIntersections(graph);
        printIntersectionSummary(intersections);

        // ------------------------------------------------------------------
        // STEP 4 — Run ADAPTIVE simulation
        // ------------------------------------------------------------------
        System.out.println("\n[4] Running ADAPTIVE signal simulation...");
        AdaptiveSignalSystem adaptiveController =
                new AdaptiveSignalSystem("adaptive-ctrl");

        TrafficSimulator adaptiveSim = new TrafficSimulator(
                "ADAPTIVE", graph, intersections, adaptiveController);

        SimulationStats adaptiveStats = adaptiveSim.run(TOTAL_TICKS);

        // Reset lane queues between runs so both see the same scenario
        resetLanes(intersections);

        // ------------------------------------------------------------------
        // STEP 5 — Run FIXED TIMER simulation
        // ------------------------------------------------------------------
        System.out.println("\n[5] Running FIXED TIMER signal simulation...");
        FixedSignalSystem fixedController =
                new FixedSignalSystem("fixed-ctrl", 30);

        TrafficSimulator fixedSim = new TrafficSimulator(
                "FIXED", graph, intersections, fixedController);

        SimulationStats fixedStats = fixedSim.run(TOTAL_TICKS);

        // ------------------------------------------------------------------
        // STEP 6 — Performance comparison report
        // ------------------------------------------------------------------
        System.out.println("\n[6] Generating performance comparison...");
        ComparisonEngine.compare(adaptiveStats, fixedStats);
    }

    // =========================================================================
    // Graph construction
    // =========================================================================

    /**
     * Builds and returns the 4-intersection road network.
     *
     * Intersections:
     *   0 = City Center (high traffic)
     *   1 = North Gate
     *   2 = West End
     *   3 = East Hub
     *
     * @return fully constructed {@link TrafficGraph}
     */
    private static TrafficGraph buildGraph() {
        TrafficGraph graph = new TrafficGraph();

        // --- Nodes ---
        graph.addIntersection(new Intersection(0, "City Center"));
        graph.addIntersection(new Intersection(1, "North Gate"));
        graph.addIntersection(new Intersection(2, "West End"));
        graph.addIntersection(new Intersection(3, "East Hub"));

        // --- Directed edges (Roads) ---
        // format: addRoad(new Road(fromId, toId, baseTravelTime, name))
        graph.addRoad(new Road(0, 1,  5, "City Center → North Gate"));
        graph.addRoad(new Road(0, 2, 10, "City Center → West End"));
        graph.addRoad(new Road(1, 3,  4, "North Gate  → East Hub"));
        graph.addRoad(new Road(1, 2,  3, "North Gate  → West End"));
        graph.addRoad(new Road(2, 3,  2, "West End    → East Hub"));
        graph.addRoad(new Road(3, 0,  6, "East Hub    → City Center"));   // return route

        return graph;
    }

    // =========================================================================
    // Dijkstra demo
    // =========================================================================

    /**
     * Runs three sample Dijkstra queries and prints results to console.
     *
     * @param graph the road network to query
     */
    private static void demonstrateDijkstra(TrafficGraph graph) {

        int[][] queries = { {0, 3}, {0, 2}, {3, 0} };
        String[] labels = {
            "City Center → East Hub  (shortest path?)",
            "City Center → West End  (direct vs via North Gate?)",
            "East Hub    → City Center (only one route)"
        };

        System.out.println();
        for (int i = 0; i < queries.length; i++) {
            int src = queries[i][0], dst = queries[i][1];
            ShortestPath result = graph.dijkstra(src, dst);
            System.out.printf("  Query: %s%n", labels[i]);
            System.out.printf("  Path : %s%n%n", result.format(graph));
        }

        // Apply some artificial congestion to show effect on routing
        System.out.println("  [Applying congestion to North Gate (id=1)...]");
        graph.getIntersection(1).setCongestionLevel(0.90);
        graph.updateCongestion(1);

        ShortestPath congested = graph.dijkstra(0, 3);
        System.out.printf("  City Center → East Hub (with North Gate congested):%n");
        System.out.printf("  Path : %s%n", congested.format(graph));
        System.out.println("  (Dijkstra now avoids North Gate — routes via West End)");

        // Reset congestion for clean simulation start
        graph.getIntersection(1).setCongestionLevel(0.0);
        graph.updateCongestion(1);
    }

    // =========================================================================
    // Intersection + Lane setup
    // =========================================================================

    /**
     * Attaches lanes to each intersection node in the graph.
     * Each intersection gets {@link #LANES_PER_INTERSECTION} lanes
     * named by direction (N-Bound, S-Bound, E-Bound, W-Bound).
     *
     * @param graph the road network (intersections already added)
     * @return ordered list of intersections with lanes populated
     */
    private static List<Intersection> buildIntersections(TrafficGraph graph) {

        String[][] laneDirections = {
            { "N-Bound", "S-Bound" },   // intersection 0
            { "E-Bound", "W-Bound" },   // intersection 1
            { "N-Bound", "E-Bound" },   // intersection 2
            { "S-Bound", "W-Bound" }    // intersection 3
        };

        for (int interId = 0; interId < 4; interId++) {
            Intersection inter = graph.getIntersection(interId);
            for (int l = 0; l < LANES_PER_INTERSECTION; l++) {
                String laneId = "I" + interId + "-" + laneDirections[interId][l];
                inter.addLane(new Lane(laneId, LANE_CAPACITY));
            }
        }

        return Arrays.asList(
            graph.getIntersection(0),
            graph.getIntersection(1),
            graph.getIntersection(2),
            graph.getIntersection(3)
        );
    }

    /**
     * Clears all lane queues between simulation runs so both the adaptive
     * and fixed simulations start from the same empty-lane state.
     *
     * @param intersections intersections whose lanes should be cleared
     */
    private static void resetLanes(List<Intersection> intersections) {
        for (Intersection inter : intersections) {
            for (Lane lane : inter.getLanes()) {
                lane.clear();
            }
        }
        System.out.println("  [Lanes reset for fresh run]");
    }

    // =========================================================================
    // Console display helpers
    // =========================================================================

    private static void printSystemHeader() {
        System.out.println("=".repeat(60));
        System.out.println("   SMART ADAPTIVE TRAFFIC SIGNAL SYSTEM");
        System.out.println("   Data Structures & Algorithms — Java");
        System.out.println("=".repeat(60));
        System.out.println("   Data structures used:");
        System.out.println("   • Queue       — Lane vehicle management (FIFO)");
        System.out.println("   • PriorityQueue — Emergency vehicle ordering");
        System.out.println("   • Graph (adj. list) — Road network");
        System.out.println("   • Dijkstra    — Shortest path routing");
        System.out.println("=".repeat(60));
    }

    private static void printIntersectionSummary(List<Intersection> intersections) {
        System.out.println();
        for (Intersection inter : intersections) {
            System.out.printf("  %s%n", inter);
            for (Lane lane : inter.getLanes()) {
                System.out.printf("    └─ %s%n", lane);
            }
        }
    }
}
