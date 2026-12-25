package io.github.arnebdt.cimnemom.web;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * The HTTP header that contains a view. It is JSON, compressed with gzip and encoded with Base64.
 *
 * <p>A header operates with each request in the same way. The body of a request often contains a query or data.
 */
// [impl->dsn~views~1]
public final class ViewHeader {

    public static final String NAME = "SPARQL-VC-View";

    /** One stored graph. The commit is null if the graph comes from the commit of the request. */
    public record Part(String graph, UUID commit) {
    }

    /**
     * The content of a view.
     *
     * @param graphs the names, and the stored graphs that they show
     * @param hidden the starts of the names of stored graphs that a list of all graphs does not contain
     * @param data   more graphs, as N-Quads
     */
    public record Content(Map<String, List<Part>> graphs, List<String> hidden, String data) {
        public Content {
            graphs = graphs == null ? Map.of() : graphs;
            hidden = hidden == null ? List.of() : hidden;
            data = data == null ? "" : data;
        }
    }

    private ViewHeader() {
    }

    public static String encode(Content content) {
        return HeaderText.encode(content, "The context contains too many models for one request. Select fewer authorities.");
    }

    public static Content decode(String header) {
        return HeaderText.decode(NAME, header, Content.class);
    }
}
