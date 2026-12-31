package io.github.arnebdt.cimnemom.nmm.workflow;

import io.github.arnebdt.cimnemom.nmm.config.TestSettings;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.workflow.SavedCommits.State;
import io.github.arnebdt.cimnemom.nmm.workflow.Work.Attempt;
import io.github.arnebdt.cimnemom.nmm.workflow.Work.Call;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** The store saves nothing in the background at this time. Thus this test uses a different answer of the class for this question. */
class StepDataTest {

    private static final UUID FIRST = new UUID(0, 1);
    private static final UUID SECOND = new UUID(0, 2);

    private final StoreClient store = mock();
    private final SavedCommits saved = mock();
    private final StepData data = new StepData(store, saved, TestSettings.with(Map.of()));
    private final List<String> texts = new ArrayList<>();
    private final List<UUID> inputs = new ArrayList<>();
    private boolean isValid = true;

    private final Call call = new Call() {
        @Override
        public Attempt attempt() {
            return new Attempt(FIRST, 1, FIRST, "d", "main", "d", null, "W", "w", "hash", null, 0, 1, null, null, null, null, null);
        }

        @Override
        public void check() throws InterruptedException {
            if (!isValid) {
                throw new InterruptedException();
            }
        }

        @Override
        public void protect(Runnable action) {
            action.run();
        }

        @Override
        public void save(UUID input, JsonNode work) {
            inputs.add(input);
        }

        @Override
        public void progress(String text, Integer done, Integer total) {
            texts.add(text);
        }
    };

    // [utest->dsn~workflow-saved~2]
    @Test
    void waitsUntilTheCommitIsPermanent() throws Exception {
        when(store.head("d", "main")).thenReturn(FIRST);
        when(saved.state("d", FIRST)).thenReturn(State.WAITING, State.WAITING, State.SAVED);
        assertThat(data.newest(call)).isEqualTo(FIRST);
        assertThat(texts).containsExactly("The server saves the data.");
        assertThat(inputs).containsExactly(FIRST);
    }

    // [utest->dsn~workflow-saved~2]
    @Test
    void readsTheNewestCommitAgainAfterALoss() throws Exception {
        when(store.head("d", "main")).thenReturn(FIRST, SECOND);
        when(saved.state("d", FIRST)).thenReturn(State.WAITING, State.LOST);
        when(saved.state("d", SECOND)).thenReturn(State.SAVED);
        assertThat(data.newest(call)).isEqualTo(SECOND);
        assertThat(inputs).containsExactly(SECOND);
    }

    // [utest->dsn~workflow-saved~2]
    @Test
    void anOldAttemptDoesNotWait() {
        when(store.head("d", "main")).thenReturn(FIRST);
        when(saved.state("d", FIRST)).thenReturn(State.WAITING);
        isValid = false;
        assertThatThrownBy(() -> data.newest(call)).isInstanceOf(InterruptedException.class);
        assertThat(inputs).isEmpty();
    }

    // [utest->dsn~capability-limits~1]
    @Test
    void thePauseOfAStepHasALimit() {
        var limits = WorkflowEngine.limitsOf(TestSettings.with(Map.of("nmm.engine.longest-pause", "5s")).engine());
        assertThat(IntStream.of(1, 2, 3, 4, 1000).mapToObj(limits::pauseBefore).map(Duration::toSeconds)).containsExactly(1L, 2L, 4L, 5L, 5L);
    }
}
