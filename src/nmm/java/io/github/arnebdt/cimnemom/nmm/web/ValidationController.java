package io.github.arnebdt.cimnemom.nmm.web;

import de.soptim.opencgmes.cimxml.prof.ProfProfile;
import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.cache.ProfileCache;
import io.github.arnebdt.cimnemom.nmm.change.ModelChanges.Result;
import io.github.arnebdt.cimnemom.nmm.change.ModelChanges;
import io.github.arnebdt.cimnemom.nmm.config.NmmSettings;
import io.github.arnebdt.cimnemom.nmm.context.ContextRequest;
import io.github.arnebdt.cimnemom.nmm.context.Contexts;
import io.github.arnebdt.cimnemom.nmm.model.ProfileCatalog;
import io.github.arnebdt.cimnemom.nmm.model.ProfileDescription;
import io.github.arnebdt.cimnemom.nmm.model.RuleSets;
import io.github.arnebdt.cimnemom.nmm.saving.SavingImports;
import io.github.arnebdt.cimnemom.nmm.store.CommitOptions;
import io.github.arnebdt.cimnemom.nmm.store.RemoteState;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.store.Version;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationLog.Report;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationLog;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationScopes;
import io.github.arnebdt.cimnemom.nmm.validation.Validations;
import io.github.arnebdt.cimnemom.text.RdfTexts;
import io.github.arnebdt.cimnemom.text.RequestTexts;
import io.github.arnebdt.cimnemom.version.Changes;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.Access;
import jakarta.servlet.http.HttpServletRequest;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.TreeMap;
import java.util.UUID;
import java.util.stream.Collectors;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RiotException;
import org.apache.jena.riot.system.StreamRDFLib;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The descriptions of the profiles, the rule sets and the validations of a dataset. */
@RestController
class ValidationController {

    private static final int MAX_REPORTS = 1000;

    /** All facts about the profiles and the shapes of one version. */
    record Overview(List<ProfileCatalog.Profile> profiles, Collection<ProfileCatalog.ShapesSet> shapes) {
    }

    private final Users users;
    private final Contexts contexts;
    private final StoreClient store;
    private final SavingImports imports;
    private final ModelChanges changes;
    private final ProfileCache profiles;
    private final Validations validations;
    private final ValidationLog log;
    private final ImportBodies bodies;

    ValidationController(StoreClient store, ModelChanges changes, ProfileCache profiles, Validations validations, ValidationLog log, Users users,
                         Contexts contexts, SavingImports imports, ImportBodies bodies) {
        this.imports = imports;
        this.users = users;
        this.contexts = contexts;
        this.store = store;
        this.changes = changes;
        this.profiles = profiles;
        this.validations = validations;
        this.log = log;
        this.bodies = bodies;
    }

    private RemoteState state(String dataset, HttpServletRequest request) {
        return new RemoteState(store, dataset, store.resolve(dataset, Version.of(request).selector()));
    }

    // Profiles
    // [impl->dsn~profile-interface~1]

    @Needs(Right.READ)
    @GetMapping("/{dataset}/profiles")
    ResponseEntity<Overview> profiles(@PathVariable String dataset, HttpServletRequest request) {
        var state = state(dataset, request);
        var catalog = profiles.of(state);
        return ResponseEntity.ok().eTag("\"" + state.commit() + "\"").body(new Overview(catalog.profiles(), catalog.sets()));
    }

    /** One description as RDF/XML. If there is none, or with the parameter "generate", the service makes a new one. */
    @Needs(Right.READ)
    @GetMapping("/{dataset}/profiles/{name}")
    ResponseEntity<byte[]> profile(@PathVariable String dataset, @PathVariable String name, @RequestParam(defaultValue = "false") boolean generate,
                                   HttpServletRequest request) {
        var state = state(dataset, request);
        var out = new ByteArrayOutputStream();
        profiles.of(state).description(name, generate).write(out);
        return ResponseEntity.ok().eTag("\"" + state.commit() + "\"").contentType(MediaType.parseMediaType("application/rdf+xml")).body(out.toByteArray());
    }

