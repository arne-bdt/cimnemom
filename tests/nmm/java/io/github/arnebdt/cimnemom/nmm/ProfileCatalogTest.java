package io.github.arnebdt.cimnemom.nmm;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.arnebdt.cimnemom.nmm.ProfileCatalog.Need;
import io.github.arnebdt.cimnemom.nmm.ProfileCatalog.ShapesSet;
import io.github.arnebdt.cimnemom.nmm.ProfileDescription.Role;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import org.apache.jena.graph.Graph;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.vocabulary.RDFS;
import org.junit.jupiter.api.Test;

/** Uses descriptions and shapes that ENTSO-E publishes for CGMES 3.0. */
class ProfileCatalogTest {

    private static final String SSH = "61970-456_SteadyStateHypothesis-AP-Con-Complex";
    private static final String GL = "61970-600-2_GeographicalLocation-AP-Con-Complex-InverseAssociation";
    private static final String MERGED = "61970-456_AllProfiles-AP-Con-Complex-SolvedMAS";

    private static Map<String, Graph> shapes() throws IOException {
        var shapes = new TreeMap<String, Graph>();
        try (var files = Files.list(Path.of("tests/nmm/resources/shapes/cgmes-3.0"))) {
            files.filter(file -> file.toString().endsWith(".ttl")).forEach(file ->
                    shapes.put(ProfileCatalog.SHAPES + file.getFileName().toString().replace("-SHACL.ttl", ""), RDFParser.source(file).toGraph()));
        }
        return shapes;
    }

    private static Map<String, ProfileDescription> descriptions() throws IOException {
        var found = new TreeMap<String, ProfileDescription>();
        try (var files = Files.list(Path.of("tests/nmm/resources/profiles/cgmes-3.0"))) {
            files.filter(file -> file.toString().endsWith(".rdf")).forEach(file ->
                    ProfileDescription.read(RDFParser.source(file).toGraph()).forEach(item -> found.put(item.name(), item)));
        }
        return found;
    }

    private static ProfileCatalog catalog(boolean isDescribed) throws IOException {
        return new ProfileCatalog(SchemasTest.read("cgmes-3.0"), isDescribed ? descriptions() : Map.of(), shapes());
    }

    private static ShapesSet set(ProfileCatalog catalog, String name) {
        return catalog.sets().stream().filter(item -> item.name().equals(name)).findFirst().orElseThrow();
    }

    // [utest->dsn~profile-descriptions~1]
    @Test
    void readsTheDescriptionsOfEntsoe() throws IOException {
        var descriptions = descriptions();
        assertThat(descriptions.keySet()).containsExactly("DL", "DY", "EQ", "EQBD", "FH", "GL", "OP", "SC", "SSH", "SV", "TP");
        assertThat(descriptions.get("SSH").resources()).anyMatch(item -> item.role() == Role.VALIDATION);
        assertThat(set(catalog(true), SSH)).satisfies(item -> {
            assertThat(item.isListed()).isTrue();
            assertThat(item.profiles()).containsExactly("SSH");
        });
    }

    // [utest->dsn~profile-analysis~1]
    @Test
    void findsTheProfilesWithoutDescriptions() throws IOException {
        var catalog = catalog(false);
        assertThat(set(catalog, SSH).profiles()).containsExactly("SSH");
        assertThat(set(catalog, SSH).needs()).isEmpty();
        assertThat(set(catalog, GL).needs()).extracting(Need::profile).contains("EQ");
        assertThat(set(catalog, "61970-453_DiagramLayout-AP-Con-Complex-Implicit-CrossProfile").profiles()).containsExactly("DL");
        assertThat(set(catalog, GL).profiles()).containsExactly("GL");
        assertThat(set(catalog, "61970-552-Header-AP-Con-Simple").profiles()).containsExactly("FH");
        assertThat(set(catalog, MERGED).profiles()).isEmpty();
        assertThat(set(catalog, "61970-600-1_AllProfiles-AP-Con-Complex").profiles()).isEmpty();
    }

    // [utest->dsn~profile-findings~1]
    @Test
    void reportsNamesThatNoSchemaContains() throws IOException {
        assertThat(set(catalog(true), "61970-456_StateVariables-AP-Con-Complex-SolvedMAS").unknown()).anyMatch(term -> term.endsWith("SvVoltage.ToplogicalNode"));
    }

    // [utest->dsn~profile-descriptions~1]
    @Test
    void readsItsOwnDescriptionsAgain() throws IOException {
        var bytes = catalog(false).description("GL", true).write();
        var again = ProfileDescription.read(RDFParser.source(new ByteArrayInputStream(bytes)).lang(Lang.RDFXML).toGraph());
        assertThat(again).hasSize(1);
        var descriptions = Map.of("GL", again.getFirst());
        var catalog = new ProfileCatalog(SchemasTest.read("cgmes-3.0"), descriptions, shapes());
        var profile = catalog.profiles().stream().filter(item -> item.name().equals("GL")).findFirst().orElseThrow();
        assertThat(profile.isDescribed()).isTrue();
        assertThat(profile.needs()).containsExactly("EQ");
        assertThat(set(catalog, GL).isListed()).isTrue();
    }

    // [utest->dsn~validation-plan~1]
    @Test
    void selectsTheDataForEachSet() throws IOException {
        var catalog = catalog(true);
        var data = new ProfileCatalog.Data(Map.of("EQ", Set.of("eq"), "GL", Set.of("gl"), "EQBD", Set.of("border")), Set.of("header"), Set.of("border"), false);
        var plan = catalog.plan(data, set -> true);
        var gl = plan.runs().stream().filter(run -> run.set().name().equals(GL)).findFirst().orElseThrow();
        assertThat(gl.graphs()).contains("gl", "eq").doesNotContain("header");
        assertThat(gl.schemas()).contains("EQ", "GL");
        assertThat(gl.missing()).isEmpty();
        assertThat(plan.runs()).filteredOn(run -> run.set().name().contains("AllProfiles")).singleElement()
                .satisfies(run -> assertThat(run.graphs()).containsExactly("border", "eq", "gl", "header"));
        assertThat(plan.skipped()).anyMatch(item -> item.set().name().equals(MERGED) && item.reason().contains("power flow"))
                .anyMatch(item -> item.set().profiles().equals(List.of("SSH")) && item.reason().contains("no data"));
        assertThat(catalog.plan(data, set -> false).runs()).isEmpty();
    }

    // [utest->dsn~validation-plan~1]
    @Test
    void suppliesOnlyTheSubclasses() throws IOException {
        var statements = catalog(true).inheritance(List.of("EQ"));
        assertThat(statements).isNotEmpty().allMatch(t -> t.getPredicate().equals(RDFS.subClassOf.asNode()));
    }
}
