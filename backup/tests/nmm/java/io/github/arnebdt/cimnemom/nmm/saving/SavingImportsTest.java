package io.github.arnebdt.cimnemom.nmm.saving;

import com.sun.net.httpserver.HttpServer;
import io.github.arnebdt.cimnemom.data.Database;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.register.ExchangeLog.Result;
import io.github.arnebdt.cimnemom.nmm.register.ExchangeLog;
import io.github.arnebdt.cimnemom.nmm.register.Register;
import io.github.arnebdt.cimnemom.nmm.register.SavingLog.Saving;
import io.github.arnebdt.cimnemom.nmm.register.SavingLog;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient.SavingState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient.StoreException;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The service stops, or one of its two partners does not answer. */
class SavingImportsTest {

    private final ExchangeLog.Memory exchanges = new ExchangeLog.Memory();
    private final Register.Memory register = new Register.Memory();
    private final SavingLog log = new SavingLog.Memory(exchanges, register);
    /** The answers of the store for each commit. Without an entry, it does not know the commit. */
    private final Map<UUID, String> answers = new ConcurrentHashMap<>();
    private final BlockingQueue<SavingImports.Changed> events = new LinkedBlockingQueue<>();
    private final List<SavingImports> services = new ArrayList<>();
    private HttpServer server;

