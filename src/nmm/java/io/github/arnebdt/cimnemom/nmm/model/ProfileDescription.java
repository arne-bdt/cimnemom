package io.github.arnebdt.cimnemom.nmm.model;

import de.soptim.opencgmes.cimxml.prof.ProfProfile;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.util.List;
import java.util.regex.Pattern;
import org.apache.jena.graph.Graph;

/** The graphs with the descriptions of the profiles (DX-PROF). OpenCGMES reads and writes the descriptions. */
// [impl->dsn~profile-descriptions~1]
public final class ProfileDescription {

    public static final String START = "cgmes:profile:";
    /** The short name is a part of the name of the graph. */
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9._-]+");

    private ProfileDescription() {
    }

    /** Find all profiles in a file. The result is empty if the file describes none. */
    public static List<ProfProfile> read(Graph graph) {
        List<ProfProfile> found;
        try {
            found = ProfProfile.read(graph);
        } catch (IllegalArgumentException e) {
            throw new VersionException(Code.INVALID, e.getMessage());
        }
        for (var item : found) {
            if (!NAME.matcher(item.token()).matches()) {
                throw new VersionException(Code.INVALID, "The description of the profile " + item.iri() + " has no correct prof:hasToken.");
            }
        }
        return found;
    }
}
