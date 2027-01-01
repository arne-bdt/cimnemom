package io.github.arnebdt.cimnemom.core.store;

import eu.neverblink.jelly.convert.jena.JenaConverterFactory;
import eu.neverblink.jelly.convert.jena.riot.JellyLanguage;
import eu.neverblink.jelly.convert.jena.riot.JellyReader;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Iterator;
import java.util.function.Consumer;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;
import java.util.zip.InflaterInputStream;
import org.apache.jena.graph.Triple;
import org.apache.jena.riot.system.StreamRDFBase;
import org.apache.jena.riot.system.StreamRDFWriter;
import org.apache.jena.sparql.util.Context;

/** Statements as bytes in the database: the standard format Jelly, compressed with Deflate. */
final class Jelly {

    private static final int BUFFER = 1 << 16;

    private Jelly() {
    }

    static byte[] write(Iterator<Triple> triples) {
        var bytes = new ByteArrayOutputStream();
        // The fastest level is sufficient, because Jelly does not repeat names.
        var deflater = new Deflater(Deflater.BEST_SPEED);
        try (var out = new DeflaterOutputStream(bytes, deflater, BUFFER)) {
            var writer = StreamRDFWriter.getWriterStream(out, JellyLanguage.JELLY);
            writer.start();
            triples.forEachRemaining(writer::triple);
            writer.finish();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        } finally {
            deflater.end();
        }
        return bytes.toByteArray();
    }

    static void read(byte[] bytes, Consumer<Triple> target) {
        try (var in = new InflaterInputStream(new ByteArrayInputStream(bytes))) {
            new JellyReader(JenaConverterFactory.getInstance()).read(in, null, null, new StreamRDFBase() {
                @Override
                public void triple(Triple triple) {
                    target.accept(triple);
                }
            }, Context.emptyContext());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
