package lab5;

import common.InheritanceIndex;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

public class Main {
    public static void main(String[] args) throws Exception {
        if (args.length > 2) {
            throw new IllegalArgumentException("Использование: lab5.Main [папка Java-проекта] [число потоков]");
        }
        Path root = Path.of(args.length == 0 ? "build/spring-framework" : args[0]);
        int workerCount = args.length < 2
                ? Math.min(4, Runtime.getRuntime().availableProcessors())
                : Integer.parseInt(args[1]);
        if (workerCount < 1) {
            throw new IllegalArgumentException("Число потоков должно быть положительным");
        }
        List<Path> files = InheritanceIndex.findJavaFiles(root);
        Map<String, Set<String>> index = new TreeMap<>();

        try (ExecutorService executor = Executors.newFixedThreadPool(workerCount)) {
            List<Future<Map<String, Set<String>>>> futures = new ArrayList<>();
            for (Path file : files) {
                futures.add(executor.submit(() -> InheritanceIndex.buildIndex(file)));
            }
            for (Future<Map<String, Set<String>>> future : futures) {
                InheritanceIndex.mergeIndex(index, future.get());
            }
        }

        InheritanceIndex.printIndex(index);
    }
}
