package lab9;

import common.InheritanceIndex;
import java.io.IOException;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.apache.spark.SparkConf;
import org.apache.spark.api.java.JavaSparkContext;
import scala.Tuple2;

public class Main {
    public static void main(String[] args) throws Exception {
        if (args.length > 1) {
            throw new IllegalArgumentException("Использование: lab9.Main [папка Java-проекта]");
        }
        Path root = Path.of(args.length == 0 ? "build/spring-framework" : args[0]);
        var files = InheritanceIndex.findJavaFiles(root).stream().map(Path::toString).toList();
        if (files.isEmpty()) {
            return;
        }

        int workers = Math.min(4, Runtime.getRuntime().availableProcessors());
        var config = new SparkConf()
            .setAppName("Java inheritance index")
            .setMaster("local[" + workers + "]")
            .set("spark.ui.enabled", "false")
            .set("spark.driver.host", "127.0.0.1");
        try (var spark = new JavaSparkContext(config)) {
            Map<String, Set<String>> index = spark.parallelize(files)
                .flatMapToPair(Main::parseFile)
                .reduceByKey(Main::union)
                .collectAsMap();
            InheritanceIndex.printIndex(new TreeMap<>(index));
        }
    }

    private static Iterator<Tuple2<String, Set<String>>> parseFile(String file) throws IOException {
        return InheritanceIndex.buildIndex(Path.of(file)).entrySet().stream()
            .map(entry -> new Tuple2<>(entry.getKey(), entry.getValue()))
            .iterator();
    }

    private static Set<String> union(Set<String> left, Set<String> right) {
        var result = new TreeSet<>(left);
        result.addAll(right);
        return result;
    }
}
