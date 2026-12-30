package io.github.arnebdt.cimnemom.web;

import java.util.Optional;
import org.apache.jena.graph.Node;
import org.apache.jena.riot.RiotException;
import org.apache.jena.riot.system.ErrorHandlerFactory;
import org.apache.jena.riot.tokens.TokenizerText;

/** Reads the value of a parameter for a SPARQL query. */
// [impl->dsn~sparql-parameters~1]
public final class Terms {

    private Terms() {
    }

    /** Read one IRI or literal in the syntax of Turtle, without prefixes. The result is empty if the text contains anything else. */
    public static Optional<Node> parse(String text) {
        try {
            var tokens = TokenizerText.create().fromString(text).errorHandler(ErrorHandlerFactory.errorHandlerSimple()).build();
            if (!tokens.hasNext()) {
                return Optional.empty();
            }
            var token = tokens.next();
            var node = token.hasType(org.apache.jena.riot.tokens.TokenType.PREFIXED_NAME) ? null : token.asNode();
            return node == null || !node.isURI() && !node.isLiteral() || tokens.hasNext() ? Optional.empty() : Optional.of(node);
        } catch (RiotException e) {
            return Optional.empty();
        }
    }
}
