package io.github.arnebdt.cimnemom.nmm.exchange;

import io.github.arnebdt.cimnemom.nmm.change.ModelChanges;
import io.github.arnebdt.cimnemom.nmm.register.ExchangeLog;
import io.github.arnebdt.cimnemom.nmm.register.Register;
import io.github.arnebdt.cimnemom.nmm.register.SavingLog.Saving;
import io.github.arnebdt.cimnemom.nmm.register.SavingLog;
import io.github.arnebdt.cimnemom.nmm.saving.SavingImports;
import io.github.arnebdt.cimnemom.nmm.store.CommitOptions;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Imports in the background at the moments that a test with a server cannot reach. */
// [utest->dsn~import-saving~3]
class ModelImportTest {

    private final ExchangeLog.Memory exchanges = new ExchangeLog.Memory();
    private final Register.Memory register = new Register.Memory();
    private final StoreClient store = mock(StoreClient.class);
    private final SavingImports imports = new SavingImports(new SavingLog.Memory(exchanges, register), store, event -> { });
    private final Saving saving = new Saving("grid", "work", UUID.randomUUID(), UUID.randomUUID(), "anna", "Files: a.xml.");

    @AfterEach
    void stop() {
        imports.destroy();
    }

    private static Register.Entry entry(UUID commit) {
        return new Register.Entry("m1", "cgmes:model:EQ:a", commit, "1", Instant.EPOCH, ExchangeLog.Type.IMPORT, "");
    }

    /** The import of the entry fails after the reading of the register, and before the test of the entry. */
    @Test
    void anEntryThatDisappearsDuringTheReadingIsNotUsed() {
        imports.start(saving, List.of("m1"), List.of(entry(saving.commit())), null);
        var reads = new AtomicInteger();
        var result = ModelImport.permanent("grid", imports, register, commit -> false, () -> {
            var found = register.models("grid", List.of("m1"));
            if (reads.incrementAndGet() == 1) {
                imports.cancel(saving);
            }
            return found;
        }, Map::values);
        assertThat(result).isEmpty();
        assertThat(reads).hasValue(2);
    }

    /** A late transaction can leave the entry of a lost commit. The reading must still have an end. */
    @Test
    void theReadingDeletesTheEntriesOfLostCommits() {
        imports.start(saving, List.of("m1"), List.of(), null);
        imports.cancel(saving);
        register.add("grid", List.of(entry(saving.commit())));
        assertThat(ModelImport.permanent("grid", imports, register, commit -> false, () -> register.models("grid", List.of("m1")), Map::values)).isEmpty();
    }

    /** The branch contains the commit. Then the two imports disappear together. */
    @Test
    void anEntryOfTheSameBranchNeedsNoWait() {
        imports.start(saving, List.of("m1"), List.of(entry(saving.commit())), null);
        assertThat(ModelImport.permanent("grid", imports, register, saving.commit()::equals, () -> register.models("grid", List.of("m1")), Map::values)).hasSize(1);
    }

    /** The store has the commit, but this service has no memory for the answer. */
    @Test
    void anErrorOfTheProcessDoesNotLeaveTheImportOpen() throws Exception {
        var changes = mock(ModelChanges.class);
        when(changes.commitLater(any(), any(), any(), any(), any(), any(), any())).thenAnswer(call -> {
            call.<Runnable>getArgument(6).run();
            throw new OutOfMemoryError("This is a test.");
        });
        when(store.saving(eq("grid"), eq(saving.commit()), anyInt())).thenReturn(new StoreClient.Saving(saving.commit(), StoreClient.SavingState.SAVED, null));
        var service = new ModelImport(store, changes, null, register, null, null, null, null, null, imports, null);
        var plan = new Importer.Plan(new ArrayList<>(), new Importer.Step(saving.commit(), new Changes()), List.of(entry(saving.commit())), Set.of(), List.of(), List.of());
        var record = new Exchanges.Exchange();
        assertThatThrownBy(() -> service.commitLater(saving, new Commit.Info("anna", "Import"), plan, CommitOptions.NONE, record)).isInstanceOf(OutOfMemoryError.class);
        assertThat(record.isLogged).isTrue();
        imports.await(saving.commit());
        assertThat(imports.isUnsaved(saving.commit())).isFalse();
        assertThat(exchanges.entries("grid", 10)).extracting(ExchangeLog.Entry::result).containsExactly(ExchangeLog.Result.DONE);
        assertThat(register.models("grid", List.of("m1"))).hasSize(1);
    }
}
