package lab6;

import common.InheritanceIndex;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

public class Main {
    private record FileTask(Path file) {}
    private record FileResult(Path file, Map<String, Set<String>> index, Exception failure) {}
    private static final FileTask STOP = new FileTask(null);

    public static void main(String[] args) throws Exception {
        if (args.length > 2) {
            throw new IllegalArgumentException("Использование: lab6.Main [папка Java-проекта] [число потоков]");
        }
        Path root = Path.of(args.length == 0 ? "build/spring-framework" : args[0]);
        int workerCount = args.length < 2
            ? Math.min(4, Runtime.getRuntime().availableProcessors())
            : Integer.parseInt(args[1]);
        if (workerCount < 1) {
            throw new IllegalArgumentException("Число потоков должно быть положительным");
        }
        List<Path> files = InheritanceIndex.findJavaFiles(root);
        BlockingQueue<FileTask> tasks = new LinkedBlockingQueue<>();
        BlockingQueue<FileResult> results = new LinkedBlockingQueue<>();
        List<Thread> workers = new ArrayList<>();

        for (int i = 0; i < workerCount; i++) {
            Thread worker = Thread.ofPlatform().name("lab6-" + i)
                .start(() -> processFiles(tasks, results));
            workers.add(worker);
        }

        Map<String, Set<String>> index = new TreeMap<>();
        IOException failure = null;
        try {
            for (Path file : files) {
                tasks.put(new FileTask(file));
            }
            for (int i = 0; i < workerCount; i++) {
                tasks.put(STOP);
            }
            for (int i = 0; i < files.size(); i++) {
                FileResult result = results.take();
                if (result.failure() != null) {
                    if (failure == null) {
                        failure = new IOException("Не удалось обработать файл: " + result.file(),
                            result.failure());
                    } else {
                        failure.addSuppressed(result.failure());
                    }
                } else {
                    InheritanceIndex.mergeIndex(index, result.index());
                }
            }
        } catch (InterruptedException interrupted) {
            for (Thread worker : workers) {
                worker.interrupt();
            }
            throw interrupted;
        } finally {
            for (Thread worker : workers) {
                worker.join();
            }
        }

        if (failure != null) {
            throw failure;
        }
        InheritanceIndex.printIndex(index);
    }

    private static void processFiles(BlockingQueue<FileTask> tasks, BlockingQueue<FileResult> results) {
        try {
            while (true) {
                FileTask task = tasks.take();
                if (task == STOP) {
                    return;
                }
                FileResult result;
                try {
                    result = new FileResult(task.file(), InheritanceIndex.buildIndex(task.file()), null);
                } catch (Exception failure) {
                    result = new FileResult(task.file(), Map.of(), failure);
                }
                results.put(result);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
    }
}
