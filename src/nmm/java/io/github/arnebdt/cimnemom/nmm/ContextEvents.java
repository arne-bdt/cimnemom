package io.github.arnebdt.cimnemom.nmm;

import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.web.Access;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Tells clients which graphs of their context changed. */
// [impl->dsn~context-events~1]
@RestController
class ContextEvents {

    private static final int MOST = 1000;
    /** A message without content. It shows that the connection operates, also to a proxy between. */
    private static final Duration HEARTBEAT = Duration.ofSeconds(15);
    private static final Duration LONGEST = Duration.ofHours(1);

    /**
     * @param commit the commit that the client now knows
     * @param graphs the names in the context whose content is different
     */
    record Message(UUID commit, Collection<String> graphs) {
    }

    private record End(String reason) {
    }

    /** Many clients can have the same context. The service then finds its data one time for each commit. */
    private record Key(UUID commit, ContextRequest request, Access access) {
    }

    private final Contexts contexts;
    private final Users users;
    private final StoreClient store;
    private final NmmSettings settings;
    private final Set<Subscription> all = ConcurrentHashMap.newKeySet();
    /** The datasets that the service examines at this time. */
    private final Set<String> inProgress = ConcurrentHashMap.newKeySet();
    private final ScheduledExecutorService clock = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().name("context-events").daemon().factory());
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();

    ContextEvents(Contexts contexts, Users users, StoreClient store, NmmSettings settings) {
        this.contexts = contexts;
        this.users = users;
        this.store = store;
        this.settings = settings;
    }

    @PostConstruct
    void start() {
        long interval = settings.eventInterval().toMillis();
        clock.scheduleWithFixedDelay(this::examine, interval, interval, TimeUnit.MILLISECONDS);
    }

    /** Without this, the end of the service would wait for the clients. */
    @EventListener(ContextClosedEvent.class)
    void stop() {
        clock.shutdownNow();
        all.forEach(subscription -> subscription.emitter.complete());
    }

    /**
     * Subscribe to a context.
     *
     * @param since the commit of the data that the client has, or null for the newest commit
     * @param last  the last message that a browser got before the connection stopped
     */
    @Needs(Right.READ)
    @GetMapping(path = "/{dataset}/context/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter subscribe(@PathVariable String dataset, @RequestParam(required = false) UUID since,
                         @RequestHeader(name = "Last-Event-ID", required = false) UUID last, HttpServletRequest http) throws IOException {
        var request = ContextRequest.of(ContextRequest.parameters(http.getQueryString()));
        if (request.selector().branch() == null || request.selector().asOf() != null || !request.models().isEmpty()) {
            throw new VersionException(Code.INVALID, "This context cannot change. Select a branch, without the parameters commit, tag, asOf and model.");
        }
        if (all.size() >= MOST) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Too many clients subscribed to a context.");
        }
        var access = users.forReading(dataset);
        var commit = store.head(dataset, request.selector().branch());
        var content = content(contexts.resolve(dataset, request, commit, access));
        var known = last != null ? last : since;
        var changed = known == null || known.equals(commit) ? Set.<String>of() : difference(contentOrNull(dataset, request, known, access), content);

        var subscription = new Subscription(dataset, request, users.current(), http.getSession(false), users.end(), commit, content);
        subscription.send(commit, changed.isEmpty() ? "start" : "change", changed);
        all.add(subscription);
        return subscription.emitter;
    }

    /** For each name in the context, the stored data that it shows. The client can already read all these names. */
    private static Map<String, Set<Object>> content(Context context) {
        var content = new TreeMap<String, Set<Object>>();
        for (var item : context.chosen()) {
            var part = item.data().part();
            content.computeIfAbsent(part.modelInContext().getURI(), name -> new HashSet<>()).add(new WorkingData.Link(part.model(), item.data().revision()));
            if (item.model() != null) {
                content.computeIfAbsent(part.headerInContext().getURI(), name -> new HashSet<>()).add(item.model().model());
            }
        }
        return content;
    }

    /** The content at an earlier commit. The result is null if nobody knows this commit any more. */
    private Map<String, Set<Object>> contentOrNull(String dataset, ContextRequest request, UUID commit, Access access) {
        try {
            return content(contexts.resolve(dataset, request, commit, access));
        } catch (VersionException | StoreClient.StoreException e) {
            return null;
        }
    }

    /** @param before the earlier content. If it is null, all names are possibly different. */
    private static Set<String> difference(Map<String, Set<Object>> before, Map<String, Set<Object>> after) {
        var names = new TreeSet<>(after.keySet());
        if (before != null) {
            names.addAll(before.keySet());
            names.removeIf(name -> Objects.equals(before.get(name), after.get(name)));
        }
        return names;
    }

    /** Compare the branches of the subscriptions with their newest commits. */
    private void examine() {
        all.stream().map(subscription -> subscription.dataset).distinct().filter(inProgress::add).forEach(dataset -> workers.execute(() -> {
            try {
                examine(dataset);
            } catch (RuntimeException e) {
                // The store possibly starts again. The next examination finds the same changes.
                LoggerFactory.getLogger(ContextEvents.class).warn("The service cannot examine the branches of the dataset {}: {}", dataset, e.getMessage());
            } finally {
                inProgress.remove(dataset);
            }
        }));
    }

    private void examine(String dataset) {
        Map<String, StoreClient.Ref> branches;
        try {
            branches = store.branches(dataset);
        } catch (StoreClient.StoreException e) {
            if (e.status() != HttpStatus.NOT_FOUND.value()) {
                throw e;
            }
            branches = Map.of();
        }
        var contents = new ConcurrentHashMap<Key, Map<String, Set<Object>>>();
        for (var subscription : all) {
            if (!subscription.dataset.equals(dataset)) {
                continue;
            }
            var branch = branches.get(subscription.request.selector().branch());
            if (subscription.isOver()) {
                // The browser connects again. It then needs a valid login.
                subscription.emitter.complete();
            } else if (branch == null || Boolean.FALSE.equals(branch.loaded())) {
                subscription.end("The branch is not available.");
            } else if (!branch.commit().equals(subscription.commit) || subscription.isSilent()) {
                subscription.update(branch.commit(), contents);
            }
        }
    }

    /** One client that waits for messages. */
    private final class Subscription {
        private final String dataset;
        private final ContextRequest request;
        private final User user;
        private final HttpSession session;
        private final Instant end;
        private final SseEmitter emitter = new SseEmitter(0L);
        /** True while a thread sends a message. A slow client gets one message for more than one change. */
        private final AtomicBoolean isBusy = new AtomicBoolean();
        private volatile UUID commit;
        private volatile Map<String, Set<Object>> content;
        private volatile Instant lastMessage = Instant.now();

        Subscription(String dataset, ContextRequest request, User user, HttpSession session, Instant tokenEnd, UUID commit, Map<String, Set<Object>> content) {
            this.dataset = dataset;
            this.request = request;
            this.user = user;
            this.session = session;
            // A new connection reads the roles of the user again. It is also a use of the session. Thus a session without
            // other requests must end before this time.
            var longest = session == null || session.getMaxInactiveInterval() <= 0 ? LONGEST
                    : Collections.max(List.of(LONGEST, Duration.ofSeconds(session.getMaxInactiveInterval()).multipliedBy(2)));
            var last = Instant.now().plus(longest);
            this.end = tokenEnd != null && tokenEnd.isBefore(last) ? tokenEnd : last;
            this.commit = commit;
            this.content = content;
            emitter.onCompletion(() -> all.remove(this));
            emitter.onError(e -> all.remove(this));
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

        boolean isSilent() {
            return lastMessage.plus(HEARTBEAT).isBefore(Instant.now());
        }

        void update(UUID newest, Map<Key, Map<String, Set<Object>>> contents) {
            if (!isBusy.compareAndSet(false, true)) {
                return;
            }
            workers.execute(() -> {
                try {
                    if (newest.equals(commit)) {
                        send(SseEmitter.event().comment(""));
                        return;
                    }
                    var access = users.forReading(user, dataset);
                    var now = contents.computeIfAbsent(new Key(newest, request, access), key -> {
                        try {
                            return content(contexts.resolve(dataset, request, newest, access));
                        } catch (VersionException e) {
                            // For example, the context has no data any more. Later data makes it complete again.
                            return Map.of();
                        }
                    });
                    var changed = difference(content, now);
                    if (!changed.isEmpty()) {
                        send(newest, "change", changed);
                    }
                    content = now;
                    commit = newest;
                } catch (IOException | IllegalStateException e) {
                    // The client is not there.
                    all.remove(this);
                } catch (RuntimeException e) {
                    LoggerFactory.getLogger(ContextEvents.class).warn("The service cannot examine a context of the dataset {}: {}", dataset, e.getMessage());
                } finally {
                    isBusy.set(false);
                }
            });
        }

        void send(UUID id, String name, Collection<String> graphs) throws IOException {
            send(SseEmitter.event().id(id.toString()).name(name).data(new Message(id, graphs), MediaType.APPLICATION_JSON));
        }

        private void send(SseEmitter.SseEventBuilder event) throws IOException {
            lastMessage = Instant.now();
            emitter.send(event);
        }

        /** The client must not connect again. */
        void end(String reason) {
            workers.execute(() -> {
                try {
                    send(SseEmitter.event().name("end").data(new End(reason), MediaType.APPLICATION_JSON));
                    emitter.complete();
                } catch (IOException | IllegalStateException e) {
                    all.remove(this);
                }
            });
            all.remove(this);
        }
    }

    /** The number of clients that wait for messages. */
    int size() {
        return all.size();
    }
}
