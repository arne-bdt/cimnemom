package io.github.arnebdt.cimnemom.nmm.model;

import de.soptim.opencgmes.cimxml.graph.CimProfile;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.util.Collection;
import java.util.Map;
import java.util.SortedMap;
import java.util.TreeMap;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.RDFS;

/**
 * Proposes a type for each profile. The schema tells most of them. The operator can write the others into the settings, thus the program
 * contains no list of profiles.
 */
// [impl->dsn~profile-types~2]
public final class TypeProposals {

    /**
     * The proposal for one profile.
     *
     * @param reason  the reason for a person
     * @param isFixed true if no other type is possible
     */
    public record Proposal(ProfileType type, String reason, boolean isFixed) {
    }

    /** The end of the name of a property with the time of a value in a schedule. */
    private static final String TIME = ".atTime";
    private static final Node STEREOTYPE = NodeFactory.createURI("http://iec.ch/TC57/1999/rdf-schema-extensions-19990926#stereotype");
    private static final Node CONCRETE = NodeFactory.createURI("http://iec.ch/TC57/NonStandard/UML#concrete");
    /** The class describes objects that a different profile defines. */
    private static final String DESCRIPTION = "Description";

    private final Map<String, ProfileType> known;
    private final Collection<String> results;

    /**
     * @param known   the types that the operator wrote into the settings
     * @param results the profiles with results of calculations
     */
    public TypeProposals(Map<String, ProfileType> known, Collection<String> results) {
        this.known = known;
        this.results = results;
    }

    /**
     * Read the setting with the types.
     *
     * @param setting the name of the setting, for the message about a wrong value
     * @param values  the types, by the short names of the profiles
     */
    public static Map<String, ProfileType> known(String setting, Map<String, String> values) {
        var result = new TreeMap<String, ProfileType>(String.CASE_INSENSITIVE_ORDER);
        values.forEach((profile, text) -> {
            try {
                result.put(profile, ProfileType.of(text));
            } catch (VersionException e) {
                throw new IllegalArgumentException("The setting " + setting + "." + profile + " has the value \"" + text + "\". " + e.getMessage(), e);
            }
        });
        return result;
    }

    /** The proposals for all profiles of a dataset. A profile for the header of a file has no data, thus it has no type. */
    public SortedMap<String, Proposal> of(Schemas schemas) {
        var result = new TreeMap<String, Proposal>();
        schemas.list().stream().filter(info -> !info.isHeader()).forEach(info -> result.put(info.name(), of(info, schemas.profile(info.name()))));
        return result;
    }

    private Proposal of(Schemas.Info info, CimProfile schema) {
        if (info.isIndependent()) {
            return new Proposal(ProfileType.STRUCTURAL, "Its data applies to all times.", true);
        }
        if (Part.isOnlyForBoundaries(info.name())) {
            return new Proposal(ProfileType.STRUCTURAL, "It is only for boundaries.", true);
        }
        if (known.containsKey(info.name())) {
            return new Proposal(known.get(info.name()), "The settings of the service contain this type.", false);
        }
        if (schema.stream(Node.ANY, RDF.type.asNode(), RDF.Property.asNode()).anyMatch(t -> t.getSubject().toString().endsWith(TIME))) {
            return new Proposal(ProfileType.SCHEDULE, "Its data contains times.", false);
        }
        if (results.contains(info.name())) {
            return new Proposal(ProfileType.MARKET_TIME_UNIT, "It contains results of a calculation.", false);
        }
        var classes = schema.stream(Node.ANY, STEREOTYPE, CONCRETE).map(t -> t.getSubject()).filter(name -> schema.contains(name, RDF.type.asNode(), RDFS.Class.asNode())).distinct().toList();
        var descriptions = classes.stream().filter(name -> schema.stream(name, STEREOTYPE, Node.ANY).anyMatch(t -> WorkingData.text(t.getObject()).equals(DESCRIPTION))).count();
        return descriptions * 2 > classes.size() ? new Proposal(ProfileType.MARKET_TIME_UNIT, "Most of its objects belong to other profiles.", false)
                : new Proposal(ProfileType.STRUCTURAL, "Its schema contains no sign of a time.", false);
    }
}