    @BeforeEach
    void startStore() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
        server.createContext("/", exchange -> {
            var id = UUID.fromString(exchange.getRequestURI().getPath().split("/")[4]);
            var state = answers.get(id);
            if ("SAVING".equals(state)) {
                try {
                    Thread.sleep(50);
                } catch (InterruptedException e) {
                    throw new IllegalStateException(e);
                }
            }
            int status = state == null ? 404 : state.equals("NONE") ? 503 : 200;
            var body = ("{\"commit\":\"" + id + "\",\"state\":\"" + state + "\"" + ("SAVING".equals(state) ? ",\"problem\":\"The database does not answer.\"" : "") + "}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(status, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        services.forEach(SavingImports::destroy);
        server.stop(0);
    }

    private SavingImports service(SavingLog log) {
        var settings = new Binder(new MapConfigurationPropertySource(Map.of("nmm.store-url", "http://localhost:" + server.getAddress().getPort()))).bind("nmm", NmmSettings.class).get();
        var service = new SavingImports(log, new StoreClient(settings, RestClient.builder()), event -> events.add((SavingImports.Changed) event));
        services.add(service);
        return service;
    }

    private static Saving saving() {
        return new Saving("grid", "main", UUID.randomUUID(), UUID.randomUUID(), "anna", "Files: a.xml.");
    }

    private SavingImports.Changed next() throws InterruptedException {
        var event = events.poll(20, TimeUnit.SECONDS);
        assertThat(event).as("There is no event.").isNotNull();
        return event;
    }

    private Result result(Saving saving) {
        return log.find("grid", saving.commit()).map(ExchangeLog.Entry::result).orElse(null);
    }

    // [utest->dsn~import-saving~3]
    @Test
    void aRestartFindsTheResultOfEachImport() throws Exception {
        var saved = saving();
        var open = saving();
        var lost = saving();
        List.of(saved, open, lost).forEach(saving -> log.start(saving, List.of("m" + saving.commit()), List.of(), null));
        answers.put(saved.commit(), "SAVED");
        answers.put(open.commit(), "SAVING");
        var service = service(log);
        // A request can come before the service asks the store.
        assertThat(service.isUnsaved(lost.commit())).isTrue();
        assertThat(service.of("GRID")).containsExactlyInAnyOrder(saved, open, lost);
        service.continueAfterStart();
        // The first answer of the store can come before the service told the state of the other imports.
        assertThat(List.of(next(), next(), next(), next())).containsExactlyInAnyOrder(new SavingImports.Changed(saved, SavingState.SAVING), new SavingImports.Changed(open, SavingState.SAVING),
                new SavingImports.Changed(lost, SavingState.SAVING), new SavingImports.Changed(saved, SavingState.SAVED));
        // The next import waits, thus the validations have the sequence of the commits.
        assertThat(events.poll(300, TimeUnit.MILLISECONDS)).isNull();
        assertThat(service.state("grid", open.commit(), "anna", Duration.ZERO).problem()).isEqualTo("The database does not answer.");
        assertThat(service.state("grid", open.commit(), "bert", Duration.ZERO).problem()).isNull();
        answers.put(open.commit(), "SAVED");
        assertThat(next()).isEqualTo(new SavingImports.Changed(open, SavingState.SAVED));
        assertThat(next()).isEqualTo(new SavingImports.Changed(lost, SavingState.FAILED));
        assertThat(List.of(result(saved), result(open), result(lost))).containsExactly(Result.DONE, Result.DONE, Result.FAILED);
        assertThat(service.state("grid", lost.commit(), "anna", Duration.ZERO).problem()).contains("Files: a.xml.");
        assertThat(service.state("grid", lost.commit(), "bert", Duration.ZERO).problem()).isNull();
        service.requireSaved(saved.commit());
    }

    /** The web server accepts requests before the start is complete. The store gets the commit of such an import only later. */
    // [utest->dsn~import-saving~3]
    @Test
    void anImportDuringTheStartIsNotLost() throws Exception {
        var service = service(log);
        var saving = saving();
        service.start(saving, List.of("m1"), List.of(), null);
        service.continueAfterStart();
        assertThat(events.poll(500, TimeUnit.MILLISECONDS)).isNull();
        assertThat(result(saving)).isEqualTo(Result.SAVING);
        answers.put(saving.commit(), "SAVED");
        service.follow(saving);
        assertThat(next().state()).isEqualTo(SavingState.SAVING);
        assertThat(next().state()).isEqualTo(SavingState.SAVED);
    }

    /** Without an answer, nobody knows if the import is lost. */
    // [utest->dsn~import-saving~3]
    @Test
    void aStoreWithoutAnAnswerIsNoFailure() throws Exception {
        var saving = saving();
        answers.put(saving.commit(), "NONE");
        var service = service(log);
        service.start(saving, List.of("m1"), List.of(), null);
        service.follow(saving);
        assertThat(next().state()).isEqualTo(SavingState.SAVING);
        assertThat(events.poll(800, TimeUnit.MILLISECONDS)).isNull();
        // The service stops at this time, and starts again.
        service.destroy();
        assertThat(result(saving)).isEqualTo(Result.SAVING);
        var second = service(log);
        second.continueAfterStart();
        assertThat(next().state()).isEqualTo(SavingState.SAVING);
        answers.put(saving.commit(), "SAVED");
        assertThat(next().state()).isEqualTo(SavingState.SAVED);
        assertThat(result(saving)).isEqualTo(Result.DONE);
    }

    /** A log whose database does not answer for some attempts. */
    private record Broken(SavingLog log, AtomicInteger failures) implements SavingLog {

        /** From this number on, the failures are errors of the process. */
        private static final int LACK_OF_MEMORY = 1000;

        private void fail() {
            int left = failures.getAndDecrement();
            if (left > LACK_OF_MEMORY) {
                failures.compareAndSet(LACK_OF_MEMORY, 0);
                throw new OutOfMemoryError("This is a test.");
            }
            if (left > 0) {
                throw new Database.DatabaseException(new SQLException("The connection is lost.", "08006"));
            }
        }

        @Override
        public void start(Saving saving, List<String> models, List<Register.Entry> entries, String detail) {
            // The transaction is complete, but its answer is lost.
            log.start(saving, models, entries, detail);
            fail();
        }

        @Override
        public void add(String dataset, List<Register.Entry> entries) {
            log.add(dataset, entries);
        }

        @Override
        public void cancel(Saving saving) {
            fail();
            log.cancel(saving);
        }

        @Override
        public boolean end(Saving saving, String problem) {
            fail();
            return log.end(saving, problem);
        }

        @Override
        public List<Saving> open() {
            return log.open();
        }

        @Override
        public Optional<ExchangeLog.Entry> find(String dataset, UUID commit) {
            return log.find(dataset, commit);
        }
    }

    // [utest->dsn~import-saving~3]
    @Test
    void theResultWaitsForTheDatabase() throws Exception {
        var failures = new AtomicInteger();
        var service = service(new Broken(log, failures));
        var saving = saving();
        answers.put(saving.commit(), "SAVED");
        service.start(saving, List.of("m1"), List.of(), null);
        failures.set(2);
        service.follow(saving);
        assertThat(next().state()).isEqualTo(SavingState.SAVING);
        assertThat(service.isUnsaved(saving.commit())).isTrue();
        service.requireSaved(saving.commit());
        assertThat(next().state()).isEqualTo(SavingState.SAVED);
        assertThat(result(saving)).isEqualTo(Result.DONE);
    }

    /** Without this rule, the import would never end, and later imports of the same model would always wait. */
    // [utest->dsn~import-saving~3]
    @Test
    void aLackOfMemoryDoesNotLeaveAnImportOpen() throws Exception {
        var failures = new AtomicInteger();
        var service = service(new Broken(log, failures));
        var saving = saving();
        answers.put(saving.commit(), "SAVED");
        service.start(saving, List.of("m1"), List.of(), null);
        failures.set(1003);
        service.follow(saving);
        assertThat(next().state()).isEqualTo(SavingState.SAVING);
        assertThat(next().state()).isEqualTo(SavingState.SAVED);
        assertThat(result(saving)).isEqualTo(Result.DONE);
        assertThat(service.isUnsaved(saving.commit())).isFalse();
        var second = saving();
        failures.set(1001);
        assertThatThrownBy(() -> service.start(second, List.of("m2"), List.of(), null)).isInstanceOf(OutOfMemoryError.class);
        assertThat(service.isUnsaved(second.commit())).isFalse();
        assertThat(result(second)).isNull();
    }

    /** The store knows the commit until the deletion, and the answer of the deletion comes later. */
    // [utest->dsn~import-saving~3]
    @Test
    void aDeletedCommitIsNotLost() throws Exception {
        var service = service(log);
        var deleted = saving();
        var lost = saving();
        for (var saving : List.of(deleted, lost)) {
            service.start(saving, List.of("m" + saving.commit()), List.of(), null);
        }
        assertThat(service.duringDeletion("GRID", () -> {
            service.follow(deleted);
            service.follow(lost);
            try {
                assertThat(next().state()).isEqualTo(SavingState.SAVING);
                assertThat(next().state()).isEqualTo(SavingState.SAVING);
                assertThat(events.poll(500, TimeUnit.MILLISECONDS)).isNull();
            } catch (InterruptedException e) {
                throw new IllegalStateException(e);
            }
            return List.of(deleted.commit(), UUID.randomUUID());
        })).hasSize(2);
        assertThat(next()).isEqualTo(new SavingImports.Changed(deleted, SavingState.SAVED, true));
        assertThat(next()).isEqualTo(new SavingImports.Changed(lost, SavingState.FAILED));
        assertThat(log.find("grid", deleted.commit()).orElseThrow().detail()).isNull();
        assertThat(result(deleted)).isEqualTo(Result.DONE);
        assertThat(service.duringDeletion("grid", () -> null)).isNull();
    }

    // [utest->dsn~import-saving~3]
    @Test
    void anImportWithoutARowDoesNotStart() throws Exception {
        var failures = new AtomicInteger(3);
        var service = service(new Broken(log, failures));
        var saving = saving();
        assertThatThrownBy(() -> service.start(saving, List.of("m1"), List.of(), null)).isInstanceOf(Database.DatabaseException.class);
        // The database also did not delete the row. Later, the store tells that it does not know the commit.
        assertThat(next().state()).isEqualTo(SavingState.SAVING);
        assertThatThrownBy(() -> service.requireSaved(saving.commit())).isInstanceOf(VersionException.class).hasMessageContaining("could not save");
        assertThat(next().state()).isEqualTo(SavingState.FAILED);
        assertThat(result(saving)).isEqualTo(Result.FAILED);
        var cancelled = saving();
        service.start(cancelled, List.of("m2"), List.of(), null);
        service.cancel(cancelled);
        assertThat(service.isUnsaved(cancelled.commit())).isFalse();
        assertThat(result(cancelled)).isNull();
    }

    // [utest->dsn~import-saving~3]
    @Test
    void aWaitHasALimit() {
        var saving = saving();
        var service = new SavingImports(log, null, event -> { }, Duration.ofMillis(50));
        services.add(service);
        service.start(saving, List.of("m1"), List.of(), null);
        assertThatThrownBy(() -> service.requireSaved(saving.commit())).isInstanceOf(StoreException.class).hasMessageContaining("busy");
        assertThatThrownBy(() -> service.await(saving.commit())).isInstanceOf(StoreException.class);
        assertThat(service.state("grid", saving.commit(), null, Duration.ofMillis(10)).state()).isEqualTo(SavingState.SAVING);
    }
}
