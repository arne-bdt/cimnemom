package io.github.arnebdt.cimnemom.core.grid;

import io.github.arnebdt.cimnemom.core.api.Finding;
import io.github.arnebdt.cimnemom.core.store.Conflict;
import java.util.List;

/**
 * What a save would do.
 *
 * @param number    each new preview of a draft has the next number
 * @param conflicts the conflicts without a decision
 * @param checks    all checks that examined the change
 */
public record Preview(int number, SavedGrid before, SavedGrid after, List<PartDifference> changes, List<Conflict> conflicts, List<Examined> checks) {

    /** A check with its findings. The list is usually empty. */
    public record Examined(String check, boolean required, List<Found> findings) {
    }

    /** A finding, and when it applies in the grid. */
    public record Found(Finding finding, Period period) {
    }

    /** Test if the person already saw all findings of the other preview. */
    boolean contains(Preview other) {
        return other.checks().stream().allMatch(check -> check.findings().isEmpty()
                || checks.stream().anyMatch(own -> own.check().equals(check.check()) && own.findings().containsAll(check.findings())));
    }
}
