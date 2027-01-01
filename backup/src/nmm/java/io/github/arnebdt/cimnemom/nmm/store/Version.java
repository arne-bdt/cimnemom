package io.github.arnebdt.cimnemom.nmm.store;

import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.VersionHeaders;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.springframework.http.HttpHeaders;

/** The data about the version in a request for an import or an export. */
public record Version(Selector selector, UUID expected, Commit.Info info) {

    public static Version of(HttpServletRequest request) {
        var selector = Selector.parse(request.getParameter("branch"), request.getParameter("commit"),
                request.getParameter("tag"), request.getParameter("asOf"));
        var expected = request.getHeader(HttpHeaders.IF_MATCH);
        return new Version(selector, expected == null || expected.equals("*") ? null : Selector.parseId(expected.replace("\"", "").strip()),
                new Commit.Info(VersionHeaders.decode(request.getHeader(VersionHeaders.AUTHOR)),
                        VersionHeaders.decode(request.getHeader(VersionHeaders.MESSAGE))));
    }

    /** Others must not get data that can disappear. */
    // [impl->dsn~edit-session~1]
    public Version checkSaved() {
        if (selector.isTemporary()) {
            throw new VersionException(Code.INVALID, "The branch is temporary. Merge it into a different branch first.");
        }
        return this;
    }

    /** The description of the commit. A client that sends no message gets a message from this service. */
    public Commit.Info info(String message) {
        return info.message().isEmpty() ? new Commit.Info(info.author(), message) : info;
    }

    /** The data that a change starts from. If the expected commit is not the newest commit, the store rejects the change. */
    public RemoteState start(StoreClient store, String dataset) {
        return new RemoteState(store, dataset, expected != null ? expected : store.head(dataset, branch()));
    }

    public String branch() {
        if (selector.branch() == null || selector.asOf() != null) {
            throw new VersionException(Code.INVALID, "You can change only a branch. Use the parameter branch.");
        }
        return selector.branch();
    }
}
