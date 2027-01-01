package io.github.arnebdt.cimnemom.core.exchange;

import de.soptim.opencgmes.cimxml.graph.CimHeaderForm;
import de.soptim.opencgmes.cimxml.graph.CimModelHeader;
import io.github.arnebdt.cimnemom.core.grid.Problem;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;

/**
 * What a full model tells about itself.
 *
 * @param profiles the identifiers of its profiles
 * @param time     the scenario time or the start of its validity, or null
 * @param created  or null
 */
record Header(String model, String authority, List<String> profiles, Instant time, Instant created, Graph graph) {

    static Header of(CimModelHeader header) {
        if (header == null) {
            throw new Problem("no-header", Map.of());
        }
        if (header.isDifferenceModel()) {
            throw new Problem("difference-model", Map.of());
        }
        var model = header.getModel();
        var form = CimHeaderForm.of(header, model).orElseThrow(() -> new Problem("no-header", Map.of()));
        var authority = texts(header, model, form.identity()).findFirst().orElseThrow(() -> new Problem("no-authority", Map.of()));
        var profiles = header.getProfiles().stream().map(Header::text).sorted().toList();
        return new Header(text(model), authority, profiles, time(header, model, form.start()), time(header, model, form.created()), header);
    }

    private static Stream<String> texts(Graph header, Node model, Node property) {
        return header.stream(model, property, Node.ANY).map(Triple::getObject).map(Header::text);
    }

    private static String text(Node node) {
        return (node.isLiteral() ? node.getLiteralLexicalForm() : node.toString()).strip();
    }

    /** A time without a zone is in UTC. The standard demands this for all times of a header. */
    private static Instant time(Graph header, Node model, Node property) {
        var text = texts(header, model, property).findFirst();
        if (text.isEmpty()) {
            return null;
        }
        try {
            var time = DateTimeFormatter.ISO_DATE_TIME.parseBest(text.get(), Instant::from, LocalDateTime::from);
            return time instanceof Instant instant ? instant : ((LocalDateTime) time).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException e) {
            throw new Problem("wrong-time", Map.of("time", text.get()));
        }
    }
}
