package io.github.arnebdt.cimnemom.core.grid;

import io.github.arnebdt.cimnemom.core.api.Change;
import io.github.arnebdt.cimnemom.core.api.Part;
import io.github.arnebdt.cimnemom.core.grid.Permissions.Right;
import io.github.arnebdt.cimnemom.core.store.Entries;
import io.github.arnebdt.cimnemom.core.store.SavedChange;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * The only place that hides data. All other code gets entries and changes only after this filter, so hidden data is the same as absent data.
 *
 * <p>The store knows a part only as a text. This class also makes this text: the profile, a space and the authority.
 */
record Access(String who, Permissions permissions) {

    static String name(Part part) {
        return part.profile() + " " + part.authority();
    }

    static Part part(String name) {
        int space = name.indexOf(' ');
        return new Part(name.substring(space + 1), name.substring(0, space));
    }

    Entries visible(Entries entries) {
        var visible = new TreeMap<>(entries.parts());
        visible.keySet().removeIf(part -> !canRead(part));
        return new Entries(Collections.unmodifiableSortedMap(visible));
    }

    /** A change is absent if this person can read none of its parts. If some are hidden, the text of the author is hidden too. */
    Optional<Change> visible(SavedChange change) {
        var parts = change.parts().stream().filter(this::canRead).map(Access::part).collect(Collectors.toSet());
        if (parts.isEmpty() && !change.parts().isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new Change(change.id(), change.at(), change.who(), parts.size() == change.parts().size() ? change.text() : "", parts));
    }

    boolean canRead(String part) {
        return may(Right.READ, part);
    }

    /** The answer is the same for a hidden part and for an absent one. */
    void requireChange(String part) {
        if (!may(Right.CHANGE, part)) {
            throw new Problem("not-permitted", Map.of("authority", part(part).authority(), "profile", part(part).profile()));
        }
    }

    private boolean may(Right right, String part) {
        return permissions.may(who, right, part(part));
    }
}
