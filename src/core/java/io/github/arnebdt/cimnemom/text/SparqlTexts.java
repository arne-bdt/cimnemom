package io.github.arnebdt.cimnemom.text;

import io.github.arnebdt.cimnemom.version.VersionException;
import java.util.List;
import java.util.function.Consumer;
import org.apache.jena.query.Query;
import org.apache.jena.query.QueryException;
import org.apache.jena.query.QueryFactory;
import org.apache.jena.query.Syntax;
import org.apache.jena.shared.PrefixMapping;
import org.apache.jena.shared.impl.PrefixMappingImpl;
import org.apache.jena.sparql.core.Prologue;
import org.apache.jena.update.UpdateException;
import org.apache.jena.update.UpdateFactory;
import org.apache.jena.update.UpdateRequest;

/** Reads queries and updates with the limit for their names. */
// [impl->dsn~name-growth~1]
public final class SparqlTexts {

    private SparqlTexts() {
    }

    /** @param base the base for relative names, or null */
    public static Query query(String text, String base) {
        var names = new Names(text);
        var query = new Query() {
            @Override
            public void setBaseURI(String uri) {
                names.addBase(uri);
                super.setBaseURI(uri);
            }

            @Override
            public Prologue copy() {
                return names.copy(this);
            }
        };
        query.setPrefixMapping(names.prefixes());
        QueryFactory.parse(query, text, base, Syntax.defaultQuerySyntax);
        query.setPrefixMapping(plain(query));
        return query;
    }

    /** @param base the base for relative names, or null */
    public static UpdateRequest update(String text, String base) {
        var names = new Names(text);
        var update = new UpdateRequest() {
            @Override
            public void setBaseURI(String uri) {
                names.addBase(uri);
                super.setBaseURI(uri);
            }

            @Override
            public Prologue copy() {
                return names.copy(this);
            }
        };
        update.setPrefixMapping(names.prefixes());
        UpdateFactory.parse(update, text, base);
        update.setPrefixMapping(plain(update));
        return update;
    }

    /** Examine the names of a query or an update that a library reads again. A different error has no effect here, because the library gives a better message. */
    public static void examine(String text) {
        for (var parser : List.<Consumer<String>>of(item -> query(item, null), item -> update(item, null))) {
            try {
                parser.accept(text);
            } catch (QueryException | UpdateException e) {
                if (e.getCause() instanceof VersionException cause) {
                    throw cause;
                }
            }
        }
    }

    private static PrefixMapping plain(Prologue text) {
        return new PrefixMappingImpl().setNsPrefixes(text.getPrefixMapping().getNsPrefixMap());
    }

    /** Counts the names of one text while the parser reads it. */
    private static final class Names {
        private final NameLimit limit;
        /** The number of names between angle brackets. Each of them can use the base. */
        private final long references;

        Names(String text) {
            limit = new NameLimit(text::length);
            references = text.chars().filter(character -> character == '<').count();
        }

        void addBase(String uri) {
            add(uri == null ? 0 : uri.length() * references);
        }

        private void add(long characters) {
            try {
                limit.add(characters);
            } catch (VersionException e) {
                // The parser accepts only its own errors. It writes all other ones into the log, with each call.
                throw new QueryException(e.getMessage(), e);
            }
        }

        PrefixMapping prefixes() {
            return new PrefixMappingImpl() {
                @Override
                public String getNsPrefixURI(String prefix) {
                    var uri = super.getNsPrefixURI(prefix);
                    if (uri != null) {
                        add(uri.length());
                    }
                    return uri;
                }
            };
        }

        /** The parser makes a copy for each query in a query. */
        Prologue copy(Prologue original) {
            return new Prologue(prefixes().setNsPrefixes(original.getPrefixMapping().getNsPrefixMap()), original.getResolver());
        }
    }
}
