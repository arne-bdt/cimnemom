package io.github.arnebdt.cimnemom.core.server;

import io.github.arnebdt.cimnemom.core.api.GridRef;
import io.github.arnebdt.cimnemom.core.exchange.Importer;
import io.github.arnebdt.cimnemom.core.grid.CallerGrids;
import io.github.arnebdt.cimnemom.core.grid.GridSystem;
import io.github.arnebdt.cimnemom.core.grid.Jobs;
import io.github.arnebdt.cimnemom.core.grid.Problem;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/** Files, background work and events. */
@RestController
class JobController {

    record FileAnswer(UUID id) {
    }

    record ImportForm(GridRef grid, DraftController.StudyForm study, List<UUID> files, boolean save, String text) {
    }

    /** @param key the same key never starts the same work two times. It can be null */
    record Start(String kind, String key, ImportForm input) {
    }

    private static final System.Logger LOG = System.getLogger(JobController.class.getName());
    private final GridSystem system;
    private final Importer importer;

    JobController(GridSystem system, Importer importer) {
        this.system = system;
        this.importer = importer;
    }

    @PostMapping("/api/files")
    FileAnswer put(CallerGrids grids, @RequestParam String name, InputStream content) {
        return new FileAnswer(system.files(grids.who()).put(name, content));
    }

    @PostMapping("/api/jobs")
    Jobs.Status start(CallerGrids grids, @RequestBody Start start) {
        if (!"import".equals(start.kind())) {
            throw new Problem("wrong-request", Map.of("field", "kind"));
        }
        Form.require("input", start.input());
        var input = start.input();
        Form.require("files", input.files());
        if (input.grid() == null == (input.study() == null)) {
            throw new Problem("wrong-request", Map.of("field", "grid"));
        }
        if (input.save()) {
            Form.require("text", input.text());
        }
        var request = new Importer.Request(input.grid(), input.study() == null ? null : input.study().study(), input.files(), input.save(), input.text());
        return system.jobs().start(grids.who(), start.kind(), start.key(), work -> importer.run(grids.who(), request, work));
    }

    @GetMapping("/api/jobs/{id}")
    Jobs.Status status(CallerGrids grids, @PathVariable UUID id) {
        return system.jobs().status(grids.who(), id);
    }

    @DeleteMapping("/api/jobs/{id}")
    void stop(CallerGrids grids, @PathVariable UUID id) {
        system.jobs().stop(grids.who(), id);
    }

    @GetMapping(path = "/api/events", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    SseEmitter events(CallerGrids grids) {
        var client = new SseEmitter(0L);
        // A slow client must not stop the save of an other person, so each client has an own thread.
        // After the end of the connection, it discards the events, because a save must not fail then.
        var thread = new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), Thread.ofVirtual().factory(), new ThreadPoolExecutor.DiscardPolicy());
        var end = system.events().listen(grids.who(), event -> thread.execute(() -> send(client, event instanceof Jobs.Status ? "job" : "saved", event)));
        client.onCompletion(() -> {
            end.run();
            thread.shutdown();
        });
        // The browser then knows that it is connected.
        thread.execute(() -> send(client, "ready", Map.of()));
        return client;
    }

    private static void send(SseEmitter client, String name, Object data) {
        try {
            client.send(SseEmitter.event().name(name).data(data, MediaType.APPLICATION_JSON));
        } catch (IOException | IllegalStateException e) {
            // The client is not there. Spring calls "onCompletion".
            LOG.log(System.Logger.Level.DEBUG, "An event did not arrive", e);
        }
    }
}
