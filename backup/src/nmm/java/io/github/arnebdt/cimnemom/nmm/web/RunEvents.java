package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.workflow.RunLog;
import io.github.arnebdt.cimnemom.nmm.workflow.Workflows;
import jakarta.annotation.PostConstruct;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Tells clients each new status of all runs and their steps. The database has the events, thus each server sends the events of all servers. */
// [impl->dsn~workflow-events~1]
@RestController
class RunEvents {

    private record Start(long position) {
    }

    private final Workflows workflows;
    private final EventClients clients;
    private final NmmSettings settings;
    private final Set<Subscription> all = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean isExamining = new AtomicBoolean();
    private final ScheduledExecutorService clock = Executors.newSingleThreadScheduledExecutor(Thread.ofPlatform().name("run-events").daemon().factory());
    private final ExecutorService workers = Executors.newVirtualThreadPerTaskExecutor();

    RunEvents(Workflows workflows, EventClients clients, NmmSettings settings) {
        this.workflows = workflows;
        this.clients = clients;
        this.settings = settings;
    }

    @PostConstruct
    void start() {
        long interval = settings.eventInterval().toMillis();
        clock.scheduleWithFixedDelay(() -> workers.execute(this::examine), interval, interval, TimeUnit.MILLISECONDS);
    }

    @EventListener(ContextClosedEvent.class)
    void stop() {
        clock.shutdownNow();
    }

    /**
     * Subscribe to the runs of all datasets that the user can see.
     *
     * @param since the position of the last event that the client knows, or null for only new events
     * @param last  the same, from a browser after an interruption
     */
    @Needs(Right.READ)
    @GetMapping(path = "/runs/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter subscribe(@RequestParam(required = false) Long since, @RequestHeader(name = "Last-Event-ID", required = false) Long last, HttpServletRequest http) throws IOException {
        clients.requirePlace();
        long newest = workflows.arrangeEvents();
        var known = last != null ? last : since;
        // After the restore of a backup, a client can know a position that does not exist yet. It must get the next events too.
        var subscription = new Subscription(clients.of(http), known == null ? newest : Math.min(known, newest));
        subscription.client.send(SseEmitter.event().id(String.valueOf(subscription.position)).name("start").data(new Start(subscription.position), MediaType.APPLICATION_JSON));
        all.add(subscription);
        return subscription.client.open(() -> all.remove(subscription));
    }

    /** Without a client, this does nothing. */
    private void examine() {
        if (all.isEmpty() || !isExamining.compareAndSet(false, true)) {
            return;
        }
        try {
            long newest = workflows.arrangeEvents();
            var parts = new SharedParts<>(workflows::events);
            for (var subscription : all) {
                if (subscription.client.isOver()) {
                    // A browser connects again. It then needs a valid login.
                    all.remove(subscription);
                    subscription.client.complete();
                } else if (subscription.position < newest || subscription.client.isSilent()) {
                    subscription.update(newest, parts);
                }
            }
        } catch (RuntimeException e) {
            // The database possibly starts again. The next examination finds the same events.
            LoggerFactory.getLogger(RunEvents.class).warn("The service cannot read the events of the workflows: {}", e.getMessage());
        } finally {
            isExamining.set(false);
        }
    }

    private final class Subscription {
        private final EventClients.Client client;
        /** True while a thread sends messages. A slow client does not stop the others. */
        private final AtomicBoolean isBusy = new AtomicBoolean();
        private volatile long position;

        private Subscription(EventClients.Client client, long position) {
            this.client = client;
            this.position = position;
        }

        private void update(long newest, SharedParts<RunLog.Events> parts) {
            if (!isBusy.compareAndSet(false, true)) {
                return;
            }
            var next = position < newest ? parts.from(position) : null;
            workers.execute(() -> {
                try {
                    showConnection();
                    while (position < newest && !client.isOver()) {
                        var part = next.read(position);
                        if (part.events().isEmpty()) {
                            // Somebody deleted the runs of the last events.
                            position = newest;
                            break;
                        }
                        for (var event : visible(part)) {
                            client.send(SseEmitter.event().id(String.valueOf(event.position())).name("status").data(event, MediaType.APPLICATION_JSON));
                        }
                        position = part.events().getLast().position();
                        showConnection();
                    }
                } catch (IOException | IllegalStateException e) {
                    // The client is not there.
                    all.remove(this);
                    client.forget();
                } catch (Exception e) {
                    LoggerFactory.getLogger(RunEvents.class).warn("The service cannot send the events of the workflows: {}", e.getMessage());
                } finally {
                    isBusy.set(false);
                }
            });
        }

        /** The user possibly cannot see the runs of the new events. The client and a proxy must get a sign also then. */
        private void showConnection() throws IOException {
            if (client.isSilent()) {
                client.send(SseEmitter.event().comment(""));
            }
        }

        /** The permissions can change during a subscription. Thus the newest ones apply to each event. */
        private List<RunLog.Event> visible(RunLog.Events part) throws Exception {
            return Users.callAs(client.user(), () -> workflows.visible(part));
        }
    }
}
