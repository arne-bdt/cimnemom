package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.nmm.access.User;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.config.EventLimits;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** The clients that wait for messages. All types of subscriptions have a common limit, because each client keeps a connection open. */
// [impl->dsn~context-events~3]
// [impl->dsn~workflow-events~1]
@Component
class EventClients {

    private final Users users;
    private final EventLimits limits;
    private final Set<Client> all = ConcurrentHashMap.newKeySet();

    EventClients(Users users, NmmSettings settings) {
        this.users = users;
        this.limits = settings.events();
    }

    void requirePlace() {
        if (all.size() >= limits.maxClients()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Too many clients wait for messages about changes. An administrator can increase the setting nmm.events.max-clients.");
        }
    }

    /** The client of this request. It counts after its first message. */
    Client of(HttpServletRequest http) {
        return new Client(users.current(), http.getSession(false), users.end());
    }

    /** Without this, the end of the service would wait for the clients. */
    @EventListener(ContextClosedEvent.class)
    void stop() {
        all.forEach(Client::complete);
    }

    /** One client that waits for messages. Its connection ends together with the token or the session of the user. */
    final class Client {
        private final User user;
        private final HttpSession session;
        private final Instant end;
        private final SseEmitter emitter = new SseEmitter(0L);
        private final AtomicBoolean isComplete = new AtomicBoolean();
        private volatile Instant lastMessage = Instant.now();

        private Client(User user, HttpSession session, Instant tokenEnd) {
            this.user = user;
            this.session = session;
            // A new connection reads the roles of the user again. It is also a use of the session. Thus a session without
            // other requests must end before this time.
            var longest = session == null || session.getMaxInactiveInterval() <= 0 ? limits.longest()
                    : Collections.max(List.of(limits.longest(), Duration.ofSeconds(session.getMaxInactiveInterval()).multipliedBy(2)));
            var last = Instant.now().plus(longest);
            this.end = tokenEnd != null && tokenEnd.isBefore(last) ? tokenEnd : last;
        }

        User user() {
            return user;
        }

        /**
         * The client got its first message, and now it waits for the others.
         *
         * @param onEnd occurs after the end of the connection
         */
        SseEmitter open(Runnable onEnd) {
            Runnable end = () -> {
                all.remove(this);
                onEnd.run();
            };
            emitter.onCompletion(end);
            emitter.onError(e -> end.run());
            all.add(this);
            return emitter;
        }

        /** Test if the token or the session of the user ended. */
        boolean isOver() {
            if (session != null) {
                try {
                    session.getCreationTime();
                } catch (IllegalStateException e) {
                    return true;
                }
            }
            return !Instant.now().isBefore(end);
        }

        /** A message without content shows that the connection operates, also to a proxy between. */
        boolean isSilent() {
            return lastMessage.plus(limits.heartbeat()).isBefore(Instant.now());
        }

        void send(SseEmitter.SseEventBuilder event) throws IOException {
            lastMessage = Instant.now();
            emitter.send(event);
        }

        /**
         * End the connection. A client that does not read can stop its last message for a long time, and the end waits for this message.
         * Thus a separate thread does it, and the caller never waits.
         */
        void complete() {
            if (isComplete.compareAndSet(false, true)) {
                Thread.startVirtualThread(emitter::complete);
            }
        }

        /** The client is not there. */
        void forget() {
            all.remove(this);
        }
    }
}
