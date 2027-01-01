package io.github.arnebdt.cimnemom.core.grid;

import io.github.arnebdt.cimnemom.core.api.Check;
import io.github.arnebdt.cimnemom.core.api.Finding;
import io.github.arnebdt.cimnemom.core.grid.Preview.Examined;
import io.github.arnebdt.cimnemom.core.grid.Preview.Found;
import io.github.arnebdt.cimnemom.core.store.Entry;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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

    /** One check at one time. After the time limit, the code of a component can still operate. */
    private final class Run implements Callable<List<Finding>> {

        private final String name;
        private final Callable<List<Finding>> task;
        private boolean isActive;

        private Run(String name, Callable<List<Finding>> task) {
            this.name = name;
            this.task = task;
        }

        @Override
        public List<Finding> call() throws Exception {
            setActive(true);
            try {
                return List.copyOf(task.call());
            } finally {
                setActive(false);
            }
        }

        private void setActive(boolean isActive) {
            synchronized (late) {
                this.isActive = isActive;
                late.remove(this);
            }
        }

        private void markLate() {
            synchronized (late) {
                if (isActive) {
                    late.add(this);
                }
            }
        }
    }

    private static final System.Logger LOG = System.getLogger(Checks.class.getName());
    private static final List<Finding> ABSENT = List.of(new Finding("check-absent", Map.of(), List.of()));
    private static final List<Finding> FAILED = List.of(new Finding("check-failed", Map.of(), List.of()));
    private final Map<String, Check> checks = new ConcurrentHashMap<>();
    /** A check with such a run does not start again, because each run needs a thread. */
    private final Set<Run> late = new HashSet<>();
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

    /** In the sequence of the names. */
    public List<String> required() {
        return tables.requiredChecks().stream().sorted().toList();
    }

    public void require(Set<String> names) {
        tables.setRequiredChecks(names);
    }

    public List<Line> lines() {
        var required = required();
        return Stream.concat(checks.keySet().stream(), required.stream()).distinct().sorted()
                .map(name -> new Line(name, required.contains(name), checks.containsKey(name))).toList();
    }

    /** Each check examines each time with a change. */
    List<Examined> examine(SavedGrid before, SavedGrid after, List<PartDifference> changes, Collection<String> required) {
        var periods = periods(before, after, changes);
        var names = Stream.concat(checks.keySet().stream(), required.stream()).distinct().sorted().toList();
        var ready = names.stream().filter(name -> checks.containsKey(name) && !isLate(name)).toList();
        var results = run(ready.stream().flatMap(name -> periods.stream()
                .map(period -> new Run(name, () -> checks.get(name).examine(before.at(period.from()), after.at(period.from()))))).toList());
        return names.stream().map(name -> {
            var found = new ArrayList<Found>();
            int first = ready.indexOf(name) * periods.size();
            for (int i = 0; i < periods.size(); i++) {
                var findings = first >= 0 ? results.get(first + i) : checks.containsKey(name) ? FAILED : ABSENT;
                add(found, findings, periods.get(i));
            }
            return new Examined(name, required.contains(name), List.copyOf(found));
        }).toList();
    }

    /** The results are in the sequence of the runs. All runs together have one time limit. */
    private List<List<Finding>> run(List<Run> runs) {
        if (runs.isEmpty()) {
            return List.of();
        }
        // A check that never ends keeps only a thread of this pool, and not one of the other previews.
        var threads = Executors.newFixedThreadPool(settings.threads(), Thread.ofPlatform().daemon().name("check-", 0).factory());
        try {
            var tasks = threads.invokeAll(runs, settings.checkTime().toMillis(), TimeUnit.MILLISECONDS);
            runs.forEach(Run::markLate);
            var results = new ArrayList<List<Finding>>();
            for (var task : tasks) {
                try {
                    results.add(task.get());
                } catch (ExecutionException | CancellationException e) {
                    LOG.log(System.Logger.Level.WARNING, "The check " + runs.get(results.size()).name + " failed", e);
                    results.add(FAILED);
                }
            }
            return results;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new CancellationException("The server stops");
        } finally {
            threads.shutdownNow();
        }
    }

    /** The same finding in the next period makes the last one longer. */
    private static void add(List<Found> found, List<Finding> findings, Period period) {
        for (var finding : findings) {
            var last = found.stream().filter(old -> old.finding().equals(finding) && old.period().until().equals(period.from())).findFirst();
            if (last.isPresent()) {
                found.set(found.indexOf(last.get()), new Found(finding, new Period(last.get().period().from(), period.until())));
            } else {
                found.add(new Found(finding, period));
            }
        }
    }

    /** The periods with a change. In each one, the complete grid stays the same. */
    private static List<Period> periods(SavedGrid before, SavedGrid after, List<PartDifference> changes) {
        var changed = changes.stream().filter(change -> !change.part().authority().equals(SavedGrid.SCHEMA)).map(PartDifference::period).toList();
        var times = new TreeSet<Instant>();
        Stream.of(before, after).flatMap(grid -> grid.list().all().stream()).map(Entry::from).forEach(times::add);
        changed.forEach(period -> times.addAll(List.of(period.from(), period.until())));
        return times.stream().filter(time -> changed.stream().anyMatch(period -> !period.from().isAfter(time) && period.until().isAfter(time)))
                .map(time -> new Period(time, times.higher(time))).toList();
    }

    private boolean isLate(String name) {
        synchronized (late) {
            return late.stream().anyMatch(run -> run.name.equals(name));
        }
    }
}
