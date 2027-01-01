package io.github.arnebdt.cimnemom.core.grid;

import io.github.arnebdt.cimnemom.core.api.Change;
import io.github.arnebdt.cimnemom.core.api.Part;
import io.github.arnebdt.cimnemom.core.grid.Permissions.Right;
import io.github.arnebdt.cimnemom.core.store.Entries;
import java.util.Collections;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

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
        visible.keySet().removeIf(part -> !may(Right.READ, part));
        return new Entries(Collections.unmodifiableSortedMap(visible));
    }

    /** A change is absent if this person can read none of its parts. If some are hidden, the text of the author is hidden too. */
    Optional<Change> visible(io.github.arnebdt.cimnemom.core.store.Change change) {
        var parts = change.parts().stream().filter(part -> may(Right.READ, part)).map(Access::part).collect(Collectors.toSet());
        if (parts.isEmpty() && !change.parts().isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(new Change(change.id(), change.at(), change.who(), parts.size() == change.parts().size() ? change.text() : "", parts));
    }

    /** A person who can change a part sees it, thus the message tells nothing new. */
    void requireChange(Entries before, Entries after) {
        Stream.concat(before.parts().keySet().stream(), after.parts().keySet().stream())
                .filter(part -> !before.of(part).equals(after.of(part)) && !may(Right.CHANGE, part)).findFirst().ifPresent(part -> {
            throw new Problem("not-permitted", Map.of("authority", part(part).authority(), "profile", part(part).profile()));
        });
    }

    private boolean may(Right right, String part) {
        return permissions.may(who, right, part(part));
    }
}
