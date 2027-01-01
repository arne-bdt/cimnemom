package io.github.arnebdt.cimnemom.nmm.exchange;

import io.github.arnebdt.cimnemom.nmm.access.GrantLog;
import io.github.arnebdt.cimnemom.nmm.access.LoginSettings;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.register.ExchangeLog;
import java.io.IOException;
import java.lang.reflect.Proxy;
import java.util.List;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** An error of the exchange log must not change the answer of an import. */
class ExchangesTest {

    private static final Users USERS = new Users(new LoginSettings("", "", "cimnemom", "", List.of("main")), new GrantLog.Memory(), null, null, null, null);

    // [utest->dsn~exchange-log~5]
    @Test
    void aCompleteImportStaysASuccessWithoutTheLog() throws Exception {
        var broken = (ExchangeLog) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {ExchangeLog.class}, (proxy, method, arguments) -> {
            throw new IllegalStateException("The database does not answer.");
        });
        var exchanges = new Exchanges(broken, USERS);
        assertThat(exchanges.<String>record("grid", ExchangeLog.Type.IMPORT, "anna", exchange -> "commit")).isEqualTo("commit");
        // The client gets the reason of the import, and not the problem of the log.
        assertThatThrownBy(() -> exchanges.record("grid", ExchangeLog.Type.IMPORT, "anna", exchange -> {
            throw new IOException("The file is not complete.");
        })).isInstanceOf(IOException.class).hasMessage("The file is not complete.");
    }

    // [utest->dsn~exchange-log~5]
    @Test
    void theLogTellsTheReasonOfAFailure() {
        var log = new ExchangeLog.Memory();
        assertThatThrownBy(() -> new Exchanges(log, USERS).record("grid", ExchangeLog.Type.IMPORT, "anna", exchange -> {
            exchange.models.add("urn:uuid:1");
            throw new IllegalStateException("The disk is full.");
        })).hasMessage("The disk is full.");
        assertThat(log.entries("grid", 10)).singleElement().satisfies(entry -> {
            assertThat(entry.result()).isEqualTo(ExchangeLog.Result.FAILED);
            assertThat(entry.detail()).isEqualTo("The disk is full.");
            assertThat(entry.models()).containsExactly("urn:uuid:1");
            assertThat(entry.commit()).isNull();
        });
    }
}
