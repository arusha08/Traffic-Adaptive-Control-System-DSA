package com.traffic.graph;

import com.traffic.model.Intersection;
import com.traffic.model.Road;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * Graph-based model of the road network.
 *
 * <h2>Data Structure</h2>
 * An adjacency list built as {@code Map<Integer, List<Road>>} where the key is
 * the source intersection ID and the value is the list of outgoing roads.
 * This gives O(1) lookup of all roads leaving a given intersection — the access
 * pattern needed by Dijkstra's relaxation step.
 *
 * <pre>
 *   adjacencyList:
 *     0 → [ Road(0→1, t=5), Road(0→2, t=10) ]
 *     1 → [ Road(1→3, t=4) ]
 *     2 → [ Road(2→3, t=2) ]
 *     3 → []
 * </pre>
 *
 * <h2>Dijkstra's Algorithm</h2>
 * Uses a {@link PriorityQueue} of {@code (distance, nodeId)} pairs (min-heap on
 * distance) to always expand the nearest unvisited node.  Edge weights are the
 * road's {@code effectiveWeight}, which increases with congestion, so emergency
 * vehicles are automatically routed away from congested roads.
 */
public class TrafficGraph {

    // =========================================================================
    // Inner helper — Dijkstra priority queue entry
    // =========================================================================

    /**
     * Entry held in the Dijkstra priority queue.
     * Comparable on distance so the min-heap always yields the closest node.
     */
    private static class DijkstraEntry implements Comparable<DijkstraEntry> {
        final int    nodeId;
        final double distance;

        DijkstraEntry(int nodeId, double distance) {
            this.nodeId   = nodeId;
            this.distance = distance;
        }

        @Override
        public int compareTo(DijkstraEntry other) {
            return Double.compare(this.distance, other.distance);
        }
    }

    // =========================================================================
    // Fields
    // =========================================================================

    /** All intersection nodes, keyed by intersection ID. */
    private final Map<Integer, Intersection> intersections;

    /**
     * Adjacency list: source ID → list of outgoing Road edges.
     * Parallel to {@code intersections} — every ID that appears as a key
     * in {@code intersections} also appears here (possibly with an empty list).
     */
    private final Map<Integer, List<Road>> adjacencyList;

    // =========================================================================
    // Constructor
    // =========================================================================

    /** Creates an empty TrafficGraph. */
    public TrafficGraph() {
        this.intersections  = new HashMap<>();
        this.adjacencyList  = new HashMap<>();
    }

    // =========================================================================
    // Graph construction
    // =========================================================================

    /**
     * Adds an intersection node to the graph.
     *
     * <p>If an intersection with the same ID already exists it is silently
     * replaced (useful for re-loading a configuration).
     *
     * @param intersection the node to add
     */
    public void addIntersection(Intersection intersection) {
        if (intersection == null) return;
        int id = intersection.getId();
        intersections.put(id, intersection);
        // Ensure the adjacency list has an entry even if no roads are added yet
        adjacencyList.putIfAbsent(id, new ArrayList<>());
    }

    /**
     * Adds a directed road edge from one intersection to another.
     *
     * <p>Both the source and destination intersections must already be present
     * in the graph; if either is missing the road is rejected with a warning.
     *
     * @param road the directed edge to add
     */
    public void addRoad(Road road) {
        if (road == null) return;
        if (!intersections.containsKey(road.getFromId())) {
            System.err.printf("[TrafficGraph] Cannot add road '%s': source %d not found%n",
                    road.getName(), road.getFromId());
            return;
        }
        if (!intersections.containsKey(road.getToId())) {
            System.err.printf("[TrafficGraph] Cannot add road '%s': destination %d not found%n",
                    road.getName(), road.getToId());
            return;
        }
        adjacencyList.get(road.getFromId()).add(road);
    }

