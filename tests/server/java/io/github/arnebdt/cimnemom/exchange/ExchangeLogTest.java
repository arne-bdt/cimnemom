package io.github.arnebdt.cimnemom.exchange;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.arnebdt.cimnemom.exchange.ExchangeLog.Entry;
import io.github.arnebdt.cimnemom.exchange.ExchangeLog.Result;
import io.github.arnebdt.cimnemom.exchange.ExchangeLog.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ExchangeLogTest {

    // [utest->dsn~exchange-log~1]
    @Test
    void anInterruptedEntryDoesNotDamageTheOthers(@TempDir Path directory) throws Exception {
        var one = new Entry(Instant.EPOCH, Type.IMPORT, Result.FAILED, "Zo\u00eb", null, List.of("urn:uuid:1"), "line 1\nline 2");
        var two = new Entry(Instant.EPOCH, Type.EXPORT, Result.DONE, "Ada", null, List.of(), null);
        new ExchangeLog(directory).add(one);
        Files.write(directory.resolve("exchange.jsonl"), new byte[] {'\n', '{', '"', (byte) 0xC3}, StandardOpenOption.APPEND);
        new ExchangeLog(directory).add(two);
        assertThat(new ExchangeLog(directory).entries(10)).containsExactly(two, one);
    }
}
