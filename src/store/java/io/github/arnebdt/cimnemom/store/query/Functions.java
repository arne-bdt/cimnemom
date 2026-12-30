package io.github.arnebdt.cimnemom.store.query;

import org.apache.jena.cdt.CDT;
import org.apache.jena.query.ARQ;
import org.apache.jena.sparql.ARQConstants;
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

    /** Texts of this type contain lists and maps. Jena has functions that make them longer without a limit. They are not a part of SPARQL. */
    private static final String COMPOSITE = CDT.CDTFunctionLibraryURI;
    private static final String CONCAT = ARQConstants.ARQPropertyFunctionLibraryURI + "concat";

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
        known.keys().forEachRemaining(name -> {
            if (!name.startsWith(COMPOSITE)) {
                functions.put(name, known.getFunctionFactory(name));
            }
        });
        // Jena loads some of these functions only at their first use.
        LimitedFunctions.NAMED.forEach((name, examination) -> functions.put(name, LimitedFunctions.limited(known.getFunctionFactory(name), examination)));
        FunctionRegistry.set(ARQ.getContext(), functions);

        var properties = new PropertyFunctionRegistry() {
            @Override
            public boolean manages(String name) {
                return !name.startsWith(CLASS) && super.manages(name);
            }

            @Override
            public PropertyFunctionFactory get(String name) {
                // Jena gives priority to its own class for this name.
                return name.startsWith(CLASS) ? null : name.equals(CONCAT) ? property -> new LimitedFunctions.Joined() : super.get(name);
            }
        };
        var knownProperties = PropertyFunctionRegistry.get();
        knownProperties.keys().forEachRemaining(name -> properties.put(name, knownProperties.get(name)));
        PropertyFunctionRegistry.set(ARQ.getContext(), properties);
    }
}
