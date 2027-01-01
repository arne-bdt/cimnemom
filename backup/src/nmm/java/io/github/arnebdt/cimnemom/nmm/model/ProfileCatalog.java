package io.github.arnebdt.cimnemom.nmm.model;

import de.soptim.opencgmes.cimvocabcheck.core.prof.InstanceGraphs;
import de.soptim.opencgmes.cimvocabcheck.core.prof.ProfCatalog;
import de.soptim.opencgmes.cimvocabcheck.core.prof.ProfDependency;
import de.soptim.opencgmes.cimvocabcheck.core.prof.ProfFinding;
import de.soptim.opencgmes.cimvocabcheck.core.prof.ProfileInfo;
import de.soptim.opencgmes.cimvocabcheck.core.prof.ShapesGraph;
import de.soptim.opencgmes.cimvocabcheck.core.prof.ShapesInfo;
import de.soptim.opencgmes.cimvocabcheck.core.prof.ValidationPlan;
import de.soptim.opencgmes.cimxml.prof.ProfProfile;
import de.soptim.opencgmes.cimxml.prof.ProfRole;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Triple;

/**
 * Knows which shapes of a dataset belong to which profile, and which data and schemas they need. OpenCGMES makes the analysis. This
 * class supplies the graphs of the dataset to it, and defines the form of the answers to a client.
 */
// [impl->dsn~profile-analysis~2]
public final class ProfileCatalog {

    public static final String SHAPES = "cgmes:shapes:";
    private static final String PROVENANCE = "cimnemom made this description from the schemas and the shapes.";

    /** A profile that is necessary, and the names that are the cause. */
    record Need(String profile, String kind, List<String> terms) {

        private static Need of(ProfDependency item) {
            return new Need(item.profile(), lower(item.kind()), item.terms());
        }
    }

    /** A problem in a description. */
    record Finding(String code, String severity, String text) {

        // [impl->dsn~profile-findings~1]
        private static Finding of(ProfFinding item) {
            return new Finding(item.code().id(), lower(item.code().severity()), item.message());
        }
    }

    /**
     * One set of shapes.
     *
     * @param graph    the graph with the shapes
     * @param iris     the values of owl:versionIRI
     * @param profiles the profiles that this set belongs to. If it is empty, the set belongs to all data together.
     * @param role     the role in the description, or the role that the analysis found
     * @param isListed true if a description contains the set
     * @param needs    the other profiles whose names the shapes use
     * @param header   true if the shapes examine the headers of models
     * @param unknown  the names that no schema contains
     */
    public record ShapesSet(String graph, List<String> iris, List<String> profiles, ProfRole role, boolean isListed, List<Need> needs, boolean header,
                     List<String> unknown) {

        private static ShapesSet of(ShapesInfo item) {
            return new ShapesSet(item.id(), item.versionIris(), item.profiles(), item.role(), item.listed(),
                    item.dependencies().stream().map(Need::of).toList(), item.usesHeader(), item.unknownTerms());
        }

        public String name() {
            return graph.substring(SHAPES.length());
        }
    }

    /**
     * One profile.
     *
     * @param isDescribed true if the dataset contains a description. Otherwise, the analysis made the information.
     * @param needs       the profiles that this profile needs
     */
    public record Profile(String name, boolean isDescribed, List<String> needs, List<Need> found, List<String> shapes, List<Finding> findings) {

        private static Profile of(ProfileInfo item) {
            return new Profile(item.token(), item.described(), item.needs(), item.dependencies().stream().map(Need::of).toList(), item.shapes(),
                    item.findings().stream().map(Finding::of).toList());
        }
    }

    private final Schemas schemas;
    private final ProfCatalog catalog;

    /** @param shapes the content of the graphs with shapes, by the name of the graph */
    public ProfileCatalog(Schemas schemas, Collection<ProfProfile> descriptions, Map<String, Graph> shapes) {
        this.schemas = schemas;
        this.catalog = new ProfCatalog(schemas.vocabulary(), schemas.profilesByName(), descriptions, shapes.entrySet().stream()
                .map(entry -> new ShapesGraph(entry.getKey(), entry.getKey().substring(SHAPES.length()), null, entry.getValue())).toList());
    }

    private static String lower(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }

    public List<Profile> profiles() {
        return catalog.profiles().stream().map(Profile::of).toList();
    }

    public List<ShapesSet> sets() {
        return catalog.shapes().stream().map(ShapesSet::of).toList();
    }

    /** Select the data for each set of shapes. The names of the graphs are the names in the context. */
    // [impl->dsn~validation-plan~1]
    public ValidationPlan plan(InstanceGraphs data, Predicate<ShapesInfo> isSelected) {
        var plan = catalog.plan(data, isSelected);
        var all = Stream.concat(data.byProfile().values().stream().flatMap(Set::stream), data.shared().stream()).distinct().sorted().toList();
        return new ValidationPlan(plan.runs().stream().map(run -> isForIndependentData(run.shapes()) ? new ValidationPlan.Run(run.shapes(), all, run.schemas(), run.missing())
                : run).toList(), plan.skipped());
    }

    /** Independent data has no link that tells which data it uses. Thus its shapes examine it together with all data of the context. */
    // [impl->dsn~independent-profiles~1]
    private boolean isForIndependentData(ShapesInfo set) {
        return !set.profiles().isEmpty() && set.profiles().stream().allMatch(schemas::isIndependent);
    }

    /** The reason for a person why a set of shapes does not apply. */
    public static String reason(ValidationPlan.Skipped item) {
        return switch (item.reason()) {
            case DATA_IS_SOLVED -> "These shapes are for data without the result of a power flow.";
            case DATA_IS_NOT_SOLVED -> "These shapes need the result of a power flow.";
            case NO_DATA -> "There is no data with the profile " + String.join(", ", item.shapes().profiles()) + ".";
        };
    }

    /** The statements rdfs:subClassOf of some schemas. */
    public List<Triple> inheritance(Collection<String> names) {
        return catalog.subclassStatements(names);
    }

    /** The description from the dataset. If there is none, make a new one. */
    public ProfProfile description(String name, boolean isNew) {
        if (!schemas.contains(name) && (isNew || catalog.description(name).isEmpty())) {
            throw schemas.missing("the profile " + name);
        }
        return catalog.description(name).filter(stored -> !isNew).orElseGet(() -> catalog.derive(name, PROVENANCE));
    }
}
