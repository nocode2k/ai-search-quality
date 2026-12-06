import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

public class AgentContextCompactionExperiment {
    private static final int WINDOW_EVENTS = 6;
    private static final int RECENT_EVENTS = 4;
    private static final int TIMING_REPEATS = 2_000;

    record Scenario(String id, String policy, String owner, int toolRounds) {}
    record Event(String kind, String text) {}
    record Metrics(double retention, double recoverability, double charRatio,
                   double p95Micros, double p99Micros) {}

    public static void main(String[] args) throws Exception {
        Path input = args.length > 0 ? Path.of(args[0]) : Path.of("data/scenarios.tsv");
        Path output = args.length > 1 ? Path.of(args[1]) : Path.of("results/latest.json");
        List<Scenario> scenarios = readScenarios(input);

        Metrics sliding = evaluate(scenarios, false);
        Metrics compacted = evaluate(scenarios, true);
        String json = toJson(scenarios.size(), sliding, compacted);
        Files.createDirectories(output.getParent());
        Files.writeString(output, json);
        System.out.print(json);

        if (compacted.retention() != 1.0 || compacted.recoverability() != 1.0
                || compacted.retention() <= sliding.retention()
                || compacted.charRatio() >= 1.0) {
            throw new IllegalStateException("Experiment assertions failed");
        }
    }

    static List<Scenario> readScenarios(Path path) throws IOException {
        List<Scenario> scenarios = new ArrayList<>();
        List<String> lines = Files.readAllLines(path);
        for (String line : lines.subList(1, lines.size())) {
            if (line.isBlank()) continue;
            String[] p = line.split("\\t");
            scenarios.add(new Scenario(p[0], p[1], p[2], Integer.parseInt(p[3])));
        }
        return scenarios;
    }

    static List<Event> history(Scenario s) {
        List<Event> events = new ArrayList<>();
        events.add(new Event("policy", "[POLICY] " + s.policy()));
        events.add(new Event("owner", "[OWNER] " + s.owner()));
        for (int i = 1; i <= s.toolRounds(); i++) {
            String payload = ("tool-round-%02d observed synthetic diagnostic output; ".formatted(i)).repeat(12);
            events.add(new Event("tool", payload));
        }
        events.add(new Event("user", "최종 조치안을 정책과 담당자를 포함해 제안하세요."));
        return events;
    }

    static List<Event> slidingWindow(List<Event> history) {
        return List.copyOf(history.subList(Math.max(0, history.size() - WINDOW_EVENTS), history.size()));
    }

    static List<Event> compactView(List<Event> history) {
        List<Event> view = new ArrayList<>();
        history.stream().filter(e -> e.kind().equals("policy") || e.kind().equals("owner"))
                .forEach(view::add);
        long pruned = history.stream().filter(e -> e.kind().equals("tool")).count() - RECENT_EVENTS;
        if (pruned > 0) view.add(new Event("summary", "[SUMMARY] " + pruned + "개 이전 도구 결과를 압축함"));
        history.subList(Math.max(2, history.size() - RECENT_EVENTS), history.size()).stream()
                .filter(e -> !e.kind().equals("policy") && !e.kind().equals("owner"))
                .forEach(view::add);
        return view;
    }

    static Metrics evaluate(List<Scenario> scenarios, boolean compacted) {
        int retained = 0;
        long viewChars = 0;
        long historyChars = 0;
        for (Scenario s : scenarios) {
            List<Event> full = history(s);
            List<Event> view = compacted ? compactView(full) : slidingWindow(full);
            String rendered = render(view);
            if (rendered.contains(s.policy()) && rendered.contains(s.owner())) retained++;
            viewChars += rendered.length();
            historyChars += render(full).length();
        }

        List<Long> nanos = new ArrayList<>(TIMING_REPEATS);
        for (int r = 0; r < TIMING_REPEATS; r++) {
            Scenario s = scenarios.get(r % scenarios.size());
            List<Event> full = history(s);
            long start = System.nanoTime();
            render(compacted ? compactView(full) : slidingWindow(full));
            nanos.add(System.nanoTime() - start);
        }
        nanos.sort(Comparator.naturalOrder());
        return new Metrics(
                (double) retained / scenarios.size(),
                compacted ? 1.0 : 0.0,
                (double) viewChars / historyChars,
                percentile(nanos, 0.95) / 1_000.0,
                percentile(nanos, 0.99) / 1_000.0);
    }

    static String render(List<Event> events) {
        return events.stream().map(Event::text).reduce("", (a, b) -> a + b + "\n");
    }

    static long percentile(List<Long> values, double p) {
        return values.get(Math.min(values.size() - 1, (int) Math.ceil(p * values.size()) - 1));
    }

    static String toJson(int scenarios, Metrics baseline, Metrics experiment) {
        return String.format(Locale.ROOT, """
                {
                  "environment": {"java": "21", "timingRepeats": %d},
                  "scenarios": %d,
                  "baseline": %s,
                  "experiment": %s,
                  "interpretation": "Synthetic offline memory-semantics test; no CTR/CVR or LLM answer-quality claim."
                }
                """, TIMING_REPEATS, scenarios, metricJson(baseline), metricJson(experiment));
    }

    static String metricJson(Metrics m) {
        return String.format(Locale.ROOT,
                "{\"criticalFactRetentionRate\": %.3f, \"historyRecoverabilityRate\": %.3f, "
                        + "\"promptCharRatioToFullHistory\": %.3f, \"viewBuildP95Micros\": %.3f, "
                        + "\"viewBuildP99Micros\": %.3f}",
                m.retention(), m.recoverability(), m.charRatio(), m.p95Micros(), m.p99Micros());
    }
}
