package io.github.arnebdt.cimnemom.core.server;

import io.github.arnebdt.cimnemom.core.grid.Checks;
import io.github.arnebdt.cimnemom.core.grid.GridSystem;
import io.github.arnebdt.cimnemom.core.grid.ProfileSetting;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** The decisions of the administrator, and the installed components. */
@RestController
class AdminController {

    private final GridSystem system;
    private final Components components;

    AdminController(GridSystem system, Components components) {
        this.system = system;
        this.components = components;
    }

    @GetMapping("/api/admin/profiles")
    List<ProfileSetting> profiles() {
        return system.profiles();
    }

    @PutMapping("/api/admin/profiles")
    void setProfiles(@RequestBody List<ProfileSetting> profiles) {
        var names = new HashSet<String>();
        for (var profile : profiles) {
            Form.require("applies", profile.applies());
            Form.require("profile", names.add(profile.profile()) ? profile.profile() : null);
        }
        system.setProfiles(profiles);
    }

    @GetMapping("/api/admin/checks")
    List<Checks.Line> checks() {
        return system.checks().lines();
    }

    @PutMapping("/api/admin/checks")
    void requireChecks(@RequestBody Set<String> names) {
        system.checks().require(names);
    }

    @GetMapping("/api/components")
    List<Components.Line> components() {
        return components.lines();
    }
}
