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
            throw new IllegalArgumentException("Использование: lab8.Main [папка Java-проекта] [число исполнителей]");
        }
        Path root = Path.of(args.length == 0 ? "build/spring-framework" : args[0]);
        int workerCount = args.length < 2
            ? Math.min(4, Runtime.getRuntime().availableProcessors())
            : Integer.parseInt(args[1]);
        if (workerCount < 1) {
            throw new IllegalArgumentException("Число исполнителей должно быть положительным");
        }
        List<Path> files = InheritanceIndex.findJavaFiles(root);
        if (files.isEmpty()) {
            return;
        }

        var completed = new CompletableFuture<Map<String, Set<String>>>();
        var configuration = ConfigFactory.parseString("akka.loglevel = WARNING\nakka.stdout-loglevel = WARNING");
        ActorSystem<Void> system = ActorSystem.create(master(files, workerCount, completed), "inheritance", configuration);
        system.getWhenTerminated().whenComplete((terminated, failure) -> completed.completeExceptionally(
            new IOException("Система акторов завершилась до получения индекса", failure)));

        Map<String, Set<String>> index;
        try {
            index = completed.get();
        } finally {
            system.terminate();
            system.getWhenTerminated().toCompletableFuture().join();
        }
        InheritanceIndex.printIndex(index);
    }

    private static Behavior<Void> master(List<Path> files, int workerCount,
        CompletableFuture<Map<String, Set<String>>> completed) {
        return Behaviors.setup(context -> {
            ActorRef<FileResult> reducer = context.spawn(
                Behaviors.setup(child -> new IndexReducer(child, files.size(), completed)), "reducer");
            ActorRef<FileTask> workers = context.spawn(Routers.pool(workerCount, worker()), "workers");
            for (Path file : files) {
                workers.tell(new FileTask(file, reducer));
            }
            return Behaviors.empty();
        });
    }

    private static Behavior<FileTask> worker() {
        return Behaviors.receiveMessage(task -> {
            FileResult result;
            try {
                result = new FileResult(task.file(), InheritanceIndex.buildIndex(task.file()), null);
            } catch (Exception failure) {
                result = new FileResult(task.file(), Map.of(), failure);
            }
            task.reducer().tell(result);
            return Behaviors.same();
        });
    }

    private static final class IndexReducer extends AbstractBehavior<FileResult> {
        private final Map<String, Set<String>> index = new TreeMap<>();
        private final CompletableFuture<Map<String, Set<String>>> completed;
        private int remaining;

        private IndexReducer(ActorContext<FileResult> context, int fileCount,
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
                completed.completeExceptionally(new IOException("Не удалось обработать файл: " + result.file(),
                    result.failure()));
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
