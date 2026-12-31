package io.github.arnebdt.cimnemom.store.query;

import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.web.Terms;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.query.Query;
import org.apache.jena.sparql.core.Var;
import org.apache.jena.sparql.engine.binding.Binding;
import org.apache.jena.sparql.engine.binding.BindingFactory;
import org.apache.jena.sparql.modify.request.UpdateWithUsing;
import org.apache.jena.sparql.syntax.Element;
import org.apache.jena.sparql.syntax.ElementData;
import org.apache.jena.sparql.syntax.syntaxtransform.ElementTransformCopyBase;
import org.apache.jena.sparql.syntax.syntaxtransform.ExprTransformApplyElementTransform;
import org.apache.jena.sparql.syntax.syntaxtransform.QueryTransformOps;
import org.apache.jena.sparql.syntax.syntaxtransform.UpdateTransformOps;
import org.apache.jena.update.UpdateRequest;

/**
 * Values for the variables of a query or an update.
 *
 * <p>The server puts the values into the query after it read the query. Each value is one RDF term, thus it cannot change
 * the structure of the query. The values replace a variable, or they become the rows of an empty block, for example
 * {@code VALUES ?s { }}.
 */
// [impl->dsn~sparql-parameters~1]
public record Parameters(Map<Var, List<Node>> values) {

    public static final Parameters NONE = new Parameters(Map.of());
    /** A short value for the search of a variable. The text of a query with a long value at many places would need much memory. */
    // [impl->dsn~name-growth~3]
    private static final Node MARK = NodeFactory.createURI("urn:cimnemom:value");
    private static final Pattern NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    /** @param request the parameters of a request. The names of the variables start with a dollar sign. */
    public static Parameters of(Map<String, String[]> request) {
        var values = new LinkedHashMap<Var, List<Node>>();
        request.forEach((name, texts) -> {
            if (name.startsWith("$")) {
                if (!NAME.matcher(name.substring(1)).matches()) {
                    throw new VersionException(Code.INVALID, "The parameter " + name + " does not have the name of a variable.");
                }
                values.put(Var.alloc(name.substring(1)), Stream.of(texts).map(text -> term(name, text)).toList());
            }
        });
        return new Parameters(values);
    }

    private static Node term(String name, String text) {
        return Terms.parse(text).orElseThrow(() -> new VersionException(Code.INVALID,
                "The value of " + name + " must be one RDF term, for example <urn:uuid:1>, \"text\" or 1.5."));
    }

    Query apply(Query query) {
        if (values.isEmpty()) {
            return query;
        }
        // Jena also gives the block at the end of a query to the transformation.
        var blocks = new Blocks();
        var result = QueryTransformOps.transform(query, blocks, new ExprTransformApplyElementTransform(blocks));
        for (var value : single(blocks.used).entrySet()) {
            requireChange(value.getKey(), result, QueryTransformOps.replaceVars(result, Map.of(value.getKey(), MARK)));
            result = QueryTransformOps.replaceVars(result, Map.of(value.getKey(), value.getValue()));
        }
        return result;
    }

    UpdateRequest apply(UpdateRequest update) {
        if (values.isEmpty()) {
            return update;
        }
        var blocks = new Blocks();
        var result = withGraphs(update, UpdateTransformOps.transform(update, blocks, new ExprTransformApplyElementTransform(blocks)));
        for (var value : single(blocks.used).entrySet()) {
            requireChange(value.getKey(), result, withGraphs(result, UpdateTransformOps.transform(result, Map.of(value.getKey(), MARK))));
            result = withGraphs(result, UpdateTransformOps.transform(result, Map.of(value.getKey(), value.getValue())));
        }
        return result;
    }

    // JENA-WORKAROUND update-graphs
    /** Jena 6.4.0 loses WITH, USING and USING NAMED in a transformation. Without them, the update changes a different graph. */
    private static UpdateRequest withGraphs(UpdateRequest before, UpdateRequest after) {
        for (int i = 0; i < before.getOperations().size(); i++) {
            if (before.getOperations().get(i) instanceof UpdateWithUsing from && after.getOperations().get(i) instanceof UpdateWithUsing to && to != from) {
                to.setWithIRI(from.getWithIRI());
                from.getUsing().stream().filter(graph -> !to.getUsing().contains(graph)).forEach(to::addUsing);
                from.getUsingNamed().stream().filter(graph -> !to.getUsingNamed().contains(graph)).forEach(to::addUsingNamed);
            }
        }
        return after;
    }

    /** The values that are not in a block. */
    private Map<Var, Node> single(Set<Var> used) {
        var single = new LinkedHashMap<Var, Node>();
        values.forEach((variable, nodes) -> {
            if (!used.contains(variable)) {
                if (nodes.size() > 1) {
                    throw new VersionException(Code.INVALID, "The parameter $" + variable.getName() + " has more than one value. The query needs the empty block VALUES "
                            + variable + " { }.");
                }
                single.put(variable, nodes.getFirst());
            }
        });
        return single;
    }

    /** A value without a variable is probably an error of the client. */
    private static void requireChange(Var variable, Object before, Object after) {
        if (after.toString().equals(before.toString())) {
            throw new VersionException(Code.INVALID, "The query does not contain the variable " + variable + ".");
        }
    }

    /** Writes the values into the empty blocks. */
    private final class Blocks extends ElementTransformCopyBase {
        private final Set<Var> used = new HashSet<>();

        @Override
        public Element transform(ElementData data) {
            return data.getRows().isEmpty() ? new ElementData(data.getVars(), rows(data.getVars())) : data;
        }

        /** Without a value for a block, it stays empty. Then the query finds nothing, and an update changes nothing. */
        private List<Binding> rows(List<Var> variables) {
            if (variables.stream().noneMatch(values::containsKey)) {
                return List.of();
            }
            var sizes = variables.stream().map(variable -> values.getOrDefault(variable, List.of()).size()).distinct().toList();
            if (sizes.size() > 1) {
                throw new VersionException(Code.INVALID, "The variables " + variables + " of the block VALUES need the same number of values.");
            }
            used.addAll(variables);
            var rows = new ArrayList<Binding>();
            for (int i = 0; i < sizes.getFirst(); i++) {
                var row = BindingFactory.builder();
                for (var variable : variables) {
                    row.add(variable, values.get(variable).get(i));
                }
                rows.add(row.build());
            }
            return rows;
        }
    }
}