    /**
     * Convenience: adds a bidirectional (undirected) road between two intersections.
     * Creates two directed Road objects with the same base travel time.
     *
     * @param fromId         first intersection ID
     * @param toId           second intersection ID
     * @param baseTravelTime free-flow travel time for both directions
     * @param name           base name — " Fwd" and " Rev" suffixes are appended
     */
    public void addBidirectionalRoad(int fromId, int toId, int baseTravelTime, String name) {
        addRoad(new Road(fromId, toId, baseTravelTime, name + " Fwd"));
        addRoad(new Road(toId, fromId, baseTravelTime, name + " Rev"));
    }

    // =========================================================================
    // Dynamic updates
    // =========================================================================

    /**
     * Updates the congestion factor on all outgoing roads from an intersection.
     *
     * <p>The factor is derived from the intersection's current average lane
     * fill ratio so that heavily queued intersections impose higher edge weights
     * in future Dijkstra queries (emergency vehicles route around them).
     *
     * @param intersectionId the node whose outgoing edges should be updated
     */
    public void updateCongestion(int intersectionId) {
        Intersection node = intersections.get(intersectionId);
        if (node == null) return;

        // Refresh the node's own congestion score from its lanes
        node.refreshCongestion();
        double congestion = node.getCongestionLevel();

        // Apply that score as a congestion factor on every outgoing road
        List<Road> outgoing = adjacencyList.getOrDefault(intersectionId, Collections.emptyList());
        for (Road road : outgoing) {
            road.setCongestionFactor(congestion);
        }
    }

    /**
     * Refreshes congestion for every intersection in the graph.
     * Called by the simulation engine at the end of each tick.
     */
    public void updateAllCongestion() {
        for (int id : intersections.keySet()) {
            updateCongestion(id);
        }
    }

    // =========================================================================
    // Dijkstra's shortest path
    // =========================================================================

    /**
     * Finds the shortest (least-congestion-weighted) path between two
     * intersections using Dijkstra's algorithm.
     *
     * <h3>Algorithm steps</h3>
     * <ol>
     *   <li>Initialise all distances to {@code Double.MAX_VALUE}; source = 0.</li>
     *   <li>Push {@code (0.0, sourceId)} onto a min-heap {@link PriorityQueue}.</li>
     *   <li>While the heap is non-empty:
     *     <ul>
     *       <li>Poll the entry with the smallest distance.</li>
     *       <li>Skip if this node was already finalised (visited).</li>
     *       <li>For each outgoing road, compute tentative distance =
     *           {@code dist[current] + road.getEffectiveWeight()}.</li>
     *       <li>If tentative &lt; {@code dist[neighbour]}, update and push.</li>
     *     </ul>
     *   </li>
     *   <li>Reconstruct path by walking the {@code prev} map from target to source.</li>
     * </ol>
     *
     * <p>Time complexity: O((V + E) log V) where V = intersections, E = roads.
     *
     * @param sourceId source intersection ID
     * @param targetId target intersection ID
     * @return {@link ShortestPath} containing the ordered list of intersection IDs
     *         and total cost, or an empty result if no path exists
     */
    public ShortestPath dijkstra(int sourceId, int targetId) {

        if (!intersections.containsKey(sourceId) || !intersections.containsKey(targetId)) {
            return ShortestPath.noPath(sourceId, targetId);
        }

        // Distance table: nodeId → best known distance from source
        Map<Integer, Double> dist = new HashMap<>();
        // Predecessor table: nodeId → which node we came from
        Map<Integer, Integer> prev = new HashMap<>();
        // Visited set — once a node is popped and processed, never process again
        java.util.Set<Integer> visited = new java.util.HashSet<>();

        // Initialise all distances to infinity
        for (int id : intersections.keySet()) {
            dist.put(id, Double.MAX_VALUE);
        }
        dist.put(sourceId, 0.0);

        // Min-heap on effective distance
        PriorityQueue<DijkstraEntry> heap = new PriorityQueue<>();
        heap.offer(new DijkstraEntry(sourceId, 0.0));

        while (!heap.isEmpty()) {
            DijkstraEntry current = heap.poll();
            int u = current.nodeId;

            // Skip stale entries (a shorter path was already found)
            if (visited.contains(u)) continue;
            visited.add(u);

            // Early exit — we've found the shortest path to the target
            if (u == targetId) break;

            // Relax all outgoing edges from u
            for (Road road : adjacencyList.getOrDefault(u, Collections.emptyList())) {
                int    v           = road.getToId();
                double tentative   = dist.get(u) + road.getEffectiveWeight();

                if (tentative < dist.getOrDefault(v, Double.MAX_VALUE)) {
                    dist.put(v, tentative);
                    prev.put(v, u);
                    heap.offer(new DijkstraEntry(v, tentative));
                }
            }
        }

        // No path found
        if (dist.get(targetId) == Double.MAX_VALUE) {
            return ShortestPath.noPath(sourceId, targetId);
        }

        // Reconstruct path: walk prev[] from target back to source
        List<Integer> path = new ArrayList<>();
        for (Integer node = targetId; node != null; node = prev.get(node)) {
            path.add(node);
        }
        Collections.reverse(path);

        return new ShortestPath(path, dist.get(targetId));
    }

