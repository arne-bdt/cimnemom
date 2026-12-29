package io.github.arnebdt.cimnemom.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class TasksTest {

    private final Tasks<String> tasks = new Tasks<>(status -> status.startsWith("done"), status -> 0, new Tasks.Limits(0, 1000, Duration.ofSeconds(20)));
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

    @Test
    void largeResultsUseALimitedSpace() {
        var large = new Tasks<String>(status -> status.startsWith("done"), String::length, new Tasks.Limits(20, 1000, Duration.ofSeconds(20)));
        var others = Stream.generate(UUID::randomUUID).limit(3).toList();
        large.add(id, "operates");
        others.forEach(other -> large.add(other, "a"));
        others.forEach(other -> large.change(other, status -> "done 1234"));
        // 8 + 9 + 9 is more than 20. A task that did not end stays.
        assertThat(large.list()).containsExactly("done 1234", "operates");
        assertThat(large.get(others.getLast())).isNotNull();
        // The newest result stays, also if it is larger than the space.
        large.add(others.getFirst(), "a");
        large.change(others.getFirst(), status -> "done " + "x".repeat(30));
        assertThat(large.get(others.getFirst())).isNotNull();
        assertThat(large.get(others.getLast())).isNull();
        large.remove(others.getFirst());
        large.add(others.get(1), "done 1234");
        assertThat(large.list()).containsExactly("done 1234", "operates");
    }
}
