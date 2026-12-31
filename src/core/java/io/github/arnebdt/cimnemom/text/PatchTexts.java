package io.github.arnebdt.cimnemom.text;

import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.io.InputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.riot.SysRIOT;
import org.apache.jena.riot.system.ErrorHandlerFactory;
import org.apache.jena.riot.system.RiotLib;
import org.apache.jena.riot.tokens.Token;
import org.apache.jena.riot.tokens.TokenType;
import org.apache.jena.riot.tokens.Tokenizer;
import org.apache.jena.riot.tokens.TokenizerText;

/**
 * Reads RDF Patch. The reader of Jena makes {@code <a>} from each name {@code a:...}, and it removes the first character of the label of a blank node.
 * Thus different objects become one, without an error.
 */
// [impl->dsn~patch-names~1]
// JENA-WORKAROUND patch-prefixes
// JENA-WORKAROUND patch-labels
public final class PatchTexts {

    private final Tokenizer tokens;
    private final NameLimit limit = new NameLimit(() -> this.bytes);
    private long bytes;
    private final Map<String, String> prefixes = new HashMap<>();
    /** The prefixes that a row defines for one graph only. */
    private final Set<String> ofGraphs = new HashSet<>();
    private final Changes changes;

    private PatchTexts(InputStream in, Changes changes) {
        this.changes = changes;
        tokens = TokenizerText.create().source(new CountedInput(in, number -> bytes += number)).errorHandler(ErrorHandlerFactory.errorHandlerExceptionOnError()).build();
    }

    /** Read RDF Patch. Transactions in the patch have no effect: a commit is always complete. */
    public static Changes read(InputStream patch) {
        var changes = new Changes();
        var reader = new PatchTexts(patch, changes);
        while (reader.tokens.hasNext()) {
            reader.row();
        }
        return changes;
    }

    private void row() {
        var code = tokens.next();
        switch (code.isWord() ? code.getImage() : "") {
            case "A" -> {
                var triple = triple();
                changes.in(graph()).add(triple);
            }
            case "D" -> {
                var triple = triple();
                changes.in(graph()).delete(triple);
            }
            case "PA" -> addPrefix();
            case "PD" -> {
                var name = prefix();
                if (graph() == null) {
                    prefixes.remove(name);
                }
            }
            case "H" -> {
                next();
                node();
                end();
            }
            case "TX", "TB", "TC", "Z" -> end();
            case "TA" -> throw error(code, "The patch contains an aborted transaction (TA).");
            default -> throw error(code, "A row of a patch must start with one of the codes H, TX, TC, TA, PA, PD, A, D or Z.");
        }
    }

    private void addPrefix() {
        var name = prefix();
        var token = next();
        if (!token.isString() && !token.isIRI()) {
            throw error(token, "The address of a prefix must be a name in angle brackets.");
        }
        var address = token.isString() ? token.getImage() : node(token).toString();
        if (graph() == null) {
            prefixes.put(name, address);
        } else {
            ofGraphs.add(name);
        }
    }

    private String prefix() {
        var token = next();
        if (!token.isString()) {
            throw error(token, "The name of a prefix must have quotation marks.");
        }
        return token.getImage();
    }

    /** Read the last part of a row. The result is null if the row names no graph. */
    private Node graph() {
        var token = next(true);
        if (token.hasType(TokenType.DOT)) {
            return null;
        }
        var graph = node(token);
        end();
        return graph;
    }

    private void end() {
        var token = next(true);
        if (!token.hasType(TokenType.DOT)) {
            throw error(token, "A row of a patch must end with a dot.");
        }
    }

    private Token next() {
        return next(false);
    }

    private Token next(boolean canEnd) {
        if (!tokens.hasNext()) {
            throw new VersionException(Code.INVALID, "The last row of the patch is not complete.");
        }
        var token = tokens.next();
        if (!canEnd && token.hasType(TokenType.DOT)) {
            throw error(token, "The row is too short.");
        }
        return token;
    }

    private Triple triple() {
        var subject = node();
        var predicate = node();
        var object = node();
        if (!(subject.isURI() || subject.isBlank()) || !predicate.isURI()) {
            throw new VersionException(Code.INVALID, "This is not an RDF statement: " + subject + " " + predicate + " " + object);
        }
        return Triple.create(subject, predicate, object);
    }

    private Node node() {
        return node(next());
    }

    private Node node(Token token) {
        if (token.hasType(TokenType.IRI)) {
            // The form <_:label> is a blank node.
            return RiotLib.createIRIorBNode(token.getImage());
        }
        if (token.hasType(TokenType.PREFIXED_NAME)) {
            return NodeFactory.createURI(complete(token));
        }
        if (token.hasType(TokenType.L_TRIPLE)) {
            var triple = triple();
            var end = next();
            if (!end.hasType(TokenType.R_TRIPLE)) {
                throw error(end, "The end of a triple term is missing.");
            }
            return NodeFactory.createTripleTerm(triple);
        }
        var datatype = token.hasType(TokenType.LITERAL_DT) ? token.getSubToken2() : null;
        var node = datatype != null && datatype.hasType(TokenType.PREFIXED_NAME)
                ? new Token(TokenType.LITERAL_DT, token.getImage()).setSubToken1(token.getSubToken1()).setSubToken2(new Token(TokenType.IRI, complete(datatype))).asNode()
                : token.asNode();
        if (node == null || !node.isConcrete()) {
            throw error(token, "This is not an RDF term: " + token.text());
        }
        return node;
    }

    /** Replace the prefix of a name. */
    private String complete(Token token) {
        var prefix = token.getImage();
        if (ofGraphs.contains(prefix)) {
            throw error(token, "The patch defines the prefix \"" + prefix + "\" for one graph (a row PA with a graph). Thus the meaning of the short name is not clear. Write the complete name.");
        }
        var address = prefixes.get(prefix);
        if (address == null) {
            throw error(token, "The patch uses the prefix \"" + prefix + "\", but no row PA before this row defines it. Add this row, or write the complete name.");
        }
        limit.add(address.length() + token.getImage2().length());
        return address + token.getImage2();
    }

    private static VersionException error(Token token, String message) {
        return new VersionException(Code.INVALID, SysRIOT.fmtMessage(message, token.getLine(), token.getColumn()));
    }
}
