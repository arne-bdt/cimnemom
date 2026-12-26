package io.github.arnebdt.cimnemom.nmm.context;

import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The parameters that select a context.
 *
 * @param selector     the commit, or the time of the knowledge
 * @param authorities  the authorities, or an empty list for all
 * @param scenarioTime the scenario time, or null if the client does not give it
 * @param start        the profile whose newest data is the start, or null for the newest inputs
 * @param version      the version of the exchanged models, or null
 * @param models       the identifiers of exchanged models, or an empty list
 */
// [impl->dsn~context-parameters~1]
public record ContextRequest(Selector selector, List<String> authorities, Instant scenarioTime, String start, String version, List<String> models) {

    /** The names of the parameters for the context, without the parameters for the commit. */
    private static final List<String> NAMES = List.of("mas", "scenarioTime", "start", "version", "model");

    public ContextRequest {
        if ((start == null ? 0 : 1) + (version == null ? 0 : 1) + (models.isEmpty() ? 0 : 1) > 1) {
            throw new VersionException(Code.INVALID, "Use only one of the parameters start, version and model.");
        }
        if (!models.isEmpty() && (!authorities.isEmpty() || scenarioTime != null)) {
            throw new VersionException(Code.INVALID, "The parameter model selects the context alone. Do not use it with mas or scenarioTime.");
        }
    }

    /** Test if the client selected a context. */
    public boolean isExplicit() {
        return !authorities.isEmpty() || scenarioTime != null || start != null || version != null || !models.isEmpty();
    }

    public static ContextRequest of(Map<String, List<String>> parameters) {
        var time = one(parameters, "scenarioTime");
        return new ContextRequest(
                Selector.parse(one(parameters, "branch"), one(parameters, "commit"), one(parameters, "tag"), one(parameters, "asOf")),
                parameters.getOrDefault("mas", List.of()).stream().map(String::strip).distinct().toList(),
                time == null ? null : Part.parseTime(time), one(parameters, "start"), one(parameters, "version"),
                parameters.getOrDefault("model", List.of()).stream().map(id -> id.contains(":") ? id : "urn:uuid:" + id.replaceFirst("^_", "")).distinct().toList());
    }

    private static String one(Map<String, List<String>> parameters, String name) {
        var values = parameters.getOrDefault(name, List.of());
        if (values.size() > 1) {
            throw new VersionException(Code.INVALID, "Use the parameter " + name + " only one time.");
        }
        return values.isEmpty() ? null : values.getFirst();
    }

    /** Read parameters from an address or from a form. */
    public static Map<String, List<String>> parameters(String... encoded) {
        var parameters = new LinkedHashMap<String, List<String>>();
        for (var text : encoded) {
            for (var parameter : text == null || text.isEmpty() ? new String[0] : text.split("&")) {
                var parts = parameter.split("=", 2);
                try {
                    parameters.computeIfAbsent(URLDecoder.decode(parts[0], StandardCharsets.UTF_8), name -> new ArrayList<>())
                            .add(parts.length < 2 ? "" : URLDecoder.decode(parts[1], StandardCharsets.UTF_8));
                } catch (IllegalArgumentException e) {
                    throw new VersionException(Code.INVALID, "This parameter is not encoded correctly: " + parts[0]);
                }
            }
        }
        return parameters;
    }

    /** The parameters for a link to the report of the context. */
    String query() {
        var text = new StringBuilder();
        authorities.forEach(authority -> text.append("&mas=").append(StoreClient.encode(authority)));
        models.forEach(model -> text.append("&model=").append(StoreClient.encode(model)));
        if (scenarioTime != null) {
            text.append("&scenarioTime=").append(StoreClient.encode(scenarioTime.toString()));
        }
        if (start != null) {
            text.append("&start=").append(StoreClient.encode(start));
        }
        if (version != null) {
            text.append("&version=").append(StoreClient.encode(version));
        }
        return text.toString();
    }

    static boolean isParameter(String name) {
        return NAMES.contains(name);
    }
}
