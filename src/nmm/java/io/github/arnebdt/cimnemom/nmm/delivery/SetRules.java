package io.github.arnebdt.cimnemom.nmm.delivery;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Makes the sets of an import, and finds out if a set is complete. This class has no database and no clock. Thus a test can examine all cases.
 */
// [impl->dsn~archive-sets~1]
final class SetRules {

    enum Status {
        /** All necessary profiles and all dependencies are available. */
        COMPLETE,
        /** A profile or a dependency is missing. */
        INCOMPLETE,
        /** The files do not agree with each other. */
        CONFLICT
    }

    /**
     * The models of one import for one authority and one time.
     *
     * @param chosen the models that apply at this time. The models that they need are not in this list.
     */
    record Draft(String authority, Instant start, Instant end, List<DeliveredModel> chosen) {
        /** The newest creation time. A model that only a dependency adds has no effect: it can arrive much later. */
        Instant created() {
            return chosen.stream().map(DeliveredModel::created).max(Comparator.naturalOrder()).orElseThrow();
        }
    }

    /**
     * @param reason  why there is a conflict, or null
     * @param members the numbers of all models of the set that the archive has
     */
    record Result(Status status, String reason, List<String> missingModels, List<String> missingProfiles, List<String> profiles, List<Long> members) {
    }

    /** The key of some data. The time of a structural profile has no meaning: all models of a set must use the same equipment. */
    private record Data(String authority, String profile, Instant start) {
    }

    private final Set<String> structural;
    private final Map<String, DeliveredModel> known;

    /**
     * @param structural the profiles that belong to a set only if a different model names them
     * @param known      the models that the archive has, for each identifier the first one
     */
    SetRules(Collection<String> structural, Map<String, DeliveredModel> known) {
        this.structural = Set.copyOf(structural);
        this.known = known;
    }

    /** Take the missing values of a difference model from the models before it. */
    DeliveredModel complete(DeliveredModel model) {
        var result = model;
        var seen = new HashSet<String>();
        for (var base = model; base != null && base.isDifference() && result.isIncomplete() && seen.add(base.identifier()); ) {
            base = base.supersedes().isEmpty() ? null : known.get(base.supersedes().getFirst());
            result = base == null ? result : result.with(base);
        }
        return result;
    }

    /**
     * Divide the models of one import into sets.
     *
     * @param longest the longest period of a set
     */
    List<Draft> drafts(Collection<DeliveredModel> models, Duration longest) {
        var authorities = new TreeMap<String, List<DeliveredModel>>();
        for (var model : models) {
            var complete = complete(model);
            if (complete.authority() != null && complete.profile() != null && !structural.contains(complete.profile())) {
                authorities.computeIfAbsent(complete.authority(), key -> new ArrayList<>()).add(complete);
            }
        }
        var result = new ArrayList<Draft>();
        authorities.forEach((authority, own) -> drafts(authority, own, longest, result));
        return result;
    }

    private static void drafts(String authority, List<DeliveredModel> models, Duration longest, List<Draft> result) {
        var profiles = new TreeMap<String, Series>();
        models.forEach(model -> profiles.computeIfAbsent(model.profile(), key -> new Series()).add(model));
        var starts = new TreeSet<Instant>();
        profiles.values().forEach(series -> {
            series.close();
            starts.addAll(series.models.keySet());
        });
        var step = step(starts);
        var length = step == null || step.compareTo(longest) > 0 ? longest : step;
        for (var start : starts) {
            var chosen = profiles.values().stream().map(series -> series.at(start)).filter(Objects::nonNull).sorted(Comparator.comparing(DeliveredModel::id)).toList();
            // The newer form of the header tells the end. It has priority over the usual distance.
            var end = chosen.stream().filter(model -> start.equals(model.start()) && model.end() != null).map(DeliveredModel::end).min(Comparator.naturalOrder())
                    .orElse(start.plus(length));
            var next = starts.higher(start);
            result.add(new Draft(authority, start, next != null && next.isBefore(end) ? next : end, chosen));
        }
    }

    /** The smallest distance between two times, or null if there is only one time. A larger distance shows that a time is missing. */
    private static Duration step(NavigableSet<Instant> starts) {
        Duration step = null;
        Instant before = null;
        for (var start : starts) {
            if (before != null && (step == null || Duration.between(before, start).compareTo(step) < 0)) {
                step = Duration.between(before, start);
            }
            before = start;
        }
        return step;
    }

