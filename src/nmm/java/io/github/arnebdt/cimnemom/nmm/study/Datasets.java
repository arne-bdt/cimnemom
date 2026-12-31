package io.github.arnebdt.cimnemom.nmm.study;

import io.github.arnebdt.cimnemom.nmm.access.DatasetSources;
import io.github.arnebdt.cimnemom.nmm.access.DatasetSources.Entry;
import io.github.arnebdt.cimnemom.nmm.access.DatasetType;
import io.github.arnebdt.cimnemom.nmm.access.OfficialDatasets;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.calculation.Calculations;
import io.github.arnebdt.cimnemom.nmm.change.ChangeSets;
import io.github.arnebdt.cimnemom.nmm.register.ExchangeLog;
import io.github.arnebdt.cimnemom.nmm.register.Register;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.validation.Validations;
import io.github.arnebdt.cimnemom.version.Operation;
import io.github.arnebdt.cimnemom.version.Selector;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;

/** Makes and deletes datasets. The information of this service about a dataset must not stay after its deletion. */
// [impl->dsn~delete-models~1]
@Component
public class Datasets {

    /** The addresses of the runs of workflows and of the delivery archives start with these names. */
    private static final Set<String> RESERVED = Set.of("runs", "delivery-archives");

    private final DatasetSources sources;
    private final OfficialDatasets official;
    private final StoreClient store;
    private final Register register;
    private final ExchangeLog exchanges;
    private final Validations validations;
    private final ChangeSets sets;
    private final Calculations calculations;
    private final Users users;

    Datasets(StoreClient store, Register register, ExchangeLog exchanges, Validations validations, DatasetSources sources, OfficialDatasets official, ChangeSets sets,
             Calculations calculations, Users users) {
        this.users = users;
        this.calculations = calculations;
        this.official = official;
        this.sets = sets;
        this.sources = sources;
        this.validations = validations;
        this.store = store;
        this.register = register;
        this.exchanges = exchanges;
    }

    /**
     * Make an empty dataset that is no copy.
     *
     * @param type the type that the user selected, or null
     */
    public void create(String name, DatasetType type) {
        create(name, new Entry(name, type, null), null, Runnable::run);
    }

    /**
     * @param entry     what this service remembers about the dataset
     * @param operation the name of this change, or null. With the same one, a second call has no effect.
     * @param guard     does the changes of the tables, or gives an error if they are too late. An old attempt of a step must not delete the data
     *                  of the dataset that a later attempt made.
     */
    // [impl->dsn~workflow-step-sequence~2]
    void create(String name, Entry entry, Operation operation, Consumer<Runnable> guard) {
        checkName(name);
        var headers = new HttpHeaders();
        StoreClient.name(headers, operation);
        store.send(HttpMethod.PUT, path(name), headers, new byte[0]).close();
        // An earlier dataset can have the same name. If its deletion was not complete, this completes it.
        users.forgetApprovals(name);
        guard.accept(() -> {
            forget(name);
            sources.put(name, entry);
        });
    }

    private static void checkName(String name) {
        // The store examines all other rules. But a name with a slash changes the address, and the request does not come to this function of the store.
        if (RESERVED.contains(name.toLowerCase(Locale.ROOT)) || name.isBlank() || name.matches("\\.+|(?s).*[/\\\\].*")) {
            throw new VersionException(Code.INVALID, "This name is not permitted for a dataset: " + name);
        }
    }

    /** Give an error if nobody can make a dataset with this name now. The store examines the name again when it makes the dataset. */
    // [impl->dsn~workflow-start~2]
    public void requireFree(String name) {
        checkName(name);
        if (!Selector.isName(name)) {
            throw new VersionException(Code.INVALID, "This name is not permitted for a dataset: " + name);
        }
        try {
            store.branches(name);
        } catch (StoreClient.StoreException e) {
            if (e.status() == 404) {
                return;
            }
            throw e;
        }
        throw new VersionException(Code.EXISTS, "The dataset " + name + " exists.");
    }

    public void delete(String name, HttpHeaders headers) {
        store.send(HttpMethod.DELETE, path(name), headers, null).close();
        calculations.forget(name);
        users.forgetApprovals(name);
        forget(name);
    }

    /** Only the tables. This possibly has an open transaction. */
    private void forget(String name) {
        register.delete(name);
        exchanges.delete(name);
        validations.forget(name);
        sets.delete(name);
        sources.delete(name);
        official.set(name, false);
    }

    public static String path(String name) {
        return "/datasets/" + StoreClient.encode(name);
    }
}
