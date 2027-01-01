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
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;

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
     * @param chosen     the models that apply at this time, also those that nobody can read. The models that they need are not in this list.
     * @param otherTimes  the profiles with a model of a different time, if no model of this time names it
     * @param isUncertain true if a file with an unknown time can belong to this period, and no header tells the end
     */
    record Draft(String authority, Instant start, Instant end, List<DeliveredModel> chosen, List<Sets.OtherTime> otherTimes, boolean isUncertain) {
        /** The newest creation time. A model that only a dependency adds has no effect: it can arrive much later. */
        Instant created() {
            return chosen.stream().map(DeliveredModel::created).max(Comparator.naturalOrder()).orElseThrow();
        }
    }

    /**
     * @param reason      why there is a conflict, which file nobody can use, or which files do not belong together, or null
     * @param members     the numbers of all models of the set that the archive has
     * @param oldVersions the models that a model of the set names, although the set has their newer version
     */
    record Result(Status status, String reason, List<String> missingModels, List<String> missingProfiles, List<String> profiles, List<Long> members, List<String> oldVersions) {
    }

    /** The key of some data. The time of a profile that starts no set has no meaning: all models of a set must use the same equipment. */
    private record Data(String authority, String profile, Instant start) {
    }

    private final Set<String> withoutOwnSet;
    private final Map<String, DeliveredModel> known;
    private final int longestChain;
    private final Map<Long, DeliveredModel> completed = new HashMap<>();

    /**
     * @param withoutOwnSet the profiles that belong to a set only if a different model names them
     * @param known        the readable models that the archive has, for each identifier the first one
     * @param longestChain the largest number of models in a chain of differences
     */
    SetRules(Collection<String> withoutOwnSet, Map<String, DeliveredModel> known, int longestChain) {
        this.withoutOwnSet = Set.copyOf(withoutOwnSet);
        this.known = known;
        this.longestChain = longestChain;
    }

    /** A difference model and the models before it. The end can be missing. */
    private List<DeliveredModel> chain(DeliveredModel model) {
        var result = new ArrayList<DeliveredModel>();
        var seen = new HashSet<Long>();
        for (var next = model; next != null && result.size() <= longestChain && seen.add(next.id()); ) {
            result.add(next);
            next = next.isDifference() && !next.supersedes().isEmpty() ? known.get(next.supersedes().getFirst()) : null;
        }
        return result;
    }

    /** Take the missing values of a difference model from the models before it. */
    DeliveredModel complete(DeliveredModel model) {
        var before = completed.get(model.id());
        if (before != null) {
            return before;
        }
        if (!model.isReadable()) {
            // The part with the values can be missing. The values of the base are for a different time.
            completed.put(model.id(), model);
            return model;
        }
        var result = model;
        if (model.isDifference()) {
            var chain = chain(model);
            var names = new HashSet<String>();
            for (var part : chain) {
                names.add(part.identifier());
                names.addAll(part.supersedes());
                result = result.with(part);
            }
            // Some systems also name the start of a difference as a dependency. It tells nothing about other data, for example about the equipment.
            for (var part : chain) {
                var needs = part.dependsOn().stream().filter(name -> !names.contains(name)).toList();
                if (!needs.isEmpty()) {
                    // The base names a model of its own time, for example its SSH. This tells nothing about the time of the difference.
                    boolean isOtherTime = part.start() != null && !part.start().equals(result.start());
                    result = result.withDependencies(isOtherTime ? needs.stream().filter(this::isForAllTimes).toList() : needs);
                    break;
                }
            }
        }
        if (result.start() != null && result.end() != null && !result.end().isAfter(result.start())) {
            result = result.unreadable();
        }
        completed.put(model.id(), result);
        return result;
    }

    /** The model starts no set. This is also possible for a missing model. */
    private boolean isForAllTimes(String identifier) {
        return !known.containsKey(identifier) || chain(known.get(identifier)).stream().map(DeliveredModel::profiles).filter(profiles -> !profiles.isEmpty()).findFirst()
                .map(profiles -> profiles.stream().anyMatch(withoutOwnSet::contains)).orElse(true);
    }

    /** The missing model that can tell the data of a difference model. */
    Optional<String> waitsFor(DeliveredModel model) {
        if (!model.isDifference() || !model.isReadable() || !complete(model).isIncomplete()) {
            return Optional.empty();
        }
        var last = chain(model).getLast();
        return last.supersedes().stream().findFirst().filter(name -> last.isDifference() && !known.containsKey(name));
    }

    /** A file that also contains other profiles has no clear time. Thus it also makes no set. */
    boolean startsNoSet(DeliveredModel model) {
        return model.profiles().stream().anyMatch(withoutOwnSet::contains);
    }

    /** Only some profiles of the file can start a set. */
    boolean isMixed(DeliveredModel model) {
        return startsNoSet(model) && !withoutOwnSet.containsAll(model.profiles());
    }

    /** The files of one authority in one import. */
    static final class Authority {
        private final String name;
        private final TreeMap<String, Series> profiles = new TreeMap<>();
        /** Nobody knows the data of some file. Thus no other file can take its place. */
        private boolean isUnknown;

        private Authority(String name) {
            this.name = name;
        }

        String name() {
            return name;
        }

        private void add(DeliveredModel model) {
            isUnknown |= model.profiles().isEmpty() && !model.isReadable();
            model.profiles().forEach(profile -> profiles.computeIfAbsent(profile, key -> new Series()).add(model));
        }
    }

    /**
     * Divide the files of one import.
     *
     * @param isDamaged true if the import has a file that the archive could not get
     */
    Collection<Authority> authorities(Collection<DeliveredModel> models, boolean isDamaged) {
        var result = new TreeMap<String, Authority>();
        var readable = models.stream().filter(DeliveredModel::isReadable).map(DeliveredModel::identifier).collect(Collectors.toSet());
        boolean isUnknown = isDamaged;
        for (var model : models) {
            var complete = complete(model);
            // The client sent the file again without the error.
            boolean isReplaced = !model.isReadable() && readable.contains(model.identifier());
            if (isReplaced || startsNoSet(complete)) {
                continue;
            }
            if (complete.authority() != null) {
                result.computeIfAbsent(complete.authority(), Authority::new).add(complete);
            } else {
                isUnknown |= !complete.isReadable();
            }
        }
        for (var authority : result.values()) {
            authority.isUnknown |= isUnknown;
        }
        return result.values();
    }

    /**
     * Make the sets of one authority.
     *
     * @param longest         the longest period of a set
     * @param longestValidity the longest period in a header that can be correct for one model
     */
    static List<Draft> drafts(Authority authority, Duration longest, Duration longestValidity) {
        var starts = new TreeSet<Instant>();
        // Some systems write an end that is far away into each file. Then no end of this sender tells anything.
        boolean isOverlapping = authority.profiles.values().stream().anyMatch(Series::isOverlapping);
        authority.profiles.values().forEach(series -> {
            series.close(authority.isUnknown, isOverlapping ? Duration.ZERO : longestValidity);
            starts.addAll(series.models.keySet());
        });
        var step = step(starts);
        var length = step == null || step.compareTo(longest) > 0 ? longest : step;
        var result = new ArrayList<Draft>();
        for (var start : starts) {
            var chosen = new TreeMap<Long, DeliveredModel>();
            var assumed = new LinkedHashMap<Sets.OtherTime, DeliveredModel>();
            var ends = new TreeSet<Instant>();
            ends.add(start.plus(longest));
            boolean hasEnd = false;
            // The next file of a profile without an end can be one of the unknown files.
            boolean hasOpenEnd = false;
            for (var entry : authority.profiles.entrySet()) {
                var series = entry.getValue();
                var model = series.at(start);
                if (model != null) {
                    chosen.put(model.id(), model);
                    if (model.isReadable() && !series.isCertain(model) && !start.equals(model.start())) {
                        assumed.put(new Sets.OtherTime(entry.getKey(), model.start()), model);
                    }
                    hasEnd |= series.isCertain(model);
                    hasOpenEnd |= model.isReadable() && !series.isCertain(model);
                    Optional.ofNullable(series.end(model)).ifPresent(ends::add);
                }
            }
            // For example, the TP for this time names the SSH. Then this SSH also belongs to this time.
            var named = chosen.values().stream().filter(model -> model.isReadable() && start.equals(model.start())).flatMap(model -> model.dependsOn().stream()).collect(Collectors.toSet());
            var otherTimes = assumed.entrySet().stream().filter(entry -> !named.contains(entry.getValue().identifier())).map(Map.Entry::getKey).toList();
            // The newer form of the header tells the end. It has priority over the usual distance.
            if (!hasEnd) {
                ends.add(start.plus(length));
            }
            Optional.ofNullable(starts.higher(start)).ifPresent(ends::add);
            boolean isUnknown = authority.profiles.values().stream().anyMatch(series -> series.isUnknown);
            result.add(new Draft(authority.name, start, ends.first(), List.copyOf(chosen.values()), otherTimes, isUnknown && hasOpenEnd));
        }
        return result;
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
        /** The models without a start. They apply to all times before their end. */
        private final List<DeliveredModel> always = new ArrayList<>();
        /** Some file has an unknown time. Thus a model applies only at its own times. */
        private boolean isUnknown;
        private Optional<Duration> step = Optional.empty();
        private Duration longestValidity = Duration.ZERO;

        void add(DeliveredModel model) {
            if (model.start() != null) {
                models.merge(model.start(), model, Series::newest);
            } else if (model.isReadable()) {
                always.add(model);
            } else {
                isUnknown = true;
            }
        }

        /** If an import contains two versions of a model, the one with the newest creation time applies. */
        private static DeliveredModel newest(DeliveredModel one, DeliveredModel other) {
            int order = one.created().compareTo(other.created());
            // The correct file can come after a file that lost its end.
            order = order != 0 ? order : Boolean.compare(one.isReadable(), other.isReadable());
            order = order != 0 ? order : Boolean.compare(one.supersedes().contains(other.identifier()), other.supersedes().contains(one.identifier()));
            order = order != 0 ? order : version(one).compareTo(version(other));
            order = order != 0 ? order : Long.compare(one.id(), other.id());
            return order < 0 ? other : one;
        }

        private static Long version(DeliveredModel model) {
            return model.version() != null && model.version().matches("[0-9]{1,18}") ? Long.parseLong(model.version()) : -1L;
        }

        /** The end of a model is after the start of the next one. */
        boolean isOverlapping() {
            Instant end = null;
            for (var model : models.values()) {
                if (end != null && end.isAfter(model.start())) {
                    return true;
                }
                end = model.end();
            }
            return false;
        }

        void close(boolean isUnknownFile, Duration longest) {
            longestValidity = longest;
            isUnknown |= isUnknownFile;
            step = Optional.ofNullable(step(models.navigableKeySet()));
        }

        /** The model that applies at a time. It can be a file that nobody can use: an earlier model must not take its place. */
        DeliveredModel at(Instant time) {
            var entry = models.floorEntry(time);
            var model = entry == null ? null : entry.getValue();
            if (model == null || !entry.getKey().equals(time) && !isBefore(time, end(model))) {
                return assumed(always.stream().filter(other -> isBefore(time, other.end())).reduce(Series::newest).orElse(null));
            }
            return entry.getKey().equals(time) || isCertain(model) || !model.isReadable() ? model : assumed(model);
        }

        private static boolean isBefore(Instant time, Instant end) {
            return end == null || time.isBefore(end);
        }

        /** The header tells the period of the model, and nothing shows that this is not correct. */
        boolean isCertain(DeliveredModel model) {
            return model.start() != null && model.end() != null && !model.end().isAfter(model.start().plus(longestValidity));
        }

        /**
         * The time until which a model can apply, or null. One model for the complete period has no end. But if there are more of them, a missing one
         * must not get the data of an earlier time.
         */
        Instant end(DeliveredModel model) {
            if (model.start() == null || isCertain(model)) {
                return model.end();
            }
            var usual = step.map(model.start()::plus).orElse(null);
            return usual == null || model.end() != null && model.end().isBefore(usual) ? model.end() : usual;
        }

        private DeliveredModel assumed(DeliveredModel model) {
            return isUnknown ? null : model;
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
        private final TreeSet<String> unusable = new TreeSet<>();
        private final TreeSet<String> oldVersions = new TreeSet<>();
        private String conflict;
        private String wrongTime;

        private Examination(Collection<String> needs) {
            this.needs = needs;
        }

        private void conflict(String text) {
            conflict = conflict == null ? text : conflict;
        }

        /**
         * A model can name the other models of its time, for example a TP its SSH. Then it belongs to them, and not to those of a different time.
         *
         * @param all the readable models that apply at the time of the set
         */
        private void examineNames(List<DeliveredModel> all) {
            var profiles = new HashMap<String, DeliveredModel>();
            all.stream().filter(model -> !startsNoSet(model)).forEach(model -> model.profiles().forEach(profile -> profiles.put(profile, model)));
            for (var model : all) {
                for (var identifier : model.dependsOn()) {
                    var named = known.containsKey(identifier) ? complete(known.get(identifier)) : null;
                    if (named == null || named.isIncomplete() || startsNoSet(named) || !named.authority().equals(model.authority())) {
                        continue;
                    }
                    for (var profile : named.profiles()) {
                        var present = profiles.get(profile);
                        if (present == null || present == model || model.dependsOn().contains(present.identifier())) {
                            continue;
                        }
                        if (!named.start().equals(present.start())) {
                            wrongTime = "The " + model.profile() + " " + model.identifier() + " names the " + profile + " " + identifier + " for " + named.start()
                                    + ". It does not belong to the " + profile + " " + present.identifier() + " for " + (present.start() == null ? "an unknown time" : present.start()) + ".";
                        } else if (replaces(present, identifier)) {
                            oldVersions.add(identifier);
                        }
                    }
                }
            }
        }

        /** The header of the model, or of a model before it, tells that it is a newer version. */
        private boolean replaces(DeliveredModel model, String identifier) {
            var seen = new HashSet<String>();
            var next = new ArrayList<>(model.supersedes());
            while (!next.isEmpty() && seen.size() <= longestChain) {
                var name = next.removeLast();
                if (name.equals(identifier)) {
                    return true;
                }
                if (seen.add(name) && known.containsKey(name)) {
                    next.addAll(known.get(name).supersedes());
                }
            }
            return false;
        }

        private Result run(List<DeliveredModel> chosen) {
            examineNames(chosen.stream().map(SetRules.this::complete).filter(DeliveredModel::isReadable).toList());
            var next = new ArrayList<DeliveredModel>(chosen);
            chosen.stream().map(SetRules.this::complete).filter(DeliveredModel::isReadable).forEach(model -> profiles.addAll(model.profiles()));
            var done = new HashSet<Long>();
            while (!next.isEmpty()) {
                var model = complete(next.removeLast());
                if (!done.add(model.id())) {
                    continue;
                }
                members.put(model.id(), model);
                if (!model.isReadable()) {
                    unusable.add(String.join(", ", model.profiles()));
                    continue;
                }
                boolean startsNoSet = startsNoSet(model);
                if (startsNoSet) {
                    profiles.addAll(model.profiles());
                }
                // The set has the newer version of this model, and tells it with a mark.
                var other = oldVersions.contains(model.identifier()) ? null : versions.putIfAbsent(new Data(model.authority(), model.profile(), startsNoSet ? null : model.start()), model);
                if (other != null) {
                    conflict("The files need two versions of the same data (" + model.profile() + "): " + other.identifier() + " and " + model.identifier());
                }
                followBases(model);
                model.dependsOn().forEach(needed -> find(needed).ifPresent(next::add));
            }
            if (conflict == null) {
                members.values().stream().filter(DeliveredModel::isConflict).findFirst()
                        .ifPresent(model -> conflict("The archive has files with different content for the identifier " + model.identifier() + "."));
            }
            var absent = needs.stream().filter(profile -> !profiles.contains(profile)).sorted().toList();
            var status = conflict != null ? Status.CONFLICT : missing.isEmpty() && absent.isEmpty() && unusable.isEmpty() && wrongTime == null ? Status.COMPLETE : Status.INCOMPLETE;
            var reason = conflict != null ? conflict : unusable.isEmpty() ? wrongTime : "The import has a file for this time that nobody can use (" + String.join("; ", unusable) + ").";
            return new Result(status, reason, List.copyOf(missing), absent, List.copyOf(profiles), List.copyOf(members.keySet()), List.copyOf(oldVersions));
        }

        private Optional<DeliveredModel> find(String identifier) {
            var model = known.get(identifier);
            if (model == null) {
                missing.add(identifier);
            }
            return Optional.ofNullable(model);
        }

        /** Follow a chain of differences to its full model. The identifiers of the chain are not other versions of the data. */
        private void followBases(DeliveredModel difference) {
            var chain = new HashSet<String>();
            chain.add(difference.identifier());
            for (var model = difference; model != null && model.isDifference(); ) {
                if (model.supersedes().size() != 1) {
                    conflict("The difference model " + model.identifier() + " must name exactly one model that it changes. It names " + model.supersedes().size() + ".");
                    return;
                }
                var base = model.supersedes().getFirst();
                if (chain.size() > longestChain) {
                    conflict("The chain of the difference model " + difference.identifier() + " has more than " + longestChain + " models (setting nmm.archive.max-chain).");
                    return;
                }
                if (!chain.add(base)) {
                    conflict("The difference model " + model.identifier() + " has no full model. The models change each other.");
                    return;
                }
                model = find(base).orElse(null);
                if (model != null) {
                    members.put(model.id(), model);
                }
            }
        }
    }
}
