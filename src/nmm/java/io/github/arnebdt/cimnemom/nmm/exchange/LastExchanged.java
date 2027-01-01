package io.github.arnebdt.cimnemom.nmm.exchange;

import io.github.arnebdt.cimnemom.nmm.model.ModelHeaders;
import io.github.arnebdt.cimnemom.nmm.register.ExchangeLog;
import io.github.arnebdt.cimnemom.nmm.register.Register;
import io.github.arnebdt.cimnemom.version.Commit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Finds the last exchanged version of some data without a time in a branch. The data of a project has the same name as the data of its parent. Thus the models that
 * came with a merge do not count: a planned model for a later year must not decide about the deliveries before this year.
 */
// [impl->dsn~master-data-sequence~2]
// [impl->dsn~master-data-export~2]
final class LastExchanged {

    private LastExchanged() {
    }

    /** Compare two versions of the same data: first the scenario time, and then the version. In a study, all versions have the same time. */
    static int compare(Register.Entry one, Register.Entry other) {
        var time = one.scenarioTime();
        var otherTime = other.scenarioTime();
        int result = time == null || otherTime == null ? 0 : time.compareTo(otherTime);
        return result != 0 ? result : ModelHeaders.compareVersions(one.version(), other.version());
    }

    /**
     * @param present  the commit that made the present content
     * @param imported the last imported model of the branch, or null
     * @param entries  all exchanged models of the data, from new to old
     * @param changes  the commits of the branch that changed the data since a commit, without the merged ones. Usually, nobody needs them.
     * @return all models with the last exchanged content, from old to new. One content can have more than one header. The list is empty if nobody exchanged
     *         the data.
     */
    static List<Register.Entry> of(UUID present, Register.Entry imported, Collection<Register.Entry> entries, Function<UUID, List<Commit>> changes) {
        var known = new ArrayList<Register.Entry>();
        if (imported != null) {
            known.add(imported);
        }
        // The identifiers of the commits contain their time.
        entries.stream().filter(entry -> entry.type() == ExchangeLog.Type.EXPORT && (imported == null || entry.revision().toString().compareTo(imported.revision().toString()) >= 0))
                .collect(Collectors.toCollection(ArrayList::new)).reversed().forEach(known::add);
        var commits = known.stream().map(Register.Entry::revision).distinct().sorted(Comparator.comparing(UUID::toString).reversed()).toList();
        if (commits.isEmpty()) {
            return List.of();
        }
        var last = commits.getFirst();
        if (!last.equals(present) && (imported == null || !last.equals(imported.revision()))) {
            var first = known.stream().filter(entry -> !entry.isOnlyInSource()).map(Register.Entry::revision).min(Comparator.comparing(UUID::toString)).orElseThrow();
            var line = changes.apply(first).stream().map(Commit::id).collect(Collectors.toSet());
            last = commits.stream().filter(commit -> commit.equals(present) || line.contains(commit) || imported != null && commit.equals(imported.revision())).findFirst().orElse(null);
        }
        var found = last;
        return known.stream().filter(entry -> Objects.equals(entry.revision(), found)).toList();
    }
}
