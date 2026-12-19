package lab9flink;

import common.InheritanceIndex;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.apache.flink.api.common.RuntimeExecutionMode;
import org.apache.flink.api.common.functions.FlatMapFunction;
import org.apache.flink.api.java.tuple.Tuple2;
import org.apache.flink.streaming.api.environment.StreamExecutionEnvironment;
import org.apache.flink.util.Collector;

public class Main {
    public static void main(String[] args) throws Exception {
        if (args.length > 1) {
            throw new IllegalArgumentException("Использование: lab9flink.Main [папка Java-проекта]");
        }
        Path root = Path.of(args.length == 0 ? "build/spring-framework" : args[0]);
        var files = InheritanceIndex.findJavaFiles(root).stream().map(Path::toString).toList();
        if (files.isEmpty()) {
            return;
        }

        int workers = Math.min(4, Runtime.getRuntime().availableProcessors());
        var environment = StreamExecutionEnvironment.createLocalEnvironment(workers);
        environment.setRuntimeMode(RuntimeExecutionMode.BATCH);
        var groups = environment.fromData(files)
            .rebalance()
            .flatMap(new ParseFile())
            .keyBy(row -> row.f0)
            .reduce(Main::union);

        Map<String, Set<String>> index = new TreeMap<>();
        try (var rows = groups.executeAndCollect()) {
            while (rows.hasNext()) {
                var row = rows.next();
                index.put(row.f0, new TreeSet<>(Arrays.asList(row.f1)));
            }
        }
        InheritanceIndex.printIndex(index);
    }

    private static Tuple2<String, String[]> union(Tuple2<String, String[]> left, Tuple2<String, String[]> right) {
        var children = new TreeSet<>(Arrays.asList(left.f1));
        children.addAll(Arrays.asList(right.f1));
        return Tuple2.of(left.f0, children.toArray(String[]::new));
    }

    private static class ParseFile implements FlatMapFunction<String, Tuple2<String, String[]>> {
        @Override
        public void flatMap(String file, Collector<Tuple2<String, String[]>> output) throws IOException {
            for (var entry : InheritanceIndex.buildIndex(Path.of(file)).entrySet()) {
                output.collect(Tuple2.of(entry.getKey(), entry.getValue().toArray(String[]::new)));
            }
        }
    }
}
