import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public class GenAiCaptureExperiment {
    private static final long INLINE_LIMIT = 10L * 1024 * 1024;
    private static final long PROCESS_BUDGET = 16L * 1024 * 1024;
    private static final double HANDOFF_MS = 0.8;

    record Workload(String id, long bodyBytes, double modelLatencyMs,
                    double captureLatencyMs, long concurrentCaptureBytes,
                    boolean loggerAvailable) {}
    record Outcome(boolean servingSuccess, double servingLatencyMs,
                   boolean analyticalRecord, boolean fullBody, boolean metadataFallback) {}
    record Metrics(double successRate, double p95Ms, double p99Ms,
                   double analyticalRecordRate, double fullBodyCaptureRate,
                   double metadataFallbackRate) {}

    public static void main(String[] args) throws Exception {
        Path input = args.length > 0 ? Path.of(args[0]) : Path.of("data/workload.tsv");
        Path output = args.length > 1 ? Path.of(args[1]) : Path.of("results/latest.json");
        List<Workload> workloads = read(input);
        Metrics baseline = evaluate(workloads, false);
        Metrics experiment = evaluate(workloads, true);
        String json = json(workloads.size(), baseline, experiment);
        Files.createDirectories(output.getParent());
        Files.writeString(output, json);
        System.out.print(json);

        if (experiment.successRate() != 1.0
                || experiment.analyticalRecordRate() != 1.0
                || experiment.p95Ms() >= baseline.p95Ms()
                || baseline.successRate() >= experiment.successRate()) {
            throw new IllegalStateException("Fail-open isolation assertions failed");
        }
    }

    static List<Workload> read(Path path) throws Exception {
        List<String> lines = Files.readAllLines(path);
        List<Workload> out = new ArrayList<>();
        for (String line : lines.subList(1, lines.size())) {
            if (line.isBlank()) continue;
            String[] p = line.split("\\t");
            out.add(new Workload(p[0], Long.parseLong(p[1]), Double.parseDouble(p[2]),
                    Double.parseDouble(p[3]), Long.parseLong(p[4]), Boolean.parseBoolean(p[5])));
        }
        return out;
    }

    static Outcome inlineCapture(Workload w) {
        if (!w.loggerAvailable()) {
            return new Outcome(false, w.modelLatencyMs() + w.captureLatencyMs(),
                    false, false, false);
        }
        boolean full = w.bodyBytes() <= INLINE_LIMIT;
        return new Outcome(true, w.modelLatencyMs() + w.captureLatencyMs(),
                true, full, !full);
    }

    static Outcome failOpenCapture(Workload w) {
        boolean withinBudget = w.concurrentCaptureBytes() + Math.min(w.bodyBytes(), INLINE_LIMIT)
                <= PROCESS_BUDGET;
        boolean full = w.loggerAvailable() && withinBudget;
        boolean fallback = !full;
        return new Outcome(true, w.modelLatencyMs() + HANDOFF_MS,
                true, full, fallback);
    }

    static Metrics evaluate(List<Workload> workloads, boolean failOpen) {
        List<Double> latencies = new ArrayList<>();
        int success = 0, records = 0, full = 0, fallback = 0;
        for (Workload w : workloads) {
            Outcome o = failOpen ? failOpenCapture(w) : inlineCapture(w);
            latencies.add(o.servingLatencyMs());
            if (o.servingSuccess()) success++;
            if (o.analyticalRecord()) records++;
            if (o.fullBody()) full++;
            if (o.metadataFallback()) fallback++;
        }
        latencies.sort(Comparator.naturalOrder());
        int n = workloads.size();
        return new Metrics((double) success / n, percentile(latencies, .95),
                percentile(latencies, .99), (double) records / n,
                (double) full / n, (double) fallback / n);
    }

    static double percentile(List<Double> values, double p) {
        return values.get(Math.min(values.size() - 1, (int) Math.ceil(values.size() * p) - 1));
    }

    static String metricJson(Metrics m) {
        return String.format(Locale.ROOT,
                "{\"servingSuccessRate\": %.3f, \"servingP95Ms\": %.3f, \"servingP99Ms\": %.3f, "
                        + "\"analyticalRecordRate\": %.3f, \"fullBodyCaptureRate\": %.3f, "
                        + "\"metadataFallbackRate\": %.3f}",
                m.successRate(), m.p95Ms(), m.p99Ms(), m.analyticalRecordRate(),
                m.fullBodyCaptureRate(), m.metadataFallbackRate());
    }

    static String json(int count, Metrics baseline, Metrics experiment) {
        return String.format(Locale.ROOT, """
                {
                  "environment": {"java": "21", "latencyType": "deterministic synthetic scenario"},
                  "workloads": %d,
                  "limits": {"inlineBytes": %d, "processBudgetBytes": %d},
                  "baseline": %s,
                  "experiment": %s,
                  "interpretation": "Offline architecture-semantics test; not production latency, quality, cost, CTR or CVR."
                }
                """, count, INLINE_LIMIT, PROCESS_BUDGET,
                metricJson(baseline), metricJson(experiment));
    }
}
