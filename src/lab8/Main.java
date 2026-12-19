package lab8;

import akka.actor.typed.ActorRef;
import akka.actor.typed.ActorSystem;
import akka.actor.typed.Behavior;
import akka.actor.typed.javadsl.AbstractBehavior;
import akka.actor.typed.javadsl.ActorContext;
import akka.actor.typed.javadsl.Behaviors;
import akka.actor.typed.javadsl.Receive;
import akka.actor.typed.javadsl.Routers;

import com.typesafe.config.ConfigFactory;

import common.InheritanceIndex;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;

public class Main {
    private record FileTask(Path file, ActorRef<FileResult> reducer) {}

    private record FileResult(Path file, Map<String, Set<String>> index, Exception failure) {}

    public static void main(String[] args) throws Exception {
        if (args.length > 2) {
            throw new IllegalArgumentException(
                    "Использование: lab8.Main [папка Java-проекта] [число исполнителей]");
        }

        Path root = Path.of(args.length == 0 ? "build/spring-framework" : args[0]);
        int workerCount =
                args.length < 2
                        ? Math.min(4, Runtime.getRuntime().availableProcessors())
                        : Integer.parseInt(args[1]);

        if (workerCount < 1) {
            throw new IllegalArgumentException("Число исполнителей должно быть положительным");
        }

        List<Path> files = InheritanceIndex.findJavaFiles(root);
        if (files.isEmpty()) {
            return;
        }

        var index = runActors(files, workerCount);
        InheritanceIndex.printIndex(index);
    }

    private static Map<String, Set<String>> runActors(List<Path> files, int workerCount)
            throws Exception {
        var completed = new CompletableFuture<Map<String, Set<String>>>();
        var configuration =
                ConfigFactory.parseString(
                        "akka.loglevel = WARNING\nakka.stdout-loglevel = WARNING");

        var masterBehavior = master(files, workerCount, completed);
        var system = ActorSystem.create(masterBehavior, "inheritance", configuration);
        var terminated = system.getWhenTerminated();

        terminated.whenComplete(
                (ignored, failure) -> {
                    var message = "Система акторов завершилась до получения индекса";
                    completed.completeExceptionally(new IOException(message, failure));
                });

        try {
            return completed.get();
        } finally {
            system.terminate();
            terminated.toCompletableFuture().join();
        }
    }

    private static Behavior<Void> master(
            List<Path> files,
            int workerCount,
            CompletableFuture<Map<String, Set<String>>> completed) {
        return Behaviors.setup(
                context -> {
                    var collector = IndexReducer.create(files.size(), completed);
                    ActorRef<FileResult> reducer = context.spawn(collector, "reducer");

                    var pool = Routers.pool(workerCount, worker());
                    ActorRef<FileTask> router = context.spawn(pool, "workers");

                    for (Path file : files) {
                        router.tell(new FileTask(file, reducer));
                    }

                    return Behaviors.empty();
                });
    }

    private static Behavior<FileTask> worker() {
        return Behaviors.receiveMessage(
                task -> {
                    FileResult result = parseFile(task.file());
                    task.reducer().tell(result);

                    return Behaviors.same();
                });
    }

    private static FileResult parseFile(Path file) {
        try {
            var index = InheritanceIndex.buildIndex(file);
            return new FileResult(file, index, null);
        } catch (Exception failure) {
            return new FileResult(file, Map.of(), failure);
        }
    }

    private static final class IndexReducer extends AbstractBehavior<FileResult> {
        private final Map<String, Set<String>> index = new TreeMap<>();
        private final CompletableFuture<Map<String, Set<String>>> completed;
        private int remaining;

        private static Behavior<FileResult> create(
                int fileCount, CompletableFuture<Map<String, Set<String>>> completed) {
            return Behaviors.setup(context -> new IndexReducer(context, fileCount, completed));
        }

        private IndexReducer(
                ActorContext<FileResult> context,
                int fileCount,
                CompletableFuture<Map<String, Set<String>>> completed) {
            super(context);
            remaining = fileCount;
            this.completed = completed;
        }

        @Override
        public Receive<FileResult> createReceive() {
            return newReceiveBuilder().onMessage(FileResult.class, this::accept).build();
        }

        private Behavior<FileResult> accept(FileResult result) {
            if (result.failure() != null) {
                var message = "Не удалось обработать файл: " + result.file();
                completed.completeExceptionally(new IOException(message, result.failure()));
                return Behaviors.stopped();
            }

            InheritanceIndex.mergeIndex(index, result.index());
            remaining--;

            if (remaining == 0) {
                completed.complete(index);
                return Behaviors.stopped();
            }

            return this;
        }
    }
}
