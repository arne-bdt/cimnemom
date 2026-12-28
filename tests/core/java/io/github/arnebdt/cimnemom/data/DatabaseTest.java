package io.github.arnebdt.cimnemom.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class DatabaseTest {

    /** Without this message, a service with an incomplete configuration would lose its data at the next stop. */
    // [utest->dsn~database-setting~2]
    @Test
    void theOperatorMustSelectADatabase() {
        for (var url : new String[] {null, " "}) {
            assertThatThrownBy(() -> Database.open(new Database.Settings(url, null, null, null, null), "store")).isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("database.url is missing").hasMessageContaining("memory:");
        }
        assertThatThrownBy(() -> Database.open(null, "store")).hasMessageContaining("database.url is missing");
        assertThat(Database.open(new Database.Settings("memory:", null, null, null, null), "store")).isEmpty();
    }
}
