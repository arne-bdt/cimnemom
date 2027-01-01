package io.github.arnebdt.cimnemom.store.query;

import java.util.Map;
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
    private static final String OLD_LIBRARY = "http://jena.hpl.hp.com/ARQ/";
    private static final String LIBRARY = "http://jena.apache.org/ARQ/";
    private static final String MATCHES = "http://www.w3.org/2005/xpath-functions#matches";

    private Functions() {
    }

    /** Texts of this type contain lists and maps. Jena has functions that make them longer without a limit. They are not a part of SPARQL. */
    private static final String COMPOSITE = CDT.CDTFunctionLibraryURI;
    /** Jena gives priority to its own classes for these names. */
    private static final Map<String, PropertyFunctionFactory> PROPERTIES = Map.of(ARQConstants.ARQPropertyFunctionLibraryURI + "concat", name -> new LimitedFunctions.Joined(),
            ARQConstants.ARQPropertyFunctionLibraryURI + "strSplit", name -> new LimitedFunctions.Split());

    /** Jena also accepts its old names. Without this change, an old name would use a function without its limits. */
    private static String present(String name) {
        return name.replace(OLD_LIBRARY, LIBRARY);
    }

    /** Remove the access to classes for all queries, updates and shapes of this process. */
    public static void restrict() {
        var functions = new FunctionRegistry() {
            @Override
            public FunctionFactory get(String name) {
                return getFunctionFactory(name);
            }

            @Override
            public FunctionFactory getFunctionFactory(String name) {
                return name.startsWith(CLASS) ? null : super.getFunctionFactory(present(name));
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
        functions.put(MATCHES, name -> new LimitedFunctions.Matches());
        FunctionRegistry.set(ARQ.getContext(), functions);
        NodeValues.restrict();

        var properties = new PropertyFunctionRegistry() {
            @Override
            public boolean manages(String name) {
                return !name.startsWith(CLASS) && super.manages(present(name));
            }

            @Override
            public PropertyFunctionFactory get(String name) {
                var property = present(name);
                return name.startsWith(CLASS) ? null : PROPERTIES.containsKey(property) ? PROPERTIES.get(property) : super.get(property);
            }
        };
        var knownProperties = PropertyFunctionRegistry.get();
        knownProperties.keys().forEachRemaining(name -> properties.put(name, knownProperties.get(name)));
        PropertyFunctionRegistry.set(ARQ.getContext(), properties);
    }
}
