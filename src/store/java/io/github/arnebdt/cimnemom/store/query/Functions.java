package io.github.arnebdt.cimnemom.store.query;

import org.apache.jena.query.ARQ;
import org.apache.jena.sparql.function.FunctionFactory;
import org.apache.jena.sparql.function.FunctionRegistry;
import org.apache.jena.sparql.pfunction.PropertyFunctionFactory;
import org.apache.jena.sparql.pfunction.PropertyFunctionRegistry;

/** The functions that a query can use. Jena can also load a Java class if its name is in a query. No client needs this. */
// [impl->dsn~no-remote-access~1]
public final class Functions {

    private static final String CLASS = "java:";

    private Functions() {
    }

    /** Remove the access to classes for all queries, updates and shapes of this process. */
    public static void restrict() {
        var functions = new FunctionRegistry() {
            @Override
            public FunctionFactory get(String name) {
                return name.startsWith(CLASS) ? null : super.get(name);
            }

            @Override
            public FunctionFactory getFunctionFactory(String name) {
                return name.startsWith(CLASS) ? null : super.getFunctionFactory(name);
            }
        };
        var known = FunctionRegistry.get();
        known.keys().forEachRemaining(name -> functions.put(name, known.get(name)));
        FunctionRegistry.set(ARQ.getContext(), functions);

        var properties = new PropertyFunctionRegistry() {
            @Override
            public boolean manages(String name) {
                return !name.startsWith(CLASS) && super.manages(name);
            }

            @Override
            public PropertyFunctionFactory get(String name) {
                return name.startsWith(CLASS) ? null : super.get(name);
            }
        };
        var knownProperties = PropertyFunctionRegistry.get();
        knownProperties.keys().forEachRemaining(name -> properties.put(name, knownProperties.get(name)));
        PropertyFunctionRegistry.set(ARQ.getContext(), properties);
    }
}
