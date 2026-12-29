package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.saving.SavingImports;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.time.Duration;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Tells if the database contains a commit. */
// [impl->dsn~saving-state~1]
@RestController
class SavingController {

    private static final int MAX_WAIT = 60;

    private final SavingImports imports;
    private final Users users;

    SavingController(SavingImports imports, Users users) {
        this.imports = imports;
        this.users = users;
    }

    /** @param wait the number of seconds to wait for the end of the save */
    @Needs(Right.READ)
    @GetMapping("/{dataset}/version/commits/{id}/saving")
    StoreClient.Saving saving(@PathVariable String dataset, @PathVariable UUID id, @RequestParam(defaultValue = "0") int wait) {
        if (wait < 0 || wait > MAX_WAIT) {
            throw new VersionException(Code.INVALID, "The parameter wait must be from 0 to " + MAX_WAIT + ".");
        }
        return imports.state(dataset, id, users.current().name(), Duration.ofSeconds(wait));
    }
}
