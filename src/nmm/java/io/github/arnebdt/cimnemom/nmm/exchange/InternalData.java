package io.github.arnebdt.cimnemom.nmm.exchange;

import io.github.arnebdt.cimnemom.nmm.access.InternalProfiles;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.context.Context;
import io.github.arnebdt.cimnemom.nmm.context.Contexts;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.Access;
import java.util.Collection;
import java.util.List;
import org.springframework.stereotype.Component;

/** Leaves internal data out of an export if the user did not select it. */
// [impl->dsn~internal-profiles~1]
@Component
public class InternalData {

    /** The header with the internal profiles that an answer does not contain. */
    public static final String HEADER = "Cimnemom-Left-Out-Internal";

    private final InternalProfiles internal;
    private final Users users;
    private final Contexts contexts;

    InternalData(InternalProfiles internal, Users users, Contexts contexts) {
        this.contexts = contexts;
        this.internal = internal;
        this.users = users;
    }

    /**
     * The part of a context that an export contains.
     *
     * @param leftOut the internal profiles that the user can read and that the export does not contain
     */
    public record Exported(Context context, List<String> leftOut) {
    }

    /** The data that the user can read, without the internal profiles that the user did not select. */
    public Access access(String dataset, Collection<String> selected) {
        var access = users.forReading(dataset);
        internal.requireReadable(access, selected);
        return internal.hide(access, selected);
    }

    /** @param context the data that the user can read */
    public Exported of(String dataset, Context context, Collection<String> selected) {
        var leftOut = context.profiles().stream().filter(profile -> internal.contains(profile) && !selected.contains(profile)).toList();
        var rest = contexts.withoutInternal(dataset, context, selected);
        if (rest.chosen().isEmpty() && !leftOut.isEmpty()) {
            throw new VersionException(Code.NOT_FOUND, "There is only internal data. To export it, use the parameter internal with these profiles: " + leftOut + ".");
        }
        return new Exported(rest, leftOut);
    }
}
