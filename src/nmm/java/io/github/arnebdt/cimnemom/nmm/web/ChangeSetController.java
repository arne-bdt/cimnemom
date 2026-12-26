package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.change.ChangeSet;
import io.github.arnebdt.cimnemom.nmm.change.ChangeSets.NewChangeSet;
import io.github.arnebdt.cimnemom.nmm.change.ChangeSets.Step;
import io.github.arnebdt.cimnemom.nmm.change.ChangeSets;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.store.Version;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.json.JsonMapper;

/** The change sets of a dataset and their reviews. */
// [impl->dsn~change-sets~1]
@RestController
@RequestMapping("/{dataset}/change-sets")
class ChangeSetController {

    private static final int MAX_SETS = 1000;

    private final ChangeSets sets;
    private final Users users;
    private final JsonMapper json;

    ChangeSetController(ChangeSets sets, Users users, JsonMapper json) {
        this.sets = sets;
        this.users = users;
        this.json = json;
    }

    @Needs(Right.READ)
    @GetMapping
    List<ChangeSet> list(@PathVariable String dataset, @RequestParam(required = false) String branch, @RequestParam(required = false) ChangeSet.Status status,
                         @RequestParam(defaultValue = "100") int limit) {
        if (limit < 1 || limit > MAX_SETS) {
            throw new VersionException(Code.INVALID, "The limit must be from 1 to " + MAX_SETS + ".");
        }
        return sets.list(dataset, branch, status, limit);
    }

    @Needs(Right.READ)
    @GetMapping("/{id}")
    ChangeSet get(@PathVariable String dataset, @PathVariable UUID id) {
        return sets.get(dataset, id);
    }

    @Needs(Right.EDIT)
    @PostMapping
    ResponseEntity<ChangeSet> create(@PathVariable String dataset, @RequestBody NewChangeSet request, HttpServletRequest http) {
        var set = sets.create(dataset, request, Version.of(http).info().author());
        return ResponseEntity.created(URI.create(StoreClient.path(dataset, "/change-sets/" + set.id()))).body(set);
    }

    @Needs(value = Right.EDIT, action = "review")
    @PostMapping("/{id}")
    ChangeSet change(@PathVariable String dataset, @PathVariable UUID id, @RequestBody Step step, HttpServletRequest http) {
        var headers = Requests.headers(http);
        // The member commit has this function here.
        headers.remove(HttpHeaders.IF_MATCH);
        StoreClient.limit(headers, users.forReading(dataset));
        return sets.change(dataset, id, step, headers);
    }
}
