package io.github.arnebdt.cimnemom.nmm.access;

import io.github.arnebdt.cimnemom.nmm.model.DatasetType;
import io.github.arnebdt.cimnemom.nmm.access.DatasetSources.Entry;
import io.github.arnebdt.cimnemom.version.VersionException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The type comes only from the table of the service, and not from the store. */
class DatasetTypesTest {

    // [utest->dsn~dataset-types~4]
    @Test
    void theRecordIsSufficient() {
        var sources = new DatasetSources.Memory();
        sources.put("Grid", new Entry("Grid", DatasetType.MASTER_DATA, null));
        sources.put("week", new Entry("Grid", DatasetType.STUDY, "Mona"));
        // Without a store, a question to it would be an error.
        var types = new DatasetTypes(sources, null);
        assertThat(types.of("GRID")).isEqualTo(DatasetType.MASTER_DATA);
        assertThat(types.of("Week")).isEqualTo(DatasetType.STUDY);
        assertThat(types.hasNoTimes("grid")).isTrue();
        assertThat(types.hasNoTimes("week")).isFalse();
        assertThat(types.isStudy("grid")).isFalse();
        assertThat(types.isStudy("week")).isTrue();
        assertThat(types.isCopy("grid")).isFalse();
        assertThat(types.isCopy("week")).isTrue();
        assertThat(types.isRecordedCreator("week", "Mona")).isTrue();
        assertThat(types.isRecordedCreator("week", "Max")).isFalse();
        assertThat(types.source("week")).isEqualTo("grid");
        assertThat(types.find("unknown")).isEmpty();
        assertThat(types.isStudy("unknown")).isFalse();
        assertThat(types.source("unknown")).isNull();
        for (var name : new String[] {"unknown", "weekend"}) {
            assertThatThrownBy(() -> types.of(name)).isInstanceOf(VersionException.class).hasMessage("The dataset " + name + " does not exist.");
        }
    }
}
