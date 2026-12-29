package io.github.arnebdt.cimnemom.nmm.exchange;

import io.github.arnebdt.cimnemom.nmm.exchange.ImportSequence.Position;
import io.github.arnebdt.cimnemom.nmm.exchange.ImportSequence.Turn;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

/** The sequence of imports, without files. Each import must get an answer. */
// [utest->dsn~import-sequence~1]
@Timeout(60)
class ImportTurnsTest {

    private static final UUID A = UUID.randomUUID();
    private static final UUID B = UUID.randomUUID();
    private static final UUID HEAD = UUID.randomUUID();
    private Instant now = Instant.EPOCH;
    private final ImportSequence sequence = sequence(Duration.ofSeconds(30));
    private final ExecutorService threads = Executors.newVirtualThreadPerTaskExecutor();

    private ImportSequence sequence(Duration patience) {
        return new ImportSequence(patience, Duration.ofHours(1), () -> now);
    }

    @AfterEach
    void stop() {
        threads.shutdownNow();
    }

    private Turn enter(UUID request, UUID after) {
        return sequence.enter("anna", "grid", "main", new Position(request, after));
    }

    /** Wait for the start and the end of the import before this one, as an import does it. */
    private Future<UUID> run(Turn turn) {
        return threads.submit(() -> {
            try (turn) {
                turn.awaitStart();
                turn.start();
                var before = turn.awaitBefore();
                turn.done(HEAD);
                return before;
            }
        });
    }

    private static void assertWaits(Future<?> future) {
        assertThatThrownBy(() -> future.get(100, TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);
    }

    private static void assertCode(Callable<?> action, Code code) {
        var problem = catchThrowableOfType(VersionException.class, () -> {
            try {
                action.call();
            } catch (ExecutionException e) {
                throw e.getCause();
            }
        });
        assertThat(problem).isNotNull();
        assertThat(problem.code()).as(problem.getMessage()).isEqualTo(code);
    }

    @Test
    void anImportWaitsForTheOneBefore() throws Exception {
        var first = enter(A, null);
        assertThat(first.isFirst()).isTrue();
        assertThat(first.awaitBefore()).isNull();
        var second = enter(B, A);
        assertThat(second.isFirst()).isFalse();
        var started = threads.submit(second::awaitStart);
        assertWaits(started);
        first.start();
        started.get();
        var ended = threads.submit(second::awaitBefore);
        assertWaits(ended);
        first.done(HEAD);
        first.close();
        assertThat(ended.get()).isEqualTo(HEAD);
    }

    @Test
    void theRequestsCanArriveInAnySequence() throws Exception {
        var ids = new ArrayList<UUID>();
        for (int i = 0; i < 200; i++) {
            ids.add(UUID.randomUUID());
        }
        var positions = new ArrayList<Integer>();
        for (int i = 0; i < ids.size(); i++) {
            positions.add(i);
        }
        Collections.shuffle(positions, new Random(1));
        var results = new ArrayList<Future<UUID>>();
        for (int i : positions) {
            results.add(threads.submit(() -> run(enter(ids.get(i), i == 0 ? null : ids.get(i - 1))).get()));
        }
        for (var result : results) {
            result.get();
        }
    }

    @Test
    void aFailureAlsoEndsTheImportsAfterIt() {
        // Before the start of the first import, and after it.
        for (boolean isStarted : new boolean[] {false, true}) {
            var ids = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
            var first = enter(ids.get(0), null);
            var second = run(enter(ids.get(1), ids.get(0)));
            var third = run(enter(ids.get(2), ids.get(1)));
            if (isStarted) {
                first.start();
            }
            assertWaits(third);
            first.close();
            assertCode(second::get, Code.IMPORT_BEFORE);
            assertCode(third::get, Code.IMPORT_BEFORE);
            // Also a late request gets the answer immediately.
            assertCode(() -> run(enter(null, ids.get(0))).get(), Code.IMPORT_BEFORE);
        }
    }

    @Test
    void anUnknownImportIsAnErrorAfterSomeTime() {
        var impatient = sequence(Duration.ofMillis(50));
        try (var turn = impatient.enter("anna", "grid", "main", new Position(null, A))) {
            assertThatThrownBy(turn::awaitStart).isInstanceOfSatisfying(VersionException.class, e -> assertThat(e.code()).isEqualTo(Code.IMPORT_BEFORE)).hasMessageContaining(A.toString());
        }
        // The identifiers of a different user or dataset are also unknown.
        run(enter(A, null));
        for (var turn : List.of(impatient.enter("ben", "grid", "main", new Position(null, A)), impatient.enter("anna", "other", "main", new Position(null, A)))) {
            assertCode(() -> run(turn).get(), Code.IMPORT_BEFORE);
        }
    }

    /** Without a test, each import of a circle would wait for the next one without an end. */
    @Test
    void aCircleIsAnError() {
        assertCode(() -> run(enter(A, A)).get(), Code.INVALID);
        var ids = List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID());
        var turns = new ArrayList<Future<UUID>>();
        for (int i = 0; i < 3; i++) {
            turns.add(run(enter(ids.get(i), ids.get((i + 1) % 3))));
        }
        var codes = turns.stream().map(turn -> catchThrowableOfType(ExecutionException.class, turn::get).getCause()).map(e -> ((VersionException) e).code()).toList();
        assertThat(codes).containsOnly(Code.INVALID, Code.IMPORT_BEFORE).contains(Code.INVALID);
    }

    @Test
    void anIdentifierIsForOneImportAndOneBranch() throws Exception {
        run(enter(A, null)).get();
        assertCode(() -> enter(A, null), Code.EXISTS);
        assertCode(() -> run(sequence.enter("anna", "grid", "work", new Position(B, A))).get(), Code.INVALID);
        assertCode(() -> Position.of("x", null), Code.INVALID);
        assertThat(Position.of(null, A.toString())).isEqualTo(new Position(null, A));
        assertThat(Position.of(null, null)).isEqualTo(Position.NONE);
    }

    @Test
    void theServiceForgetsAnIdentifierSomeTimeAfterTheEnd() throws Exception {
        var open = enter(B, null);
        run(enter(A, null)).get();
        now = now.plus(Duration.ofHours(1));
        assertCode(() -> enter(A, null), Code.EXISTS);
        now = now.plus(Duration.ofSeconds(1));
        run(enter(A, null)).get();
        // An import that did not end stays known.
        assertCode(() -> enter(B, null), Code.EXISTS);
        open.close();
    }

    @Test
    void aStopOfTheServerEndsTheWait() throws Exception {
        var first = enter(A, null);
        var second = enter(B, A);
        var problem = new Throwable[1];
        var thread = Thread.ofVirtual().start(() -> problem[0] = catchThrowableOfType(VersionException.class, second::awaitStart));
        thread.interrupt();
        thread.join();
        assertThat(((VersionException) problem[0]).code()).isEqualTo(Code.BUSY);
        first.close();
    }
}