    /** Add one description or an archive with descriptions. A new description replaces the description with the same short name. */
    @Needs(Right.CONFIGURE)
    @PostMapping(path = "/{dataset}/profiles", consumes = {"application/rdf+xml", "application/xml", "text/xml", "text/turtle", Archives.ZIP})
    ResponseEntity<Commit> add(@PathVariable String dataset, HttpServletRequest request) throws IOException {
        var version = Version.of(request);
        var found = new TreeMap<String, ProfProfile>();
        var type = MediaType.parseMediaType(request.getContentType());
        var in = bodies.small(request);
        try (var texts = new RequestTexts("The descriptions of profiles for " + dataset)) {
            if (Archives.isArchive(request.getContentType())) {
                Archives.read(in, bodies.smallArchive(), (name, content) -> {
                    if (name.endsWith(".rdf") || name.endsWith(".ttl")) {
                        read(content, name.endsWith(".ttl") ? Lang.TURTLE : Lang.RDFXML, name, texts, found);
                    }
                });
            } else {
                read(in, type.getSubtype().equals("turtle") ? Lang.TURTLE : Lang.RDFXML, "the request", texts, found);
            }
        }
        if (found.isEmpty()) {
            throw new VersionException(Code.INVALID, "The request contains no description of a profile (prof:Profile).");
        }
        return commit(dataset, version, "Load the descriptions of the profiles", state -> {
            var result = new Changes();
            found.forEach((name, item) -> result.graphs().putAll(Changes.replace(state, NodeFactory.createURI(ProfileDescription.START + name), item.graph()).graphs()));
            return result;
        });
    }

    private static void read(InputStream in, Lang lang, String name, RequestTexts texts, TreeMap<String, ProfProfile> found) {
        var graph = GraphMemFactory.createDefaultGraph();
        try {
            RdfTexts.read(in, texts, name, StreamRDFLib.graph(graph), lang, "urn:cimnemom:profile/");
        } catch (RiotException e) {
            throw new VersionException(Code.INVALID, "This file is not correct: " + name + ": " + e.getMessage());
        }
        for (var item : ProfileDescription.read(graph)) {
            if (found.put(item.token(), item) != null) {
                throw new VersionException(Code.INVALID, "Two files describe the profile " + item.token() + ".");
            }
        }
    }

    private interface Edit {
        Changes of(RemoteState state);
    }

    private ResponseEntity<Commit> commit(String dataset, Version version, String message, Edit edit) {
        return Requests.response(dataset, ModelChanges.repeat(dataset, version.branch(), version.expected() != null, () -> {
            var state = version.start(store, dataset);
            var result = edit.of(state);
            return result.isEmpty() ? new Result(state.commit(), null) : changes.commit(dataset, version.branch(), state.commit(), version.info(message), result, CommitOptions.NONE);
        }));
    }

    // Rule sets

    @Needs(Right.READ)
    @GetMapping("/{dataset}/rule-sets")
    ResponseEntity<RuleSets> rules(@PathVariable String dataset, HttpServletRequest request) {
        var commit = store.resolve(dataset, Version.of(request).selector());
        return ResponseEntity.ok().eTag("\"" + commit + "\"").body(validations.rules(dataset, commit));
    }

    /** Replace all rule sets. */
    // [impl->dsn~rule-sets~3]
    // [impl->dsn~rules-right~2]
    @Needs(Right.RULES)
    @PutMapping("/{dataset}/rule-sets")
    ResponseEntity<Commit> rules(@PathVariable String dataset, @RequestBody RuleSets rules, HttpServletRequest request) {
        var version = Version.of(request).checkSaved();
        var time = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        return commit(dataset, version, "Set the rule sets", state -> {
            var old = present(state);
            // Somebody can delete a set of shapes that a rule set names. Then the other rule sets must not stop the change.
            var known = old.rules().stream().flatMap(rule -> rule.shapes().stream()).collect(Collectors.toSet());
            for (var rule : rules.rules()) {
                for (var name : rule.shapes()) {
                    if (!known.contains(name) && !state.contains(NodeFactory.createURI(ProfileCatalog.SHAPES + name))) {
                        throw new VersionException(Code.INVALID, "The rule set " + rule.name() + " names the set of shapes " + name + ", but the dataset does not contain it.");
                    }
                }
            }
            var signed = rules.signed(old, version.info().author(), time);
            return Changes.replace(state, RuleSets.GRAPH, signed.graph());
        });
    }

    /** The rule sets that the request replaces. If their graph has an error, the request repairs it, and all entries are new. */
    private static RuleSets present(RemoteState state) {
        try {
            return RuleSets.of(state.graph(RuleSets.GRAPH));
        } catch (VersionException e) {
            return new RuleSets(List.of());
        }
    }

