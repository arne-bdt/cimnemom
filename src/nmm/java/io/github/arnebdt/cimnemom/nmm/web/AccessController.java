package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.nmm.access.DatasetType;
import io.github.arnebdt.cimnemom.nmm.access.DatasetTypes;
import io.github.arnebdt.cimnemom.nmm.access.GrantLog;
import io.github.arnebdt.cimnemom.nmm.access.Grants;
import io.github.arnebdt.cimnemom.nmm.access.InternalProfiles;
import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.OfficialDatasets;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.access.Role;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.settings.SettingsStore;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.study.TypeChoices;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import jakarta.servlet.http.HttpServletRequest;
import java.util.List;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.node.StringNode;

/** The user of the session, and the permissions of all users. */
@RestController
class AccessController {

    /**
     * @param notice            the text that the user must confirm before the work, or null
     * @param content           the type of the data in the dataset, or null without a dataset
     * @param type              master data or a study, or null if nobody selected it
     * @param login             false if the service has no login
     * @param grants            the permissions of this user
     * @param protectedBranches the branches of the dataset that need the right APPROVE
     * @param internalProfiles  the profiles whose data must not leave the system without a decision of a user
     * @param parallelImports   the number of files that the page can send at the same time
     * @param datasetTypes      the types that a user can select for a new dataset
     * @param type              the type of the dataset, or null
     * @param isCopy            true if the dataset is a copy of a different one, also if the copy failed
     * @param isCreator         true if the service remembers this user as the creator of the study
     */
    record Session(boolean login, String user, String name, List<String> roles, Set<Right> rights, List<Grants.Grant> grants,
                   List<String> protectedBranches, List<String> internalProfiles, int parallelImports, String notice, Content content,
                   List<DatasetType> datasetTypes, DatasetType type, boolean isCopy, boolean isCreator) {
    }

    /** A study is an isolated copy. Thus it never contains official data. */
    enum Content { OFFICIAL, TEST, STUDY }

    /** The text for each login. An empty text means that there is no notice. */
    record Notice(String text) {
    }

    private static final String NOTICE = "login-notice";
    private static final int MAX_NOTICE = 5_000;

    private final Users users;
    private final DatasetTypes types;
    private final TypeChoices choices;
    private final GrantLog log;
    private final SettingsStore settings;
    private final OfficialDatasets official;
    private final InternalProfiles internal;
    private final StoreClient store;
    private final int parallelImports;

    AccessController(Users users, GrantLog log, SettingsStore settings, OfficialDatasets official, InternalProfiles internal, StoreClient store,
                     NmmSettings nmm, DatasetTypes types, TypeChoices choices) {
        this.choices = choices;
        this.types = types;
        this.parallelImports = nmm.pageImports();
        this.store = store;
        this.internal = internal;
        this.settings = settings;
        this.official = official;
        this.users = users;
        this.log = log;
    }

    // [impl->dsn~session-interface~4]
    @Needs({})
    @GetMapping("/session")
    Session session(@RequestParam(required = false) String dataset, HttpServletRequest request) {
        var user = users.current();
        if (user.isLocal()) {
            return new Session(false, null, null, List.of(), users.rights(), List.of(), List.of(), internal.names(), parallelImports, null, dataset == null ? null : content(dataset),
                    choices.permitted(), dataset == null ? null : types.selected(dataset).orElse(null), isCopy(dataset), false);
        }
        var isVisible = dataset != null && users.canSee(dataset);
        // Without a dataset, the answer contains the permissions for all datasets.
        var grants = isVisible ? users.grants(dataset) : log.newest().grants();
        return new Session(true, user.name(), user.displayName(), user.roles().stream().map(Role::id).sorted().toList(), users.rights(),
                grants.grants().stream().filter(grant -> grant.appliesTo(user)).toList(), users.protectedBranches(isVisible ? dataset : null),
                internal.names(), parallelImports, openNotice(request), isVisible ? content(dataset) : null,
                choices.permitted(), isVisible ? types.selected(dataset).orElse(null) : null, isVisible && isCopy(dataset), isVisible && types.isRecordedCreator(dataset, user.name()));
    }

