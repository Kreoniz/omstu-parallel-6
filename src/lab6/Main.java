package lab6;

import common.InheritanceIndex;
import com.sun.source.util.JavacTask;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.StandardJavaFileManager;
import javax.tools.ToolProvider;

public class Main {
    private record SourceFile(Path path, String content) {}
    private record ParseResult(Path path, Map<String, Set<String>> index, Exception failure) {}
    private static final SourceFile STOP = new SourceFile(null, null);

    public static void main(String[] args) throws Exception {
        if (args.length > 3) {
            throw new IllegalArgumentException(
                "Использование: lab6.Main [папка Java-проекта] [число парсеров] [ёмкость очередей]");
        }
        Path projectPath = Path.of(args.length == 0 ? "build/spring-framework" : args[0]);
        int parserCount = args.length < 2 ? 1 : Integer.parseInt(args[1]);
        int queueCapacity = args.length < 3 ? 16 : Integer.parseInt(args[2]);
        if (parserCount < 1 || queueCapacity < 1) {
            throw new IllegalArgumentException("Число парсеров и ёмкость очередей должны быть положительными");
        }

        List<Path> javaFiles = InheritanceIndex.findJavaFiles(projectPath);
        SourceReader reader = new SourceReader(javaFiles.iterator());
        BlockingQueue<SourceFile> sourceQueue = new LinkedBlockingQueue<>(queueCapacity);
        BlockingQueue<ParseResult> resultQueue = new LinkedBlockingQueue<>(queueCapacity);
        List<Thread> parserThreads = new ArrayList<>();
        Map<String, Set<String>> fullIndex = new TreeMap<>();

        try {
            for (int i = 0; i < parserCount; i++) {
                SourceParser parser = new SourceParser();
                parserThreads.add(Thread.ofPlatform().name("parser-" + (i + 1))
                    .start(() -> parseFiles(parser, sourceQueue, resultQueue)));
            }
            for (int receivedCount = 0; receivedCount < javaFiles.size(); receivedCount++) {
                reader.sendAvailable(sourceQueue);
                ParseResult result = resultQueue.take();
                if (result.failure() != null) {
                    throw new IOException("Не удалось обработать файл: " + result.path(), result.failure());
                }
                InheritanceIndex.mergeIndex(fullIndex, result.index());
            }
            for (int i = 0; i < parserCount; i++) {
                sourceQueue.put(STOP);
            }
        } catch (Exception failure) {
            parserThreads.forEach(Thread::interrupt);
            throw failure;
        } finally {
            for (Thread parserThread : parserThreads) {
                parserThread.join();
            }
        }
        InheritanceIndex.printIndex(fullIndex);
    }

    private static void parseFiles(SourceParser parser, BlockingQueue<SourceFile> sourceQueue,
                                   BlockingQueue<ParseResult> resultQueue) {
        try (parser) {
            while (true) {
                SourceFile source = sourceQueue.take();
                if (source == STOP) {
                    return;
                }
                ParseResult result;
                try {
                    result = new ParseResult(source.path(), parser.parse(source), null);
                } catch (Exception failure) {
                    result = new ParseResult(source.path(), Map.of(), failure);
                }
                resultQueue.put(result);
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        } catch (IOException failure) {
            throw new UncheckedIOException(failure);
        }
    }

    private static final class SourceReader {
        private final Iterator<Path> remainingFiles;
        private SourceFile pendingSource;

        SourceReader(Iterator<Path> remainingFiles) {
            this.remainingFiles = remainingFiles;
        }

        void sendAvailable(BlockingQueue<SourceFile> sourceQueue) throws IOException {
            while (pendingSource != null || remainingFiles.hasNext()) {
                if (pendingSource == null) {
                    Path path = remainingFiles.next();
                    pendingSource = new SourceFile(path, Files.readString(path, StandardCharsets.UTF_8));
                }
                if (!sourceQueue.offer(pendingSource)) {
                    return;
                }
                pendingSource = null;
            }
        }
    }

    private static final class SourceParser implements AutoCloseable {
        private final JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        private final StandardJavaFileManager fileManager =
            compiler.getStandardFileManager(null, null, StandardCharsets.UTF_8);

        Map<String, Set<String>> parse(SourceFile source) throws IOException {
            var diagnostics = new DiagnosticCollector<JavaFileObject>();
            var input = new SimpleJavaFileObject(source.path().toUri(), JavaFileObject.Kind.SOURCE) {
                @Override
                public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                    return source.content();
                }
            };
            var parseTask = (JavacTask) compiler.getTask(null, fileManager, diagnostics,
                List.of(), null, List.of(input));
            Map<String, Set<String>> localIndex = new TreeMap<>();
            for (var syntaxTree : parseTask.parse()) {
                InheritanceIndex.addInheritance(localIndex, syntaxTree);
            }
            for (var diagnostic : diagnostics.getDiagnostics()) {
                if (diagnostic.getKind() == Diagnostic.Kind.ERROR) {
                    throw new IOException(source.path() + ":" + diagnostic.getLineNumber() + ": "
                        + diagnostic.getMessage(null));
                }
            }
            return localIndex;
        }

        @Override
        public void close() throws IOException {
            fileManager.close();
        }
    }
}
