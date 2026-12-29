package io.github.arnebdt.cimnemom.nmm.workflow;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import io.github.arnebdt.cimnemom.nmm.saving.SavingImports;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient.SavingState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.workflow.SavedCommits.State;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SavedCommitsTest {

    private final SavingImports imports = mock();
    private final SavedCommits saved = new SavedCommits(imports);
    private final UUID commit = UUID.randomUUID();

    private State stateOf(SavingState state) {
        when(imports.state(eq("grid"), eq(commit), any(), any())).thenReturn(new StoreClient.Saving(commit, state, null));
        return saved.state("grid", commit);
    }

    // [utest->dsn~workflow-saved~2]
    @Test
    void aStepWaitsForAnImportInTheBackground() {
        assertThat(stateOf(SavingState.SAVING)).isEqualTo(State.WAITING);
        assertThat(stateOf(SavingState.SAVED)).isEqualTo(State.SAVED);
        assertThat(stateOf(SavingState.FAILED)).isEqualTo(State.LOST);
    }

    // [utest->dsn~workflow-saved~2]
    @Test
    void anUnknownCommitIsLostButADifferentErrorIsNot() {
        var problem = mock(StoreClient.StoreException.class);
        when(imports.state(any(), any(), any(), any())).thenThrow(problem);
        when(problem.status()).thenReturn(404, 503);
        assertThat(saved.state("grid", commit)).isEqualTo(State.LOST);
        assertThatThrownBy(() -> saved.state("grid", commit)).isSameAs(problem);
    }
}
