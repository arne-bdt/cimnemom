package io.github.arnebdt.cimnemom.core.grid;

import io.github.arnebdt.cimnemom.core.store.Conflict;
import io.github.arnebdt.cimnemom.core.store.Entries;
import io.github.arnebdt.cimnemom.core.store.Merge;
import io.github.arnebdt.cimnemom.core.store.SavedChange;
import io.github.arnebdt.cimnemom.core.store.Store;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.ForkJoinTask;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import javax.sql.DataSource;

/** The start of this module. All access to data begins with {@link #grids}, which always belongs to one caller. */
public final class GridSystem implements AutoCloseable {

    private static final System.Logger LOG = System.getLogger(GridSystem.class.getName());
    private final Settings settings;
    private final Permissions permissions;
    private final ForkJoinPool threads;
    private final Store store;
    private final Tables tables;
    private final Checks checks;
    private final Events events = new Events();
    private final Uploads uploads;
    private final Jobs jobs;
    private final Map<UUID, Study> studies = new ConcurrentHashMap<>();
    private final Map<UUID, GridDraft> drafts = new ConcurrentHashMap<>();
    private final Map<UUID, Schema> schemas = new ConcurrentHashMap<>();
    private final ScheduledExecutorService clock = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().daemon().name("life").factory());

    /**
     * @param source one connection for each thread that uses the system, and one more
     * @param folder for the files of the store and for uploaded files
     */
    public GridSystem(DataSource source, Path folder, Settings settings, Permissions permissions) {
        this.settings = settings;
        this.permissions = permissions;
        threads = new ForkJoinPool(settings.threads());
        store = new Store(source, folder.resolve("graphs"), threads);
        store.delete(store.unnamed());
        tables = new Tables(source);
        tables.studies().forEach(study -> studies.put(study.id(), study));
        checks = new Checks(tables, settings);
        uploads = new Uploads(folder.resolve("uploads"), settings);
        jobs = new Jobs(events);
        long pause = Math.max(1, settings.life().toMillis() / 10);
        clock.scheduleWithFixedDelay(this::endOld, pause, pause, TimeUnit.MILLISECONDS);
    }

    public CallerGrids grids(String who) {
        return new CallerGrids(this, new Access(who, permissions));
    }

    public Checks checks() {
        return checks;
    }

    public Jobs jobs() {
        return jobs;
    }

    public Uploads.Own files(String who) {
        return uploads.of(who);
    }

    public Events events() {
        return events;
    }

    /** In the sequence of the administrator. */
    public List<ProfileSetting> profiles() {
        return tables.profiles();
    }

    public void setProfiles(List<ProfileSetting> profiles) {
        tables.setProfiles(profiles);
    }

    /** Make the tables of an other module of the core. */
    public void makeTables(Class<?> module, String file) {
        tables.execute(module, file);
    }

    Settings settings() {
        return settings;
    }

    Store store() {
        return store;
    }

    Merge merge(Entries base, Entries now, Entries mine, Map<Conflict, Boolean> decisions) {
        return threads.invoke(ForkJoinTask.adapt(() -> Merge.of(base, now, mine, store::graph, decisions)));
    }

    /** There are few schemas, and a version never changes. Thus each one stays in the memory. */
    Schema schema(UUID version) {
        return schemas.computeIfAbsent(version, id -> new Schema(store.graph(id)));
    }

    Collection<Study> studies() {
        return studies.values();
    }

    Study study(UUID id) {
        return Optional.ofNullable(studies.get(id)).orElseThrow(NoSuchElementException::new);
    }

    /** A person has a maximum of one unsaved change for each study. If there is one, it is the result. */
    synchronized GridDraft add(GridDraft draft) {
        return drafts().filter(old -> old.who().equals(draft.who()) && old.study().id().equals(draft.study().id())).findFirst().orElseGet(() -> {
            drafts.put(draft.id(), draft);
            return draft;
        });
    }

    void remove(GridDraft draft) {
        drafts.remove(draft.id(), draft);
        jobs.forget(draft.id());
    }

    Optional<GridDraft> draft(UUID id) {
        return Optional.ofNullable(drafts.get(id));
    }

    Stream<GridDraft> drafts() {
        return drafts.values().stream().sorted((one, other) -> one.id().compareTo(other.id()));
    }

    void isSaved(Study study, SavedChange change) {
        studies.put(study.id(), study);
        events.send(who -> Optional.ofNullable(grids(who).visible(change)));
    }

    private void endOld() {
        var end = Instant.now().minus(settings.life());
        drafts.values().stream().filter(draft -> draft.used().isBefore(end)).forEach(draft -> attempt(draft::close));
        attempt(() -> uploads.deleteOld(end));
        attempt(() -> jobs.deleteOld(end));
    }

    /** An error, for example without the database, must not stop the clock. */
    private static void attempt(Runnable end) {
        try {
            end.run();
        } catch (RuntimeException e) {
            LOG.log(System.Logger.Level.WARNING, "Something old does not end", e);
        }
    }

    @Override
    public void close() {
        clock.shutdownNow();
        jobs.close();
        store.close();
        threads.shutdown();
    }
}
