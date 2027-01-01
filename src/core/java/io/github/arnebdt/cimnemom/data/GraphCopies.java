package io.github.arnebdt.cimnemom.data;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;

/**
 * A request to copy complete graphs from other datasets, together with other changes.
 *
 * @param sources the graphs of each other dataset. Each name of a graph occurs only one time.
 * @param changes the other changes for the same commit
 */
// [impl->dsn~graph-copies~2]
public record GraphCopies(List<Source> sources, Changes changes) {

    /**
     * @param dataset the name of the other dataset
     * @param graphs  the names of the graphs, each with the commit of the other dataset that contains the correct version
     */
    public record Source(String dataset, Map<Node, UUID> graphs) {
    }

    public GraphCopies {
        var names = new HashSet<Node>();
        sources.stream().flatMap(source -> source.graphs().keySet().stream()).filter(name -> !names.add(name)).findFirst().ifPresent(name -> {
            throw new VersionException(Code.INVALID, "The request contains the graph " + name + " from two datasets.");
        });
    }

    /** The names of the other datasets. */
    public List<String> names() {
        return sources.stream().map(Source::dataset).toList();
    }

    /** The first bytes: "CNG2". */
    private static final int COPIES = 0x434e4732;

    public void write(OutputStream target) {
        try {
            var out = new DataOutputStream(target);
            out.writeInt(COPIES);
            out.writeInt(sources.size());
            for (var source : sources) {
                out.writeUTF(source.dataset());
                out.writeInt(source.graphs().size());
                for (var graph : source.graphs().entrySet()) {
                    out.writeUTF(graph.getKey().getURI());
                    out.writeLong(graph.getValue().getMostSignificantBits());
                    out.writeLong(graph.getValue().getLeastSignificantBits());
                }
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
            var sources = new ArrayList<Source>();
            for (int count = in.readInt(); count > 0; count--) {
                var name = in.readUTF();
                var graphs = new LinkedHashMap<Node, UUID>();
                for (int number = in.readInt(); number > 0; number--) {
                    graphs.put(NodeFactory.createURI(in.readUTF()), new UUID(in.readLong(), in.readLong()));
                }
                sources.add(new Source(name, graphs));
            }
            return new GraphCopies(sources, Blobs.readChanges(in));
        } catch (IOException e) {
            throw new VersionException(Code.INVALID, "The copies in the binary format are not complete: " + e.getMessage());
        }
    }
}
