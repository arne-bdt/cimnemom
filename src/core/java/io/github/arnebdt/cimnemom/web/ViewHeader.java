package io.github.arnebdt.cimnemom.web;

import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.GZIPInputStream;
import java.util.zip.GZIPOutputStream;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * The HTTP header that contains a view. It is JSON, compressed with gzip and encoded with Base64.
 *
 * <p>A header operates with each request in the same way. The body of a request often contains a query or data.
 */
// [impl->dsn~views~1]
public final class ViewHeader {

    public static final String NAME = "SPARQL-VC-View";
    /** The servers accept headers of 256 KB. The other headers need some space also. */
    private static final int MAX_LENGTH = 200_000;
    /** A small header can become a very large text. */
    private static final int MAX_CONTENT = 20_000_000;
    private static final JsonMapper JSON = JsonMapper.shared();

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
        var bytes = new ByteArrayOutputStream();
        try (var zip = new GZIPOutputStream(bytes)) {
            zip.write(JSON.writeValueAsBytes(content));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        var text = Base64.getEncoder().encodeToString(bytes.toByteArray());
        if (text.length() > MAX_LENGTH) {
            throw new VersionException(Code.INVALID, "The context contains too many models for one request. Select fewer authorities.");
        }
        return text;
    }

    public static Content decode(String header) {
        try (var zip = new GZIPInputStream(new ByteArrayInputStream(Base64.getDecoder().decode(header)))) {
            var bytes = zip.readNBytes(MAX_CONTENT + 1);
            if (bytes.length > MAX_CONTENT) {
                throw new VersionException(Code.INVALID, "The view is too large.");
            }
            return JSON.readValue(bytes, Content.class);
        } catch (IOException | IllegalArgumentException | JacksonException e) {
            throw new VersionException(Code.INVALID, "The header " + NAME + " is not correct: " + e.getMessage());
        }
    }
}
