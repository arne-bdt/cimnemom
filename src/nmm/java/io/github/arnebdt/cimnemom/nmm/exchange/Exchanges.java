package io.github.arnebdt.cimnemom.nmm.exchange;

import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.register.ExchangeLog.Result;
import io.github.arnebdt.cimnemom.nmm.register.ExchangeLog.Type;
import io.github.arnebdt.cimnemom.nmm.register.ExchangeLog;
import java.io.IOException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** Executes imports and exports, and writes their results to the exchange log. */
@Component
public class Exchanges {

    private static final Logger LOG = LoggerFactory.getLogger(Exchanges.class);

    /** The data that an import or export supplies for the exchange log. */
    public static final class Exchange {
        final List<String> models = new ArrayList<>();
        UUID commit;
        Result result = Result.DONE;
        String detail;
        String receiver;
        /** True if the log already contains the import, because the store saves it in the background. */
        boolean isLogged;

        /** The system or the organization that gets the export, or null. */
        public void setReceiver(String receiver) {
            this.receiver = receiver;
        }
    }

    public interface Action<T> {
        T execute(Exchange exchange) throws IOException;
    }

    private final ExchangeLog log;
    private final Users users;

    public Exchanges(ExchangeLog log, Users users) {
        this.log = log;
        this.users = users;
    }

    public <T> T record(String dataset, Type type, String author, Action<T> action) throws IOException {
        var exchange = new Exchange();
        try {
            return action.execute(exchange);
        } catch (IOException | RuntimeException | Error e) {
            exchange.result = Result.FAILED;
            exchange.detail = users.visible(String.valueOf(e.getMessage()));
            throw e;
        } finally {
            try {
                if (!exchange.isLogged) {
                    log.add(dataset, new ExchangeLog.Entry(0, Instant.now().truncatedTo(ChronoUnit.MILLIS), type,
                            exchange.result, author, exchange.commit, exchange.models, exchange.detail, exchange.receiver));
                }
            } catch (RuntimeException e) {
                // The import is complete at this time. An error message would tell the client the opposite.
                LOG.error("The server cannot write the exchange log of {}", dataset, e);
            }
        }
    }
}
