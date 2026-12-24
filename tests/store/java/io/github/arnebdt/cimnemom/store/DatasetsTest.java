package io.github.arnebdt.cimnemom.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arnebdt.cimnemom.store.log.EventLog;
import io.github.arnebdt.cimnemom.store.log.EventLogs;
import io.github.arnebdt.cimnemom.store.log.MemoryEventLogs;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.Selector;
import java.time.Clock;
import java.util.Map;
import org.junit.jupiter.api.Test;

class DatasetsTest {

    private final MemoryEventLogs logs = new MemoryEventLogs();

    private Datasets server(EventLogs logs) {
        return new Datasets(logs, Clock.systemUTC());
    }

    // [utest->dsn~datasets~3]
    @Test
    void aDamagedDatasetDoesNotStopTheOthers() {
        var first = server(logs);
        first.create("good");
        first.create("bad");
        var datasets = server(new EventLogs() {
            @Override
            public Map<String, Long> names() {
                return logs.names();
            }

            @Override
            public EventLog open(String name) {
                if (name.equals("bad")) {
                    throw new IllegalStateException("damaged");
                }
                return logs.open(name);
            }

            @Override
            public EventLog create(String name) {
                throw new AssertionError();
            }

            @Override
            public boolean isReady() {
                return true;
            }

            @Override
            public void close() {
                logs.close();
            }
        });
        datasets.refresh();
        assertThat(datasets.names()).containsExactly("good");
        assertThatThrownBy(() -> datasets.get("bad")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> datasets.create("bad")).hasMessageContaining("exists");
    }

    // [utest->dsn~more-servers~1]
    @Test
    void aServerFindsTheChangesOfADifferentServer() {
        var one = server(logs);
        var two = server(logs);
        one.create("grid");
        two.refresh();
        one.get("grid").createTag("v1", Selector.DEFAULT, "Ada");
        two.refresh();
        assertThat(two.get("GRID").tags()).containsKey("v1");
        assertThat(two.get("grid").history(Selector.DEFAULT, c -> true, 9)).extracting(Commit::message).containsExactly("Create the dataset");
    }
}
