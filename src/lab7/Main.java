package lab7;

import common.InheritanceIndex;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import org.apache.hadoop.conf.Configuration;
import org.apache.hadoop.fs.FileSystem;
import org.apache.hadoop.io.LongWritable;
import org.apache.hadoop.io.SequenceFile;
import org.apache.hadoop.io.Text;
import org.apache.hadoop.mapreduce.Job;
import org.apache.hadoop.mapreduce.Mapper;
import org.apache.hadoop.mapreduce.Reducer;
import org.apache.hadoop.mapreduce.lib.input.NLineInputFormat;
import org.apache.hadoop.mapreduce.lib.output.SequenceFileOutputFormat;

public class Main {
    public static void main(String[] args) throws Exception {
        if (args.length > 1) {
            throw new IllegalArgumentException("Использование: lab7.Main [папка Java-проекта]");
        }
        Path root = Path.of(args.length == 0 ? "build/spring-framework" : args[0]);
        List<Path> files = InheritanceIndex.findJavaFiles(root);
        if (!files.isEmpty()) {
            InheritanceIndex.printIndex(runJob(files));
        }
    }

    private static Map<String, Set<String>> runJob(List<Path> files) throws Exception {
        int mapperCount = Math.min(4, Runtime.getRuntime().availableProcessors());
        Configuration configuration = new Configuration();
        configuration.set("mapreduce.framework.name", "local");
        configuration.set("fs.defaultFS", "file:///");
        configuration.setInt("mapreduce.local.map.tasks.maximum", mapperCount);

        try (var fileSystem = FileSystem.newInstanceLocal(configuration)) {
            Path workspace = Files.createTempDirectory("lab7-mapreduce-");
            try {
                configuration.set("hadoop.tmp.dir", workspace.resolve("hadoop").toString());
                Path manifest = workspace.resolve("files.txt");
                Files.write(manifest, files.stream().map(file -> file.toUri().toASCIIString()).toList());
                var output = new org.apache.hadoop.fs.Path(workspace.resolve("output").toUri());

                Job job = Job.getInstance(configuration, "Java inheritance index");
                job.setJarByClass(Main.class);
                job.setMapperClass(InheritanceMapper.class);
                job.setReducerClass(InheritanceReducer.class);
                job.setNumReduceTasks(1);
                job.setInputFormatClass(NLineInputFormat.class);
                job.setOutputFormatClass(SequenceFileOutputFormat.class);
                job.setOutputKeyClass(Text.class);
                job.setOutputValueClass(Text.class);
                NLineInputFormat.setInputPaths(job, new org.apache.hadoop.fs.Path(manifest.toUri()));
                NLineInputFormat.setNumLinesPerSplit(job, Math.ceilDiv(files.size(), mapperCount));
                SequenceFileOutputFormat.setOutputPath(job, output);

                if (!job.waitForCompletion(true)) {
                    throw new IOException("Задание Hadoop завершилось с ошибкой");
                }
                return readIndex(configuration, new org.apache.hadoop.fs.Path(output, "part-r-00000"));
            } finally {
                fileSystem.delete(new org.apache.hadoop.fs.Path(workspace.toUri()), true);
            }
        }
    }

    private static Map<String, Set<String>> readIndex(Configuration configuration, org.apache.hadoop.fs.Path output)
        throws IOException {
        Map<String, Set<String>> index = new TreeMap<>();
        try (var reader = new SequenceFile.Reader(configuration, SequenceFile.Reader.file(output))) {
            Text parent = new Text();
            Text child = new Text();
            while (reader.next(parent, child)) {
                Set<String> children = index.computeIfAbsent(parent.toString(), ignored -> new TreeSet<>());
                if (child.getLength() > 0) {
                    children.add(child.toString());
                }
            }
        }
        return index;
    }

    public static final class InheritanceMapper extends Mapper<LongWritable, Text, Text, Text> {
        @Override
        protected void map(LongWritable offset, Text uri, Context context) throws IOException, InterruptedException {
            var index = InheritanceIndex.buildIndex(Path.of(URI.create(uri.toString())));
            for (var entry : index.entrySet()) {
                Text parent = new Text(entry.getKey());
                if (entry.getValue().isEmpty()) {
                    context.write(parent, new Text());
                }
                for (String child : entry.getValue()) {
                    context.write(parent, new Text(child));
                }
            }
        }
    }

    public static final class InheritanceReducer extends Reducer<Text, Text, Text, Text> {
        @Override
        protected void reduce(Text parent, Iterable<Text> children, Context context)
            throws IOException, InterruptedException {
            Set<String> distinctChildren = new TreeSet<>();
            for (Text child : children) {
                if (child.getLength() > 0) {
                    distinctChildren.add(child.toString());
                }
            }
            if (distinctChildren.isEmpty()) {
                context.write(parent, new Text());
            }
            for (String child : distinctChildren) {
                context.write(parent, new Text(child));
            }
        }
    }
}