    private boolean isCopy(String dataset) {
        return dataset != null && types.isKnownStudy(dataset) && types.isCopy(dataset);
    }

    // [impl->dsn~official-data~2]
    private Content content(String dataset) {
        return official.contains(dataset) ? Content.OFFICIAL : types.isKnownStudy(dataset) ? Content.STUDY : Content.TEST;
    }

    // [impl->dsn~official-data~2]
    @Needs(Right.CONFIGURE)
    @PutMapping("/datasets/{name}/content")
    ResponseEntity<Void> putContent(@PathVariable String name, @RequestBody Content content) {
        if (content == Content.STUDY || types.isKnownStudy(name)) {
            throw new VersionException(Code.INVALID, "Only the service makes studies, and a study cannot contain official data.");
        }
        // An error of the store tells that the dataset does not exist. The dataset can also be unloaded.
        store.branches(name);
        official.set(name, content == Content.OFFICIAL);
        return ResponseEntity.noContent().build();
    }

    // [impl->dsn~login-notice~1]
    @Needs({})
    @GetMapping("/notice")
    Notice notice() {
        var value = settings.defaults().get(NOTICE);
        return new Notice(value == null ? "" : value.value().asString());
    }

    @Needs(Right.CONFIGURE)
    @PutMapping("/notice")
    Notice putNotice(@RequestBody Notice notice) {
        var text = notice.text() == null ? "" : notice.text().strip();
        if (text.length() > MAX_NOTICE) {
            throw new VersionException(Code.INVALID, "The notice can have a maximum of " + MAX_NOTICE + " characters.");
        }
        settings.setDefault(NOTICE, new SettingsStore.Default(StringNode.valueOf(text), false));
        return notice();
    }

    /** The user read this text. If an administrator changed it in the meantime, the user must also read the new one. */
    @Needs(value = {}, action = "notice")
    @PostMapping("/session/notice")
    ResponseEntity<Void> confirm(@RequestBody Notice notice, HttpServletRequest request) {
        var session = request.getSession(false);
        if (session == null) {
            throw new VersionException(Code.INVALID, "Only the session of a browser has a notice.");
        }
        session.setAttribute(NOTICE, notice.text());
        return ResponseEntity.noContent().build();
    }

    private String openNotice(HttpServletRequest request) {
        var session = request.getSession(false);
        var text = notice().text();
        return session == null || text.isEmpty() || text.equals(session.getAttribute(NOTICE)) ? null : text;
    }

    // [impl->dsn~grant-history~2]
    @Needs(Right.GRANT)
    @GetMapping("/permissions")
    ResponseEntity<GrantLog.Version> get() {
        return response(log.newest());
    }

    @Needs(Right.GRANT)
    @GetMapping("/permissions/history")
    List<GrantLog.Version> history(@RequestParam(defaultValue = "100") int limit) {
        if (limit < 1 || limit > 1000) {
            throw new VersionException(Code.INVALID, "The limit must be from 1 to 1000.");
        }
        return log.completeHistory(limit);
    }

    /**
     * Replace all permissions. The header If-Match contains the number of the version that the administrator changed. This request cannot approve
     * a workflow, thus the service ignores such a member.
     */
    @Needs(value = Right.GRANT, action = "permission-change")
    @PutMapping("/permissions")
    ResponseEntity<GrantLog.Version> put(@RequestBody Grants grants, HttpServletRequest request) {
        var match = request.getHeader(HttpHeaders.IF_MATCH);
        if (match == null || !match.strip().matches("\"\\d{1,18}\"")) {
            throw new VersionException(Code.INVALID, "The header If-Match must contain the version of the permissions, for example \"3\".");
        }
        var user = users.current();
        var version = log.add(Long.parseLong(match.strip().replace("\"", "")), user.isLocal() ? "anonymous" : user.name(), grants.withApprovals(log.newest().grants()));
        return response(version);
    }

    private static ResponseEntity<GrantLog.Version> response(GrantLog.Version version) {
        return ResponseEntity.ok().eTag("\"" + version.number() + "\"").body(version);
    }
}
