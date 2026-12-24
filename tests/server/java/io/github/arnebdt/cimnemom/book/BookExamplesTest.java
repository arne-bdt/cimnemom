package io.github.arnebdt.cimnemom.book;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphUtil;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.query.Dataset;
import org.apache.jena.query.DatasetFactory;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.query.ResultSetFormatter;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.shacl.ShaclValidator;
import org.apache.jena.sparql.graph.GraphFactory;
import org.apache.jena.system.Txn;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** Runs each example of the book with Apache Jena. The JavaScript tests compare these results. */
class BookExamplesTest {

    private static final Path BOOK = Path.of("src/book/public");
    private static final Path RESULTS = Path.of("dist/jena");
    private static final String DATA = "# data: ";
    private static final String GRAPHS = "# graphs: ";
    private static final Map<String, Dataset> LOADED = new HashMap<>();

    static Stream<Path> examples() throws IOException {
        try (var files = Files.list(BOOK.resolve("examples"))) {
            return files.sorted().toList().stream();
        }
    }

    /** The names in the first lines of an example, for example the names of the sample data. */
    private static List<String> names(String text, String key) {
        return text.lines().limit(2).filter(line -> line.startsWith(key))
                .flatMap(line -> Stream.of(line.substring(key.length()).strip().split("\\s+"))).toList();
    }

    private static Dataset load(List<String> names) {
        return LOADED.computeIfAbsent(String.join(" ", names), key -> {
            Dataset data = DatasetFactory.createTxnMem();
            Txn.executeWrite(data, () -> names.forEach(name ->
                    RDFParser.source(BOOK.resolve("data").resolve(name + ".trig.txt")).forceLang(Lang.TRIG).parse(data)));
            return data;
        });
    }

    private static Graph union(Dataset data, List<String> graphs) {
        Graph union = GraphFactory.createDefaultGraph();
        for (String name : graphs) {
            GraphUtil.addInto(union, data.asDatasetGraph().getGraph(NodeFactory.createURI(name)));
        }
        return union;
    }

    // [impl->dsn~book-jena-comparison~2]
    @ParameterizedTest
    @MethodSource("examples")
    void writesTheResult(Path example) throws IOException {
        String text = Files.readString(example);
        assertThat(names(text, DATA)).isNotEmpty();
        Dataset data = load(names(text, DATA));
        Files.createDirectories(RESULTS);
        String name = example.getFileName().toString();
        Txn.executeRead(data, () -> writeResult(name, text, data));
    }

    private static void writeResult(String name, String text, Dataset data) {
        if (name.endsWith(".ttl")) {
            Graph shapes = RDFParser.fromString(text, Lang.TURTLE).toGraph();
            var report = ShaclValidator.get().validate(shapes, union(data, names(text, GRAPHS)));
            write(name + ".nt", out -> RDFDataMgr.write(out, report.getModel(), Lang.NTRIPLES));
            return;
        }
        try (var execution = QueryExecutionFactory.create(text, data)) {
            var query = execution.getQuery();
            if (query.isConstructType()) {
                var model = execution.execConstruct();
                write(name + ".nt", out -> RDFDataMgr.write(out, model, Lang.NTRIPLES));
            } else if (query.isDescribeType()) {
                var model = execution.execDescribe();
                write(name + ".nt", out -> RDFDataMgr.write(out, model, Lang.NTRIPLES));
            } else if (query.isAskType()) {
                boolean answer = execution.execAsk();
                write(name + ".json", out -> ResultSetFormatter.outputAsJSON(out, answer));
            } else {
                var rows = execution.execSelect();
                write(name + ".json", out -> ResultSetFormatter.outputAsJSON(out, rows));
            }
        }
    }

    private static void write(String name, java.util.function.Consumer<java.io.OutputStream> writer) {
        try (var out = Files.newOutputStream(RESULTS.resolve(name))) {
            writer.accept(out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
