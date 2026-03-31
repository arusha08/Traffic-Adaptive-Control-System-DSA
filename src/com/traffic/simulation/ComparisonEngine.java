package com.traffic.simulation;

/**
 * Runs both signal systems against the same traffic scenario and
 * prints a formatted side-by-side performance comparison.
 *
 * Usage:
 * <pre>
 *   SimulationStats adaptive = adaptiveSimulator.run(TOTAL_TICKS);
 *   SimulationStats fixed    = fixedSimulator.run(TOTAL_TICKS);
 *   ComparisonEngine.compare(adaptive, fixed);
 * </pre>
 */
public class ComparisonEngine {

    // No instance state needed — all methods are static utility methods.
    private ComparisonEngine() {}

    // =========================================================================
    // Main comparison report
    // =========================================================================

    /**
     * Prints a detailed side-by-side comparison of two simulation runs.
     *
     * @param adaptive stats from the adaptive signal run
     * @param fixed    stats from the fixed-timer run
     */
    public static void compare(SimulationStats adaptive, SimulationStats fixed) {
        System.out.println("\n");
        printBanner("PERFORMANCE COMPARISON REPORT");

        printSectionHeader("1. THROUGHPUT");
        printRow("Vehicles generated",
                adaptive.getVehiclesGenerated(),
                fixed.getVehiclesGenerated());
        printRow("Vehicles processed",
                adaptive.getVehiclesProcessed(),
                fixed.getVehiclesProcessed());
        printRowDouble("Throughput (vehicles/100 ticks)",
                adaptive.throughput(),
                fixed.throughput(),
                "%.2f");
        int processedDelta = adaptive.getVehiclesProcessed() - fixed.getVehiclesProcessed();
        printWinner("Throughput winner",
                processedDelta > 0 ? adaptive.getSystemLabel()
              : processedDelta < 0 ? fixed.getSystemLabel()
              : "TIE");

        printSectionHeader("2. AVERAGE WAITING TIME");
        printRowDouble("Avg wait time (ticks)",
                adaptive.averageWaitTime(),
                fixed.averageWaitTime(),
                "%.2f");
        printRowDouble("Max wait time (ticks)",
                adaptive.maxWaitTime(),
                fixed.maxWaitTime(),
                "%.0f");
        double waitImprovement = percentImprovement(
                fixed.averageWaitTime(), adaptive.averageWaitTime());
        System.out.printf("  %-38s %s%n",
                "Wait-time improvement (adaptive vs fixed):",
                formatImprovement(waitImprovement));
        double waitWinner = adaptive.averageWaitTime() - fixed.averageWaitTime();
        printWinner("Wait time winner",
                waitWinner < 0 ? adaptive.getSystemLabel()
              : waitWinner > 0 ? fixed.getSystemLabel()
              : "TIE");

        printSectionHeader("3. EMERGENCY VEHICLE HANDLING");
        printRowDouble("Avg emergency response (ticks)",
                adaptive.averageEmergencyResponseTime(),
                fixed.averageEmergencyResponseTime(),
                "%.2f");
        printRow("Emergency preemptions issued",
                adaptive.getEmergencyPreemptions(),
                fixed.getEmergencyPreemptions());
        double emergencyWinner = adaptive.averageEmergencyResponseTime()
                               - fixed.averageEmergencyResponseTime();
        printWinner("Emergency response winner",
                emergencyWinner < 0 ? adaptive.getSystemLabel()
              : emergencyWinner > 0 ? fixed.getSystemLabel()
              : "TIE");

        printSectionHeader("4. OVERALL VERDICT");
        int adaptiveScore = 0;
        int fixedScore    = 0;
        if (adaptive.getVehiclesProcessed() >= fixed.getVehiclesProcessed()) adaptiveScore++;
        else fixedScore++;
        if (adaptive.averageWaitTime() <= fixed.averageWaitTime()) adaptiveScore++;
        else fixedScore++;
        if (adaptive.averageEmergencyResponseTime()
                <= fixed.averageEmergencyResponseTime()) adaptiveScore++;
        else fixedScore++;

        System.out.printf("  Adaptive score : %d / 3%n", adaptiveScore);
        System.out.printf("  Fixed score    : %d / 3%n", fixedScore);
        System.out.println();
        if (adaptiveScore > fixedScore) {
            System.out.println("  WINNER: ADAPTIVE SIGNAL SYSTEM");
            System.out.println("  The adaptive system dynamically adjusts GREEN phases");
            System.out.println("  based on real-time queue depth and wait times,");
            System.out.println("  outperforming the fixed-timer baseline in this scenario.");
        } else if (fixedScore > adaptiveScore) {
            System.out.println("  WINNER: FIXED TIMER SYSTEM");
            System.out.println("  The fixed system performed better in this run.");
            System.out.println("  This may occur in low-variance traffic scenarios.");
        } else {
            System.out.println("  RESULT: TIE — both systems performed comparably.");
        }

        System.out.println("=".repeat(65));
        System.out.println();
    }

    // =========================================================================
    // Formatting helpers
    // =========================================================================

    private static void printBanner(String title) {
        System.out.println("=".repeat(65));
        System.out.printf("  %-61s%n", title);
        System.out.println("=".repeat(65));
        System.out.printf("  %-38s  %-10s  %-10s%n", "Metric", "ADAPTIVE", "FIXED");
        System.out.println("-".repeat(65));
    }

    private static void printSectionHeader(String title) {
        System.out.println();
        System.out.printf("  --- %s %s%n", title, "-".repeat(50 - title.length()));
    }

    private static void printRow(String label, long adaptive, long fixed) {
        System.out.printf("  %-38s  %-10d  %-10d%n", label, adaptive, fixed);
    }

    private static void printRowDouble(String label, double adaptive,
                                       double fixed, String fmt) {
        System.out.printf("  %-38s  " + fmt + "       " + fmt + "%n",
                label, adaptive, fixed);
    }

    private static void printWinner(String label, String winner) {
        System.out.printf("  %-38s  >>> %s <<<%n", label, winner);
    }

    /**
     * Returns the percentage reduction from {@code baseline} to {@code improved}.
     * Positive = improvement; negative = regression.
     */
    private static double percentImprovement(double baseline, double improved) {
        if (baseline == 0) return 0;
        return (baseline - improved) / baseline * 100.0;
    }

    private static String formatImprovement(double pct) {
        if (pct > 0)  return String.format("%.1f%% BETTER (adaptive wins)", pct);
        if (pct < 0)  return String.format("%.1f%% WORSE  (fixed wins)", Math.abs(pct));
        return "No difference";
    }
}
