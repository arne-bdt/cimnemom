package io.github.arnebdt.cimnemom.nmm.saving;

import io.github.arnebdt.cimnemom.nmm.register.ExchangeLog;
import io.github.arnebdt.cimnemom.nmm.register.Register;
import io.github.arnebdt.cimnemom.nmm.register.SavingLog.Saving;
import io.github.arnebdt.cimnemom.nmm.register.SavingLog;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient.SavingState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient.StoreException;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;

/**
 * The imports in the background. The exchange log contains them, and this class asks the store for the end of each save. Its memory contains only the
 * identifiers of the unsaved commits.
 */
// [impl->dsn~import-saving~3]
@Component
public class SavingImports implements DisposableBean {

    private static final Logger LOG = LoggerFactory.getLogger(SavingImports.class);
    /** The number of seconds until the store must answer. */
    private static final int WAIT = 20;
    private static final Duration PAUSE_DURING_DELETION = Duration.ofMillis(100);
    private static final int MAX_LOST = 1000;
    private static final Duration PATIENCE = Duration.ofMinutes(1);
    private static final Duration FIRST_PAUSE = Duration.ofMillis(500);
    private static final Duration LONGEST_PAUSE = Duration.ofSeconds(30);

    /**
     * An import has a new state. The members of {@code saving} are for this service, and not for all users.
     *
     * @param isDeleted true if a user deleted the commit after its save
     */
    public record Changed(Saving saving, SavingState state, boolean isDeleted) {
        Changed(Saving saving, SavingState state) {
            this(saving, state, false);
        }
    }

    private static final class Import {
        private final Saving saving;
        /** True if the commit is permanent, and false if it is lost. */
        private final CompletableFuture<Boolean> end = new CompletableFuture<>();
        /** This comes after the message about the end. */
        private final CompletableFuture<Void> told = new CompletableFuture<>();
        private volatile String problem;
        /** A user deleted the commit after its save. */
        private volatile boolean isDeleted;

        private Import(Saving saving) {
            this.saving = saving;
        }
    }