    // =========================================================================
    // Display
    // =========================================================================

    /**
     * Prints the complete graph structure to {@code System.out}.
     * Useful for debugging and the project demo.
     */
    public void displayGraph() {
        System.out.println("\n" + "=".repeat(60));
        System.out.println("  TRAFFIC NETWORK GRAPH");
        System.out.println("=".repeat(60));
        System.out.printf("  Intersections : %d%n", intersections.size());
        int totalRoads = adjacencyList.values().stream().mapToInt(List::size).sum();
        System.out.printf("  Road segments : %d%n%n", totalRoads);

        // Sort by ID for consistent output
        List<Integer> sortedIds = new ArrayList<>(intersections.keySet());
        Collections.sort(sortedIds);

        for (int id : sortedIds) {
            Intersection node = intersections.get(id);
            System.out.printf("  [%d] %s  (congestion=%.0f%%, lanes=%d)%n",
                    id, node.getName(),
                    node.getCongestionLevel() * 100,
                    node.getLanes().size());

            List<Road> roads = adjacencyList.getOrDefault(id, Collections.emptyList());
            if (roads.isEmpty()) {
                System.out.println("       └─ (no outgoing roads)");
            } else {
                for (int i = 0; i < roads.size(); i++) {
                    Road r = roads.get(i);
                    String prefix = (i == roads.size() - 1) ? "       └─ " : "       ├─ ";
                    System.out.printf("%s→ [%d] %-22s  base=%2d  factor=%.2f  eff=%.1f%n",
                            prefix,
                            r.getToId(),
                            r.getName(),
                            r.getBaseTravelTime(),
                            r.getCongestionFactor(),
                            r.getEffectiveWeight());
                }
            }
            System.out.println();
        }
        System.out.println("=".repeat(60));
    }

    // =========================================================================
    // Accessors
    // =========================================================================

    /** Returns the intersection with the given ID, or {@code null} if absent. */
    public Intersection getIntersection(int id) {
        return intersections.get(id);
    }

    /** Returns all intersections in the graph (unmodifiable). */
    public Map<Integer, Intersection> getIntersections() {
        return Collections.unmodifiableMap(intersections);
    }

    /** Returns all outgoing roads from the given intersection ID. */
    public List<Road> getRoadsFrom(int intersectionId) {
        return Collections.unmodifiableList(
                adjacencyList.getOrDefault(intersectionId, Collections.emptyList()));
    }

    /** Returns the total number of intersection nodes. */
    public int nodeCount() { return intersections.size(); }

    /** Returns the total number of directed road edges. */
    public int edgeCount() {
        return adjacencyList.values().stream().mapToInt(List::size).sum();
    }
}
