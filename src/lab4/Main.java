package lab4;

import common.InheritanceIndex;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.locks.ReentrantLock;

public class Main {
    public static void main(String[] args) throws Exception {
        if (args.length > 1) {
            throw new IllegalArgumentException("Использование: lab4.Main [папка Java-проекта]");
        }
        Path root = Path.of(args.length == 0 ? "build/spring-framework" : args[0]);
        List<Path> files = InheritanceIndex.findJavaFiles(root);
        Map<String, Set<String>> index = new TreeMap<>();
        ReentrantLock lock = new ReentrantLock();
        CountDownLatch completed = new CountDownLatch(files.size());
        Exception[] failures = new Exception[files.size()];

        for (int i = 0; i < files.size(); i++) {
            int position = i;
            Path file = files.get(i);
            Thread.ofVirtual().name("lab4-" + i).start(() -> {
                try {
                    Map<String, Set<String>> localIndex = InheritanceIndex.buildIndex(file);
                    lock.lock();
                    try {
                        InheritanceIndex.mergeIndex(index, localIndex);
                    } finally {
                        lock.unlock();
                    }
                } catch (Exception failure) {
                    failures[position] = failure;
                } finally {
                    completed.countDown();
                }
            });
        }
        completed.await();

        for (int i = 0; i < failures.length; i++) {
            if (failures[i] != null) {
                throw new IOException("Не удалось обработать файл: " + files.get(i), failures[i]);
            }
        }
        InheritanceIndex.printIndex(index);
    }
}
