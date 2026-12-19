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
        if (args.length > 3) {
            throw new IllegalArgumentException(
                "Использование: lab6.Main [папка Java-проекта] [число потоков | --capacity] [ёмкость очередей]");
        }
        Path root = Path.of(args.length == 0 ? "build/spring-framework" : args[0]);
        int workerCount = args.length < 2 || (args.length == 3 && args[1].equals("--capacity"))
            ? Math.min(4, Runtime.getRuntime().availableProcessors())
            : Integer.parseInt(args[1]);
        if (workerCount < 1) {
            throw new IllegalArgumentException("Число потоков должно быть положительным");
        }
        int queueCapacity = args.length < 3 ? Integer.MAX_VALUE : Integer.parseInt(args[2]);
        if (queueCapacity < 1) {
            throw new IllegalArgumentException("Ёмкость очередей должна быть положительной");
        }
        List<Path> files = InheritanceIndex.findJavaFiles(root);
        BlockingQueue<FileTask> tasks = new LinkedBlockingQueue<>(queueCapacity);
        BlockingQueue<FileResult> results = new LinkedBlockingQueue<>(queueCapacity);
        List<Thread> workers = new ArrayList<>();

        for (int i = 0; i < workerCount; i++) {
            Thread worker = Thread.ofPlatform().name("lab6-" + i)
                .start(() -> processFiles(tasks, results));
            workers.add(worker);
        }

        Map<String, Set<String>> index = new TreeMap<>();
        IOException failure = null;
        try {
            int sent = 0;
            for (int received = 0; received < files.size(); received++) {
                while (sent < files.size() && tasks.offer(new FileTask(files.get(sent)))) {
                    sent++;
                }
                FileResult result = results.take();
                if (result.failure() == null) {
                    InheritanceIndex.mergeIndex(index, result.index());
                } else if (failure == null) {
                    failure = new IOException("Не удалось обработать файл: " + result.file(),
                        result.failure());
                }
            }
            for (int i = 0; i < workerCount; i++) {
                tasks.put(STOP);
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
