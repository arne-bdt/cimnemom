package io.github.arnebdt.cimnemom.nmm.access;

import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.Access;
import java.util.Collection;
import java.util.List;
import org.springframework.stereotype.Component;

/** The profiles whose data must not leave the system without a decision of a user. The operator selects them. */
// [impl->dsn~internal-profiles~1]
@Component
public class InternalProfiles {

    private final List<String> names;

    InternalProfiles(NmmSettings settings) {
        this.names = settings.internalProfiles();
    }

    /** The short names in the sequence of the alphabet. */
    public List<String> names() {
        return names;
    }

    public boolean contains(String profile) {
        return names.contains(profile);
    }

    /**
     * Examine the internal profiles that a client selected for an export.
     *
     * @param access what the user can read
     */
    public void requireReadable(Access access, Collection<String> selected) {
        for (var name : selected) {
            if (!contains(name)) {
                throw new VersionException(Code.INVALID, "The profile " + name + " is not internal. The parameter internal accepts only these profiles: " + names + ".");
            }
            if (Part.STARTS.stream().noneMatch(start -> access.canReadSome(start + name))) {
                throw new VersionException(Code.FORBIDDEN, "You do not have the permission for the profile " + name + ".");
            }
        }
    }

    /** @param shown the internal profiles that stay in the result */
    public Access hide(Access access, Collection<String> shown) {
        return access.without(names.stream().filter(name -> !shown.contains(name)).flatMap(name -> Part.STARTS.stream().map(start -> graphs(start, name))).toList());
    }

    /** The pattern for all authorities and all times of a profile. */
    static String graphs(String start, String profile) {
        return start + profile + ":**";
    }
}
