package io.github.arnebdt.cimnemom.core.grid;

import io.github.arnebdt.cimnemom.core.api.Check;
import io.github.arnebdt.cimnemom.core.api.Difference;
import io.github.arnebdt.cimnemom.core.api.Finding;
import io.github.arnebdt.cimnemom.core.store.Entry;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

/** The checks of the components. Their code operates in own threads and never during a transaction. An error or a slow check is a finding, too. */
public final class Checks {

    /** A line for the page of the administrator. */
    public record Line(String check, boolean required, boolean available) {
    }

    private record Place(String authority, Instant time) {
    }

    private record Run(String check, Place place) {
    }

    private static final System.Logger LOG = System.getLogger(Checks.class.getName());
    private final Map<String, Check> checks = new ConcurrentHashMap<>();
    private final Tables tables;
    private final Settings settings;

    Checks(Tables tables, Settings settings) {
        this.tables = tables;
        this.settings = settings;
    }

    /** @param name the component and the name of its check, for example "example/voltage" */
    public void add(String name, Check check) {
        checks.put(name, check);
    }

    public List<String> required() {
        return tables.requiredChecks();
    }

    public void require(Set<String> names) {
        tables.setRequiredChecks(names);
    }

    public List<Line> lines() {
        var required = required();
        return Stream.concat(checks.keySet().stream(), required.stream()).distinct().sorted()
                .map(name -> new Line(name, required.contains(name), checks.containsKey(name))).toList();
    }

    /** All findings with the name of their check. A check examines each time and each authority with a change. */
    Map<String, List<Finding>> examine(SavedGrid before, SavedGrid after, List<Difference> changes) {
        var findings = new TreeMap<String, Set<Finding>>();
        var places = places(before, after, changes);
        if (places.isEmpty()) {
            return Map.of();
        }
        required().stream().filter(name -> !checks.containsKey(name)).forEach(name -> findings.put(name, Set.of(new Finding("check-absent", Map.of(), List.of()))));
        var runs = checks.keySet().stream().sorted().flatMap(check -> places.stream().map(place -> new Run(check, place))).toList();
        // A check that never ends keeps only a thread of this pool, and not one of the other previews.
        var threads = Executors.newFixedThreadPool(settings.threads(), Thread.ofPlatform().daemon().name("check-", 0).factory());
        try {
            var tasks = runs.stream().<Callable<List<Finding>>>map(run -> () -> checks.get(run.check()).examine(before.at(run.place().time()), after.at(run.place().time()), run.place().authority())).toList();
            var results = threads.invokeAll(tasks, settings.checkTime().toMillis(), TimeUnit.MILLISECONDS);
            for (int i = 0; i < runs.size(); i++) {
                var found = findings.computeIfAbsent(runs.get(i).check(), name -> new LinkedHashSet<>());
                try {
                    found.addAll(results.get(i).get());
                } catch (ExecutionException | CancellationException e) {
                    LOG.log(System.Logger.Level.WARNING, "The check " + runs.get(i).check() + " failed", e);
                    found.add(new Finding("check-failed", Map.of(), List.of()));
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CancellationException("The server stops");
        } finally {
            threads.shutdownNow();
        }
        var result = new TreeMap<String, List<Finding>>();
        findings.forEach((name, found) -> {
            if (!found.isEmpty()) {
                result.put(name, List.copyOf(found));
            }
        });
        return result;
    }

    /** The start of each change, and each time inside of it when an other part of the grid starts to apply. */
    private static Set<Place> places(SavedGrid before, SavedGrid after, List<Difference> changes) {
        var starts = new TreeSet<Instant>();
        Stream.of(before, after).flatMap(grid -> grid.list().all().stream()).map(Entry::from).forEach(starts::add);
        var places = new LinkedHashSet<Place>();
        for (var change : changes) {
            if (!change.part().authority().equals(SavedGrid.SCHEMA)) {
                var times = new ArrayList<>(starts.subSet(change.period().from(), change.period().until()));
                times.addFirst(change.period().from());
                times.forEach(time -> places.add(new Place(change.part().authority(), time)));
            }
        }
        return places;
    }
}
