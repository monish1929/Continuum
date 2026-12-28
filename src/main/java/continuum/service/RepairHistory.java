package continuum.service;

import continuum.model.RepairReport;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Objects;

public class RepairHistory {

    private static final int MAX_HISTORY = 1000;

    private final Deque<RepairReport> history =
            new ArrayDeque<>();

    // Add a new repair report
    public synchronized void addReport(
            RepairReport report) {

        Objects.requireNonNull(report);

        if (history.size() >= MAX_HISTORY) {

            history.removeLast();
        }

        history.addFirst(report);
    }

    // Retrieve all reports
    public synchronized List<RepairReport> getReports() {

        return List.copyOf(history);
    }

    // Retrieve reports for a specific file
    public synchronized List<RepairReport> getReportsByFile(
            String fileId) {

        return history.stream()
                .filter(report ->
                        report.fileId().equals(fileId))
                .toList();
    }

    // Successful repair attempts
    public synchronized long getSuccessfulRepairs() {

        return history.stream()
                .filter(RepairReport::successful)
                .count();
    }

    // Failed repair attempts
    public synchronized long getFailedRepairs() {

        return history.stream()
                .filter(report -> !report.successful())
                .count();
    }

    // Total recorded repair attempts
    public synchronized int size() {

        return history.size();
    }
}
