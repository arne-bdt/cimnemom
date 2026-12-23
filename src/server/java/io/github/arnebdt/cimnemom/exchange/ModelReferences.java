package io.github.arnebdt.cimnemom.exchange;

import java.io.ByteArrayOutputStream;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.regex.Pattern;

/**
 * Corrects the references to other models in the header of a CIMXML document.
 *
 * <p>OpenCGMES writes each reference as "#_ID". This is correct for objects. A reference to a model needs "urn:uuid:ID".
 */
final class ModelReferences extends FilterOutputStream {

    private static final Pattern END_OF_HEADER = Pattern.compile("</md:FullModel>|<dm:(preconditions|forwardDifferences|reverseDifferences)");
    private static final Pattern REFERENCE = Pattern.compile("(<md:Model\\.(?:Supersedes|DependentOn) rdf:resource=\")#_");

    private ByteArrayOutputStream header = new ByteArrayOutputStream();

    ModelReferences(OutputStream out) {
        super(out);
    }

    @Override
    public void write(int value) throws IOException {
        write(new byte[] {(byte) value}, 0, 1);
    }

    @Override
    public void write(byte[] buffer, int offset, int length) throws IOException {
        if (header == null) {
            out.write(buffer, offset, length);
            return;
        }
        header.write(buffer, offset, length);
        // ISO-8859-1 keeps each byte, also if the buffer ends in the middle of a character.
        if (END_OF_HEADER.matcher(header.toString(StandardCharsets.ISO_8859_1)).find()) {
            writeHeader();
        }
    }

    private void writeHeader() throws IOException {
        var text = REFERENCE.matcher(header.toString(StandardCharsets.ISO_8859_1)).replaceAll("$1urn:uuid:");
        header = null;
        out.write(text.getBytes(StandardCharsets.ISO_8859_1));
    }

    /** Write all data. The other stream stays open. */
    void finish() throws IOException {
        if (header != null) {
            writeHeader();
        }
        out.flush();
    }
}
