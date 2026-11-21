package lab2;

import com.sun.source.util.JavacTask;
import common.InheritanceIndex;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import javax.tools.ToolProvider;

public class Main {
    public static void main(String[] args) throws Exception {
        if (args.length > 1) {
            throw new IllegalArgumentException("Использование: lab2.Main [папка Java-проекта]");
        }
        Path root = Path.of(args.length == 0 ? "build/spring-framework" : args[0]);
        List<Path> files = InheritanceIndex.findJavaFiles(root);
        Map<String, Set<String>> index = buildIndex(files);

        InheritanceIndex.printIndex(index);
    }

    private static Map<String, Set<String>> buildIndex(List<Path> files) throws IOException {
        Map<String, Set<String>> index = new TreeMap<>();
        if (files.isEmpty()) {
            return index;
        }
        var compiler = ToolProvider.getSystemJavaCompiler();

        try (var manager = compiler.getStandardFileManager(null, null, null)) {
            var sources = manager.getJavaFileObjectsFromFiles(files.stream().map(Path::toFile).toList());
            var task = (JavacTask) compiler.getTask(null, manager, null, List.of(), null, sources);

            for (var unit : task.parse()) {
                InheritanceIndex.addInheritance(index, unit);
            }
        }
        return index;
    }
}
