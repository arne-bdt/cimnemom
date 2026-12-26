package io.github.arnebdt.cimnemom.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class TasksTest {

    private final Tasks<String> tasks = new Tasks<>(status -> status.startsWith("done"));
    private final UUID id = UUID.randomUUID();

    @Test
    void aClientWaitsForTheNextStatus() throws Exception {
        assertThat(tasks.add(id, "a")).isTrue();
        assertThat(tasks.add(id, "b")).isFalse();
        // The client does not know this status. Thus there is no delay.
        assertThat(tasks.await(id, "other"::equals)).isEqualTo("a");
        var answer = CompletableFuture.supplyAsync(() -> tasks.await(id, "a"::equals));
        Thread.sleep(Duration.ofMillis(50));
        assertThat(answer).isNotDone();
        tasks.change(id, status -> status + "b");
        assertThat(answer.get(5, TimeUnit.SECONDS)).isEqualTo("ab");
        // After the end, nothing can change.
        tasks.change(id, status -> "done");
        assertThat(tasks.await(id, "done"::equals)).isEqualTo("done");
    }

    @Test
    void aRemovedTaskStaysAway() throws Exception {
        tasks.add(id, "a");
        var answer = CompletableFuture.supplyAsync(() -> tasks.await(id, "a"::equals));
        assertThat(tasks.remove(id)).isEqualTo("a");
        assertThat(answer.get(5, TimeUnit.SECONDS)).isNull();
        assertThat(tasks.change(id, status -> "b")).isNull();
        assertThat(tasks.get(id)).isNull();
    }

    @Test
    void onlyOldTasksWithAnEndDisappear() {
        tasks.add(id, "operates");
        var others = Stream.generate(UUID::randomUUID).limit(1000).toList();
        others.forEach(other -> tasks.add(other, "done"));
        assertThat(tasks.get(id)).isEqualTo("operates");
        assertThat(tasks.get(others.getFirst())).isNull();
        assertThat(tasks.list()).hasSize(1000).last().isEqualTo("operates");
    }
}
