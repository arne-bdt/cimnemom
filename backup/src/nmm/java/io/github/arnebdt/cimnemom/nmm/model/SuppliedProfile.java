package io.github.arnebdt.cimnemom.nmm.model;

import de.soptim.opencgmes.cimxml.graph.CimProfile;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.State;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * A profile of cimnemom itself: its RDFS file and its shapes. An administrator adds it to a dataset.
 *
 * <p>Each directory below "supplied-profiles" contains one profile. No other code knows what it describes.
 *
 * @param id     the name of the directory. It is also the name of the shapes.
 * @param rdfs   the RDFS file, with a mark at each place of the CIM namespace
 * @param shapes the shapes in Turtle, with the same mark
 */
// [impl->dsn~supplied-profiles~1]
public record SuppliedProfile(String id, String rdfs, String shapes) {

    private static final String DIRECTORY = "/supplied-profiles/";
    private static final String MARK = "CIM_NAMESPACE";
    private static final List<SuppliedProfile> ALL = readAll();

    /** All profiles that the program contains. */
    public static List<SuppliedProfile> all() {
        return ALL;
    }

    public static SuppliedProfile of(String id) {
        return ALL.stream().filter(profile -> profile.id().equals(id)).findFirst()
                .orElseThrow(() -> new VersionException(Code.NOT_FOUND, "The program supplies no profile " + id + "."));
    }

    private static List<SuppliedProfile> readAll() {
        try {
            var files = new PathMatchingResourcePatternResolver().getResources("classpath*:" + DIRECTORY + "*/profile.rdf");
            return Stream.of(files).map(file -> file.toString().replaceFirst("^.*" + DIRECTORY + "([^/]+)/profile\\.rdf.*$", "$1")).distinct().sorted()
                    .map(id -> new SuppliedProfile(id, text(id + "/profile.rdf"), text(id + "/shapes.ttl"))).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String text(String file) {
        try (var in = SuppliedProfile.class.getResourceAsStream(DIRECTORY + file)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The schema for data that uses this namespace of CIM. */
    public CimProfile schema(String cim) {
        try {
            return Schemas.read(new ByteArrayInputStream(rdfs.replace(MARK, cim).getBytes(StandardCharsets.UTF_8)), id).orElseThrow();
        } catch (VersionException e) {
            throw new VersionException(Code.INVALID, "The profile " + id + " does not operate with the CIM namespace " + cim + ".");
        }
    }

    /** The namespaces of CIM that the other schemas use. The new profile must use one of them. */
    public static List<String> namespaces(Schemas schemas, String name) {
        return schemas.list().stream().filter(info -> !info.isHeader() && !info.name().equals(name)).map(Schemas.Info::cim).distinct().sorted().toList();
    }

    /** The changes that put the shapes into a state. They are empty if the state contains the same shapes. */
    public Changes shapesIn(State state, String cim) {
        var graph = NodeFactory.createURI(ProfileCatalog.SHAPES + id);
        var content = GraphMemFactory.createDefaultGraph();
        RDFParser.fromString(shapes.replace(MARK, cim), Lang.TURTLE).parse(content);
        return isEqual(state.graph(graph), content) ? new Changes() : Changes.replace(state, graph, content);
    }

    private static boolean isEqual(Graph stored, Graph content) {
        var copy = GraphMemFactory.createDefaultGraph();
        stored.find().forEach(copy::add);
        return CimXml.isEqual(copy, content);
    }
}
