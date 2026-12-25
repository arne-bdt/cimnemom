package io.github.arnebdt.cimnemom.data;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;

/**
 * A request to copy complete graphs from a different dataset, together with other changes.
 *
 * @param source  the name of the other dataset
 * @param graphs  the names of the graphs, each with the commit of the other dataset that contains the correct version
 * @param changes the other changes for the same commit
 */
// [impl->dsn~graph-copies~1]
public record GraphCopies(String source, Map<Node, UUID> graphs, Changes changes) {

    /** The first bytes: "CNG1". */
    private static final int COPIES = 0x434e4731;

    public void write(OutputStream target) {
        try {
            var out = new DataOutputStream(target);
            out.writeInt(COPIES);
            out.writeUTF(source);
            out.writeInt(graphs.size());
            for (var graph : graphs.entrySet()) {
                out.writeUTF(graph.getKey().getURI());
                out.writeLong(graph.getValue().getMostSignificantBits());
                out.writeLong(graph.getValue().getLeastSignificantBits());
            }
            out.flush();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Blobs.writeChanges(changes, target);
    }

    public static GraphCopies read(InputStream source) {
        try {
            var in = new DataInputStream(source);
            if (in.readInt() != COPIES) {
                throw new VersionException(Code.INVALID, "The request does not contain copies in the binary format.");
            }
            var name = in.readUTF();
            var graphs = new LinkedHashMap<Node, UUID>();
            for (int number = in.readInt(); number > 0; number--) {
                graphs.put(NodeFactory.createURI(in.readUTF()), new UUID(in.readLong(), in.readLong()));
            }
            return new GraphCopies(name, graphs, Blobs.readChanges(in));
        } catch (IOException e) {
            throw new VersionException(Code.INVALID, "The copies in the binary format are not complete: " + e.getMessage());
        }
    }
}
