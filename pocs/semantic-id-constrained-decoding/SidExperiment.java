import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

public class SidExperiment {
    record Scenario(String name, String favored, String eligible, String relevant) {}
    record Beam(String id, int score) {}
    record Metrics(double map, double recall, double empty, long rejected) {}
    static final int WIDTH = 3;
    static final int DEPTH = 4;
    static final int K = 3;

    static List<Beam> decode(Scenario q, Set<String> eligible, boolean constrained) {
        Set<String> prefixes = new HashSet<>();
        for (String id : eligible)
            for (int i = 1; i <= DEPTH; i++) prefixes.add(id.substring(0, i));
        List<Beam> beam = List.of(new Beam("", 0));
        for (int level = 0; level < DEPTH; level++) {
            List<Beam> expanded = new ArrayList<>();
            for (Beam partial : beam) {
                for (char token : new char[]{'A', 'B', 'C'}) {
                    String next = partial.id() + token;
                    if (constrained && !prefixes.contains(next)) continue;
                    int bonus = token == q.favored().charAt(level) ? 5 : 'C' - token;
                    expanded.add(new Beam(next, partial.score() + bonus));
                }
            }
            beam = expanded.stream().sorted(Comparator.comparingInt(Beam::score).reversed()
                    .thenComparing(Beam::id)).limit(WIDTH).toList();
        }
        return beam;
    }

    static Metrics evaluate(List<Scenario> scenarios, boolean constrained) {
        double ap = 0, recall = 0;
        int empty = 0;
        long rejected = 0;
        for (Scenario q : scenarios) {
            Set<String> eligible = ids(q.eligible());
            Set<String> relevant = ids(q.relevant());
            if (!eligible.containsAll(relevant)) throw new IllegalArgumentException(q.name());
            List<Beam> decoded = decode(q, eligible, constrained);
            List<Beam> hits = decoded.stream().filter(b -> eligible.contains(b.id())).limit(K).toList();
            rejected += decoded.size() - hits.size();
            if (hits.isEmpty()) empty++;
            int found = 0;
            double precisionSum = 0;
            for (int i = 0; i < hits.size(); i++)
                if (relevant.contains(hits.get(i).id())) precisionSum += ++found / (double) (i + 1);
            if (!relevant.isEmpty()) {
                ap += precisionSum / Math.min(K, relevant.size());
                recall += found / (double) relevant.size();
            }
            System.out.printf("%s %s %s%n", constrained ? "mask" : "post", q.name(),
                    hits.stream().map(Beam::id).toList());
        }
        long answerable = scenarios.stream().filter(q -> !ids(q.relevant()).isEmpty()).count();
        return new Metrics(ap / answerable, recall / answerable, empty / (double) scenarios.size(), rejected);
    }

    static Set<String> ids(String input) {
        return input.equals("-") ? Set.of() : Set.of(input.split(","));
    }

    public static void main(String[] args) throws Exception {
        Locale.setDefault(Locale.ROOT);
        List<Scenario> scenarios = Files.readAllLines(Path.of("data/scenarios.tsv")).stream().skip(1)
                .map(line -> line.split("\t"))
                .map(x -> new Scenario(x[0], x[1], x[2], x[3])).toList();
        Metrics baseline = evaluate(scenarios, false);
        Metrics mask = evaluate(scenarios, true);
        System.out.printf("post: MAP@3=%.3f Recall@3=%.3f empty=%.3f filtered=%d%n",
                baseline.map(), baseline.recall(), baseline.empty(), baseline.rejected());
        System.out.printf("mask: MAP@3=%.3f Recall@3=%.3f empty=%.3f filtered=%d%n",
                mask.map(), mask.recall(), mask.empty(), mask.rejected());
        if (mask.rejected() != 0 || mask.map() <= baseline.map()
                || !decode(scenarios.getLast(), Set.of(), true).isEmpty())
            throw new AssertionError("fixture checks failed");
    }
}