    // Validations
    // [impl->dsn~validation-interface~2]

    /** Start a validation in the background. The parameters select the context. */
    @Needs(Right.READ)
    @PostMapping("/{dataset}/validations")
    ResponseEntity<Report> start(@PathVariable String dataset, @RequestParam String rules, HttpServletRequest request) {
        var version = Version.of(request);
        var context = ContextRequest.of(ContextRequest.parameters(request.getQueryString()));
        if (context.start() != null || context.version() != null || !context.models().isEmpty()) {
            throw new VersionException(Code.INVALID, "A validation supports only the parameters mas and scenarioTime.");
        }
        var commit = store.resolve(dataset, version.selector());
        imports.requireSaved(commit);
        // The background knows no user. Thus examine here if the user can read data of this context.
        // If the data has only one time, the report tells it.
        var time = contexts.resolve(dataset, context).scenarioTime();
        var report = validations.start(dataset, commit, version.selector().branch(), new ValidationScopes.Scope(context.authorities(), time),
                validations.rules(dataset, commit).get(rules), version.info().author());
        return ResponseEntity.accepted().location(URI.create(StoreClient.path(dataset, "/validations/" + report.id()))).body(report);
    }

    /** The validations from new to old. */
    @Needs(Right.READ)
    @GetMapping("/{dataset}/validations")
    List<Report> list(@PathVariable String dataset, @RequestParam(required = false) UUID commit, @RequestParam(defaultValue = "100") int limit) {
        if (limit < 1 || limit > MAX_REPORTS) {
            throw new VersionException(Code.INVALID, "The limit must be from 1 to " + MAX_REPORTS + ".");
        }
        store.head(dataset, io.github.arnebdt.cimnemom.version.Selector.MAIN);
        var access = users.forReading(dataset);
        return log.list(dataset, commit, limit).stream().map(report -> validations.current(dataset, report)).filter(report -> isVisible(dataset, access, report)).map(report -> withoutSecrets(dataset, report).withoutRules()).toList();
    }

    private boolean isVisible(String dataset, Access access, Report report) {
        return users.canReadReport(dataset, access, report.data(), report.author());
    }

    /** The validation knows all data. Thus its message can name authorities and times that the user does not know. */
    private Report withoutSecrets(String dataset, Report report) {
        if (users.canReadAll(dataset)) {
            return report;
        }
        var message = report.message() == null ? null : "There is a message. It can contain data that you do not have the permission for.";
        // A new branch starts validations for all authorities, thus also the author must not see their names.
        return report.data() == null || report.data().isEmpty() ? report.withoutScope(message) : report.with(report.status(), message, report.finished());
    }

    /** @param rules the name of a rule set that applies to the stored results, or null */
    private Report find(String dataset, UUID id, String rules, HttpServletRequest request) {
        var report = log.get(dataset, id).map(found -> validations.current(dataset, found)).orElseThrow(() -> new VersionException(Code.NOT_FOUND, "There is no validation " + id + "."));
        if (!isVisible(dataset, users.forReading(dataset), report)) {
            throw new VersionException(Code.FORBIDDEN, "The report contains data that you do not have the permission for.");
        }
        var complete = validations.complete(dataset, report);
        if (rules != null) {
            var commit = store.resolve(dataset, Version.of(request).selector());
            complete = validations.judge(dataset, complete, validations.rules(dataset, commit).get(rules), commit);
        }
        return withoutSecrets(dataset, complete);
    }

    /** One report. With the parameter "rules", the severities of a different rule set apply, and the usual parameters select its version. */
    @Needs(Right.READ)
    @GetMapping("/{dataset}/validations/{id}")
    Report get(@PathVariable String dataset, @PathVariable UUID id, @RequestParam(required = false) String rules, HttpServletRequest request) {
        return find(dataset, id, rules, request);
    }

    /** The results as a SHACL report. Each result also tells its set of shapes. */
    @Needs(Right.READ)
    @GetMapping("/{dataset}/validations/{id}/report")
    ResponseEntity<byte[]> report(@PathVariable String dataset, @PathVariable UUID id, @RequestParam(required = false) String rules, HttpServletRequest request) {
        var report = find(dataset, id, rules, request);
        if (!report.status().isDone()) {
            throw new VersionException(Code.MODEL_CONFLICT, "The validation is not complete.");
        }
        return ResponseEntity.ok().contentType(MediaType.parseMediaType("application/n-triples")).body(validations.text(dataset, report));
    }
}