    /** The models of one profile in one import. */
    private static final class Series {
        private final TreeMap<Instant, DeliveredModel> models = new TreeMap<>();
        /** The model without a time. It applies to all times. */
        private DeliveredModel always;
        private Optional<Duration> step = Optional.empty();

        void add(DeliveredModel model) {
            if (model.start() == null) {
                always = newest(always, model);
            } else {
                models.merge(model.start(), model, Series::newest);
            }
        }

        /** If an import contains two versions of a model, the one with the newest creation time applies. */
        private static DeliveredModel newest(DeliveredModel one, DeliveredModel other) {
            return one == null || Comparator.comparing(DeliveredModel::created).thenComparing(DeliveredModel::id).compare(one, other) < 0 ? other : one;
        }

        void close() {
            step = Optional.ofNullable(step(models.navigableKeySet()));
        }

        DeliveredModel at(Instant time) {
            var entry = models.floorEntry(time);
            if (entry == null) {
                return always;
            }
            var model = entry.getValue();
            // One model for the complete period has no end. But if there are more of them, a missing one must not get the data of an earlier time.
            var end = model.end() != null ? model.end() : step.map(model.start()::plus).orElse(null);
            return end == null || time.isBefore(end) ? model : always;
        }
    }

    /** Follow the dependencies in the headers. The archive never guesses a dependency from a time. */
    Result examine(List<DeliveredModel> chosen, Collection<String> needs) {
        return new Examination(needs).run(chosen);
    }

    private final class Examination {
        private final Collection<String> needs;
        private final Map<Long, DeliveredModel> members = new LinkedHashMap<>();
        private final Map<Data, DeliveredModel> versions = new HashMap<>();
        private final TreeSet<String> missing = new TreeSet<>();
        private final TreeSet<String> profiles = new TreeSet<>();
        private String conflict;

        private Examination(Collection<String> needs) {
            this.needs = needs;
        }

        private void conflict(String text) {
            conflict = conflict == null ? text : conflict;
        }

        private Result run(List<DeliveredModel> chosen) {
            var next = new ArrayList<DeliveredModel>(chosen);
            chosen.forEach(model -> profiles.addAll(complete(model).profiles()));
            var done = new HashSet<Long>();
            while (!next.isEmpty()) {
                var model = complete(next.removeLast());
                if (!done.add(model.id())) {
                    continue;
                }
                members.put(model.id(), model);
                var isStructural = model.profile() != null && structural.contains(model.profile());
                if (isStructural) {
                    profiles.addAll(model.profiles());
                }
                var other = versions.putIfAbsent(new Data(model.authority(), model.profile(), isStructural ? null : model.start()), model);
                if (other != null) {
                    conflict("The files need two versions of the same data (" + model.profile() + "): " + other.identifier() + " and " + model.identifier());
                }
                var bases = followBases(model);
                for (var needed : model.dependsOn()) {
                    // Some systems also name the start of a difference as a dependency.
                    if (!bases.contains(needed)) {
                        find(needed).ifPresent(next::add);
                    }
                }
            }
            if (conflict == null) {
                members.values().stream().filter(DeliveredModel::isConflict).findFirst()
                        .ifPresent(model -> conflict("The archive has files with different content for the identifier " + model.identifier() + "."));
            }
            var absent = needs.stream().filter(profile -> !profiles.contains(profile)).sorted().toList();
            var status = conflict != null ? Status.CONFLICT : missing.isEmpty() && absent.isEmpty() ? Status.COMPLETE : Status.INCOMPLETE;
            return new Result(status, conflict, List.copyOf(missing), absent, List.copyOf(profiles), List.copyOf(members.keySet()));
        }

        private Optional<DeliveredModel> find(String identifier) {
            var model = known.get(identifier);
            if (model == null) {
                missing.add(identifier);
            }
            return Optional.ofNullable(model);
        }

        /** Follow a chain of differences to its full model. The identifiers of the chain are not other versions of the data. */
        private Set<String> followBases(DeliveredModel difference) {
            var chain = new HashSet<String>();
            chain.add(difference.identifier());
            for (var model = difference; model != null && model.isDifference(); ) {
                if (model.supersedes().size() != 1) {
                    conflict("The difference model " + model.identifier() + " must name exactly one model that it changes. It names " + model.supersedes().size() + ".");
                    return chain;
                }
                var base = model.supersedes().getFirst();
                if (!chain.add(base)) {
                    conflict("The difference model " + model.identifier() + " has no full model. The models change each other.");
                    return chain;
                }
                model = find(base).orElse(null);
                if (model != null) {
                    members.put(model.id(), model);
                }
            }
            return chain;
        }
    }
}
