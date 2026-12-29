package io.github.arnebdt.cimnemom.nmm.exchange;

import de.soptim.opencgmes.cimxml.sparql.core.CimDatasetGraph;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.cache.SchemaCache;
import io.github.arnebdt.cimnemom.nmm.cache.WorkingDataCache;
import io.github.arnebdt.cimnemom.nmm.change.ModelChanges;
import io.github.arnebdt.cimnemom.nmm.context.Roles;
import io.github.arnebdt.cimnemom.nmm.model.CimXml;
import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.model.TimeSlots;
import io.github.arnebdt.cimnemom.nmm.model.WorkingData;
import io.github.arnebdt.cimnemom.nmm.register.ExchangeLog.Result;
import io.github.arnebdt.cimnemom.nmm.register.ExchangeLog.Type;
import io.github.arnebdt.cimnemom.nmm.register.Register;
import io.github.arnebdt.cimnemom.nmm.store.CommitOptions;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.store.Version;
import io.github.arnebdt.cimnemom.version.Commit;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.web.Access;
import java.io.IOException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Node;
import org.springframework.stereotype.Component;

/** Reads CIMXML models of other systems into a branch. */
// [impl->dsn~cimxml-interface~12]
@Component
public class ModelImport {

    /** The files of a request. The schemas of the dataset tell how to read them. */
    public interface Files {
        List<CimDatasetGraph> read(CimXml cimXml) throws IOException;
    }

    /**
     * The result of an import.
     *
     * @param leftOut the text about changes of the branch that the new data does not contain, or null
     */
    public record Imported(ModelChanges.Result result, String leftOut) {
    }

    private final Users users;
    private final StoreClient store;
    private final ModelChanges changes;
    private final SchemaCache schemas;
    private final Register register;
    private final WorkingDataCache workingData;
    private final Exchanges exchanges;
    private final Roles roles;

    public ModelImport(StoreClient store, ModelChanges changes, SchemaCache schemas, Register register, WorkingDataCache workingData, Exchanges exchanges, Roles roles, Users users) {
        this.users = users;
        this.store = store;
        this.changes = changes;
        this.schemas = schemas;
        this.register = register;
        this.workingData = workingData;
        this.exchanges = exchanges;
        this.roles = roles;
    }

    /**
     * Import all models of some files with one commit on the branch.
     *
     * @param shapes  the graph with the shapes that the new data must not violate, or null for no validation
     * @param disable the IRIs of the shapes that the store must ignore, or null
     */
    public Imported load(String dataset, Version version, Files files, String mas, String kind, String shapes, List<String> disable) throws IOException {
        return exchanges.record(dataset, Type.IMPORT, version.info().author(), record -> {
            if (shapes == null && disable != null) {
                throw new VersionException(Code.INVALID, "The parameter disable needs the parameter shapes.");
            }
            var target = new Part.Target(mas, Part.Kind.parse(kind));
            var known = version.start(store, dataset);
            var schemasKey = schemas.key(known);
            var cimXml = schemas.of(known);
            var models = files.read(cimXml);
            models.forEach(model -> record.models.add(CimXml.model(model).toString()));
            var imported = ModelChanges.repeat(dataset, version.expected() != null, () -> commit(dataset, version, schemasKey, cimXml, models, target, shapes, disable));
            var result = imported.result();
            record.commit = result.commit() == null ? null : result.commit().id();
            record.result = result.commit() == null ? Result.NO_CHANGE : Result.DONE;
            record.detail = imported.leftOut();
            return imported;
        });
    }

    private Importer.Reader reader(String dataset, UUID head, Access access) {
        return new Importer.Reader() {
            @Override
            public Graph read(UUID commit, Node graph) {
                return store.graphOrEmpty(dataset, commit, graph);
            }

            @Override
            public Map<String, Register.Entry> models(Collection<String> ids) {
                return register.models(dataset, ids);
            }

            @Override
            public List<Register.Entry> exchanged(Node graph) {
                return register.graphs(dataset, List.of(graph.getURI()));
            }

            @Override
            public Map<Node, WorkingData> data(UUID commit) {
                return workingData.of(dataset, commit);
            }

            @Override
            public boolean contains(UUID commit) {
                return store.contains(dataset, head, commit);
            }

            @Override
            public TimeSlots slots() {
                return workingData.slots(dataset, head);
            }

            @Override
            public boolean isResult(WorkingData data) {
                return roles.isResult(dataset, head, data);
            }

            @Override
            public Access access() {
                return access;
            }
        };
    }

    /**
     * A temporary branch can disappear with its commits. The register must not refer to them, because a client can send the models again. Also, a
     * difference model must not start from such a model, because its content is unknown.
     *
     * @param present the working data of the branch. Its commits are known.
     */
    // [impl->dsn~edit-session~1]
    private void forgetDiscarded(String dataset, List<CimDatasetGraph> models, Collection<WorkingData> present) {
        var known = present.stream().map(WorkingData::revision).collect(Collectors.toSet());
        var discarded = register.models(dataset, Importer.identifiers(models)).values().stream().map(Register.Entry::revision).distinct().filter(revision -> !known.contains(revision))
                .filter(revision -> !store.contains(dataset, revision, revision)).toList();
        if (!discarded.isEmpty()) {
            register.delete(dataset, discarded);
        }
    }

    private Imported commit(String dataset, Version version, SchemaCache.Key schemasKey, CimXml cimXml, List<CimDatasetGraph> models,
                            Part.Target target, String shapes, List<String> disable) {
        var start = version.start(store, dataset);
        var head = start.commit();
        if (!schemas.key(start).equals(schemasKey)) {
            throw new VersionException(Code.MODEL_CONFLICT, "A different client changed the schemas during the import. Send the files again.");
        }
        var newest = workingData.of(dataset, head);
        forgetDiscarded(dataset, models, newest.values());
        var plan = new Importer(start, newest, cimXml, reader(dataset, head, users.forChange(dataset, version.branch())), target,
                Instant.now().truncatedTo(ChronoUnit.MILLIS)).plan(models);
        users.requireAnyChange(dataset, version.branch(), plan.sent());
        if (plan.main().changes().isEmpty() && shapes == null && version.expected() != null) {
            var last = store.head(dataset, version.branch());
            if (!last.equals(head)) {
                throw new VersionException(Code.PRECONDITION_FAILED, "The newest commit of the branch is " + last + ", and not " + head);
            }
        }
        var options = CommitOptions.NONE.withId(plan.main().commit());
        if (shapes != null) {
            options = options.withShapes(shapes, plan.data(), disable);
        }
        var info = version.info("Import " + (models.size() == 1 ? models.getFirst().getModelHeader().getModel() : models.size() + " models"));
        // The commits beside the branch come first. If the main commit fails, nobody can see them.
        Commit older = null;
        for (var step : plan.beside()) {
            var olderInfo = new Commit.Info(info.author(), "Older versions: " + info.message().substring(0, Math.min(info.message().length(), 1000)));
            older = changes.commit(dataset, version.branch(), head, olderInfo, step.changes(), CommitOptions.NONE.withId(step.commit()).beside()).commit();
        }
        var result = plan.main().changes().isEmpty() && shapes == null ? new ModelChanges.Result(head, null)
                : changes.commit(dataset, version.branch(), head, info, plan.main().changes(), options);
        register.add(dataset, plan.entries());
        return new Imported(result.commit() == null && older != null ? new ModelChanges.Result(head, older) : result, plan.leftOut());
    }
}
