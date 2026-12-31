package io.github.arnebdt.cimnemom.store.query;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Iterator;
import java.util.function.Function;
import org.apache.jena.atlas.lib.Cache;
import org.apache.jena.graph.Node;
import org.apache.jena.sparql.expr.NodeValue;

/**
 * The values that Jena remembers for the functions of all queries. Jena keeps the last 10,000 ones until the end of the process, also after the end of their query. Without this
 * class, some long texts of old queries would fill the memory.
 */
// [impl->dsn~function-limits~2]
final class NodeValues {

    private static final MethodHandle MAKER;

    static {
        try {
            MAKER = MethodHandles.privateLookupIn(NodeValue.class, MethodHandles.lookup()).findStatic(NodeValue.class, "nodeToNodeValueMaker", MethodType.methodType(NodeValue.class, Node.class));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("This version of Apache Jena makes its values in a different way.", e);
        }
    }

    private NodeValues() {
    }

    /** Jena has no setting for this. */
    @SuppressWarnings("unchecked")
    static void restrict() {
        try {
            var field = MethodHandles.privateLookupIn(NodeValue.class, MethodHandles.lookup()).findStaticVarHandle(NodeValue.class, "nodeValueCache", Cache.class);
            var known = (Cache<Node, NodeValue>) field.getVolatile();
            if (!(known instanceof ShortValues)) {
                field.setVolatile(new ShortValues(known));
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("This version of Apache Jena remembers its values in a different way.", e);
        }
    }

    /** @return a new object with the same value. Jena does not remember it. */
    static NodeValue copy(NodeValue value) {
        try {
            return (NodeValue) MAKER.invokeExact(value.asNode());
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException(e);
        }
    }

    private static boolean isShort(Node node) {
        return !node.isLiteral() && !node.isURI() || (node.isURI() ? node.getURI() : node.getLiteralLexicalForm()).length() <= QueryLimits.current().remembered();
    }

    private record ShortValues(Cache<Node, NodeValue> values) implements Cache<Node, NodeValue> {
        @Override
        public NodeValue get(Node node, Function<Node, NodeValue> maker) {
            return isShort(node) ? values.get(node, maker) : maker.apply(node);
        }

        @Override
        public void put(Node node, NodeValue value) {
            if (isShort(node)) {
                values.put(node, value);
            }
        }

        @Override
        public boolean containsKey(Node node) {
            return values.containsKey(node);
        }

        @Override
        public NodeValue getIfPresent(Node node) {
            return values.getIfPresent(node);
        }

        @Override
        public void remove(Node node) {
            values.remove(node);
        }

        @Override
        public Iterator<Node> keys() {
            return values.keys();
        }

        @Override
        public boolean isEmpty() {
            return values.isEmpty();
        }

        @Override
        public void clear() {
            values.clear();
        }

        @Override
        public long size() {
            return values.size();
        }
    }
}