    private final SavingLog log;
    private final StoreClient store;
    private final Duration patience;
    /** The imports that an earlier process did not end. */
    private final List<Saving> unfinished;
    private final ApplicationEventPublisher events;
    private final Map<UUID, Import> imports = new ConcurrentHashMap<>();
    /** The last commits that do not exist any more. A different thread possibly read their entries before. */
    private final Set<UUID> lost = Collections.newSetFromMap(Collections.synchronizedMap(new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<UUID, Boolean> eldest) {
            return size() > MAX_LOST;
        }
    }));
    /** The number of the deletions in each dataset that the store does now. */
    private final Map<String, Integer> deletions = new ConcurrentHashMap<>();
    /** The last import of each dataset. The next one waits for it, thus the automatic validations have the sequence of the commits. */
    private final Map<String, Import> last = new ConcurrentHashMap<>();
    private final ExecutorService workers = Executors.newThreadPerTaskExecutor(Thread.ofVirtual().name("saving-import-", 0).factory());

    /** A request that comes before the first answer of the store must already find the unsaved commits. */
    @Autowired
    public SavingImports(SavingLog log, StoreClient store, ApplicationEventPublisher events) {
        this(log, store, events, PATIENCE);
    }

    SavingImports(SavingLog log, StoreClient store, ApplicationEventPublisher events, Duration patience) {
        this.patience = patience;
        this.log = log;
        this.store = store;
        this.events = events;
        this.unfinished = log.open();
        unfinished.forEach(saving -> imports.put(saving.commit(), new Import(saving)));
    }

    /** The service stopped before the end of these imports. A new import can start before this event, and the store possibly does not have its commit now. */
    // [impl->dsn~import-saving~3]
    @EventListener(ApplicationReadyEvent.class)
    void continueAfterStart() {
        unfinished.forEach(this::follow);
    }

    @Override
    public void destroy() {
        workers.shutdownNow();
    }

    /**
     * Write the import into the database, before the store gets the commit.
     *
     * @param detail what the exchange log tells also after a successful save, or null
     */
    public void start(Saving saving, List<String> models, List<Register.Entry> entries, String detail) {
        // Other requests must not see an entry of the register before this.
        imports.put(saving.commit(), new Import(saving));
        try {
            log.start(saving, models, entries, detail);
        } catch (RuntimeException | Error e) {
            cancel(saving);
            throw e;
        }
    }

    /** Write the entries of a commit that is saved. */
    public void add(String dataset, List<Register.Entry> entries) {
        log.add(dataset, entries);
    }

    /** The commit does not exist. The caller tells the client. */
    public void cancel(Saving saving) {
        try {
            log.cancel(saving);
        } catch (RuntimeException | Error e) {
            LOG.warn("The database does not delete the import of the commit {}. The service tries again.", saving.commit(), e);
            follow(saving);
            return;
        }
        lost.add(saving.commit());
        var found = imports.remove(saving.commit());
        if (found != null) {
            found.end.complete(false);
            found.told.complete(null);
        }
    }

    /** Ask the store in the background until there is a result. */
    public void follow(Saving saving) {
        var next = imports.get(saving.commit());
        var previous = last.put(key(saving.dataset()), next);
        publish(new Changed(saving, SavingState.SAVING));
        workers.execute(() -> {
            try {
                if (previous != null) {
                    previous.told.get();
                }
                finish(next, problem(next));
            } catch (InterruptedException | ExecutionException e) {
                // The service stops. It continues after its next start.
                LOG.info("The service stops before the end of the import with the commit {}.", saving.commit());
            } finally {
                next.told.complete(null);
                last.remove(key(saving.dataset()), next);
            }
        });
    }

    /** @return the reason why the commit is lost, or null if it is saved */
    private String problem(Import item) throws InterruptedException {
        var pause = FIRST_PAUSE;
        while (true) {
            if (workers.isShutdown()) {
                throw new InterruptedException();
            }
            try {
                var answer = store.saving(item.saving.dataset(), item.saving.commit(), WAIT);
                pause = FIRST_PAUSE;
                item.problem = answer.problem();
                if (answer.state() == SavingState.SAVED) {
                    return null;
                } else if (answer.state() == SavingState.FAILED) {
                    return answer.problem() == null ? "The store could not save the import." : answer.problem();
                }
            } catch (StoreException e) {
                if (e.status() == HttpStatus.NOT_FOUND.value()) {
                    // The end of a deletion marks its commits first. Thus this sequence of the tests finds each deleted commit.
                    if (deletions.containsKey(key(item.saving.dataset()))) {
                        Thread.sleep(PAUSE_DURING_DELETION);
                        continue;
                    }
                    return item.isDeleted ? null : "The store stopped before the end of the save.";
                }
                pause = pause(item, pause, e);
            } catch (RuntimeException | Error e) {
                pause = pause(item, pause, e);
            }
        }
    }

    private static Duration pause(Import item, Duration pause, Throwable e) throws InterruptedException {
        if (pause.equals(FIRST_PAUSE)) {
            LOG.warn("The service does not know if the commit {} is saved. It tries again.", item.saving.commit(), e);
        }
        Thread.sleep(pause);
        var next = pause.multipliedBy(2);
        return next.compareTo(LONGEST_PAUSE) > 0 ? LONGEST_PAUSE : next;
    }

    private void finish(Import item, String problem) throws InterruptedException {
        var saving = item.saving;
        var text = problem == null ? null : "The import is lost. Send the files again. " + saving.description() + " The reason: " + problem;
        var pause = FIRST_PAUSE;
        Boolean hasRow = null;
        while (hasRow == null) {
            try {
                hasRow = log.end(saving, text);
            } catch (RuntimeException | Error e) {
                pause = pause(item, pause, e);
            }
        }
        if (problem != null) {
            LOG.warn("The import of the commit {} into the dataset {} is lost: {}", saving.commit(), saving.dataset(), problem);
            lost.add(saving.commit());
        }
        imports.remove(saving.commit());
        item.end.complete(problem == null);
        // Without a row, somebody deleted the dataset.
        if (hasRow) {
            publish(new Changed(saving, problem == null ? SavingState.SAVED : SavingState.FAILED, item.isDeleted));
        }
    }

    /** An error of a listener must not stop the import. */
    private void publish(Changed event) {
        try {
            events.publishEvent(event);
        } catch (RuntimeException | Error e) {
            LOG.error("The service did not do all steps for the state {} of the commit {}", event.state(), event.saving().commit(), e);
        }
    }

    private static String key(String dataset) {
        return dataset.toLowerCase(Locale.ROOT);
    }

    /**
     * Delete commits in the store. The store deletes only saved commits, but it does not know them later. Without this, their imports would be lost ones.
     *
     * @param deletion gives the deleted commits, or null if the store kept all commits
     */
    public List<UUID> duringDeletion(String dataset, Supplier<List<UUID>> deletion) {
        deletions.merge(key(dataset), 1, Integer::sum);
        try {
            var deleted = deletion.get();
            Stream.ofNullable(deleted).flatMap(List::stream).map(imports::get).filter(Objects::nonNull).forEach(item -> item.isDeleted = true);
            return deleted;
        } finally {
            deletions.computeIfPresent(key(dataset), (name, number) -> number == 1 ? null : number - 1);
        }
    }

    /** Test if the commit can still disappear. */
    public boolean isUnsaved(UUID commit) {
        return imports.containsKey(commit);
    }

    /** Test if the commit of an import does not exist any more. */
    public boolean isLost(UUID commit) {
        return lost.contains(commit);
    }

    /** The unsaved imports of a dataset. */
    public List<Saving> of(String dataset) {
        return imports.values().stream().map(item -> item.saving).filter(saving -> saving.dataset().equalsIgnoreCase(dataset)).toList();
    }

    /**
     * Wait for the result of an import, if the commit comes from one that is not saved.
     *
     * @throws StoreException with the status 503 if this needs too much time
     */
    public void await(UUID commit) {
        end(commit);
    }

    /** @return false if the commit is lost */
    private boolean end(UUID commit) {
        var item = imports.get(commit);
        if (item == null) {
            return true;
        }
        return result(item, patience).orElseThrow(() ->
                StoreException.busy("The database does not contain the commit " + commit + " now. Nothing changed. Try again later."));
    }

    /** @return true if the commit is saved, false if it is lost, or empty if the wait was too short */
    private static Optional<Boolean> result(Import item, Duration time) {
        try {
            return Optional.of(item.end.get(time.toMillis(), TimeUnit.MILLISECONDS));
        } catch (TimeoutException e) {
            return Optional.empty();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (ExecutionException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A function that writes the identifier of a commit into a file or into the database must call this first. */
    public void requireSaved(UUID commit) {
        if (!end(commit)) {
            throw new VersionException(Code.NOT_FOUND, "There is no commit " + commit + ". The database could not save its import. Select the version again.");
        }
    }

    /**
     * The state of a commit, from the exchange log or from the store.
     *
     * @param user the name of the user, or null if the service has no login. Only the author of an import gets the problem.
     * @param wait the maximum time until the answer
     */
    // [impl->dsn~saving-state~1]
    public StoreClient.Saving state(String dataset, UUID commit, String user, Duration wait) {
        var item = imports.get(commit);
        if (item != null && item.saving.dataset().equalsIgnoreCase(dataset) && result(item, wait).isEmpty()) {
            return new StoreClient.Saving(commit, SavingState.SAVING, isAuthor(item.saving.author(), user) ? item.problem : null);
        }
        var entry = log.find(dataset, commit).orElse(null);
        if (entry != null && entry.result() == ExchangeLog.Result.FAILED) {
            return new StoreClient.Saving(commit, SavingState.FAILED, isAuthor(entry.author(), user) ? entry.detail() : null);
        }
        var answer = store.saving(dataset, commit, (int) wait.toSeconds());
        return new StoreClient.Saving(commit, answer.state(), null);
    }

    private static boolean isAuthor(String author, String user) {
        return user == null || author.equals(user);
    }
}
