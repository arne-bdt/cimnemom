package io.github.arnebdt.cimnemom.book;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.query.Dataset;
import org.apache.jena.query.DatasetFactory;
import org.apache.jena.query.QueryExecutionFactory;
import org.apache.jena.query.ResultSetFormatter;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.shacl.ShaclValidator;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** Runs each example of the book with Apache Jena. The JavaScript tests compare these results. */
class BookExamplesTest {

    private static final Path BOOK = Path.of("src/book/public");
    private static final Path RESULTS = Path.of("dist/jena");
    private static final String DATA = "# data: ";

    static Stream<Path> examples() throws IOException {
        try (var files = Files.list(BOOK.resolve("examples"))) {
            return files.sorted().toList().stream();
        }
    }

    // [impl->dsn~book-jena-comparison~1]
    @ParameterizedTest
    @MethodSource("examples")
    void writesTheResult(Path example) throws IOException {
        String text = Files.readString(example);
        String firstLine = text.lines().findFirst().orElseThrow();
        assertThat(firstLine).startsWith(DATA);
        Dataset data = DatasetFactory.create();
        RDFDataMgr.read(data, BOOK.resolve("data").resolve(firstLine.substring(DATA.length()).strip()).toString());
        Files.createDirectories(RESULTS);
        String name = example.getFileName().toString();
        if (name.endsWith(".ttl")) {
            Graph shapes = RDFParser.fromString(text, Lang.TURTLE).toGraph();
            var report = ShaclValidator.get().validate(shapes, data.asDatasetGraph().getDefaultGraph());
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

    private static void write(String name, java.util.function.Consumer<java.io.OutputStream> writer) throws IOException {
        try (var out = Files.newOutputStream(RESULTS.resolve(name))) {
            writer.accept(out);
        }
    }
}
