package io.github.arnebdt.cimnemom.core.api;

import java.util.List;
import java.util.Map;

/**
 * What a save would do.
 *
 * @param conflicts the conflicts without a decision
 * @param findings  the new findings, with the name of their check
 */
public record Preview(List<Difference> changes, List<Conflict> conflicts, Map<String, List<Finding>> findings) {

    public Preview {
        changes = List.copyOf(changes);
        conflicts = List.copyOf(conflicts);
        findings = Map.copyOf(findings);
    }
}
