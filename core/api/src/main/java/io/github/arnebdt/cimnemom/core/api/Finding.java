package io.github.arnebdt.cimnemom.core.api;

import java.util.List;
import java.util.Map;
import org.apache.jena.graph.Node;

/**
 * One message of a check. The page makes the sentence in the language of the user.
 *
 * @param code    names the sentence in the texts of the component
 * @param values  the words and numbers in the sentence
 * @param objects what the message is about, with the most important object first
 */
public record Finding(String code, Map<String, String> values, List<Node> objects) {

    public Finding {
        values = Map.copyOf(values);
        objects = List.copyOf(objects);
    }
}
