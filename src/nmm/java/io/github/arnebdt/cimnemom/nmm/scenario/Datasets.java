package io.github.arnebdt.cimnemom.nmm.scenario;

import io.github.arnebdt.cimnemom.nmm.access.DatasetSources;
import io.github.arnebdt.cimnemom.nmm.access.OfficialDatasets;
import io.github.arnebdt.cimnemom.nmm.calculation.Calculations;
import io.github.arnebdt.cimnemom.nmm.change.ChangeSets;
import io.github.arnebdt.cimnemom.nmm.register.ExchangeLog;
import io.github.arnebdt.cimnemom.nmm.register.Register;
import io.github.arnebdt.cimnemom.nmm.store.StoreClient;
import io.github.arnebdt.cimnemom.nmm.validation.ValidationLog;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.stereotype.Component;

/** Makes and deletes datasets. The information of this service about a dataset must not stay after its deletion. */
// [impl->dsn~delete-models~1]
@Component
public class Datasets {

    private final DatasetSources sources;
    private final OfficialDatasets official;
    private final StoreClient store;
    private final Register register;
    private final ExchangeLog exchanges;
    private final ValidationLog validations;
    private final ChangeSets sets;
    private final Calculations calculations;

    Datasets(StoreClient store, Register register, ExchangeLog exchanges, ValidationLog validations, DatasetSources sources, OfficialDatasets official, ChangeSets sets,
             Calculations calculations) {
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
     * Make an empty dataset.
     *
     * @param source the dataset that the permissions come from, or null for the dataset itself
     */
    public void create(String name, String source) {
        // Such a name changes the address. Then the request does not come to the function of the store that examines the names.
        if (name.isBlank() || name.matches("\\.+|(?s).*[/\\\\].*")) {
            throw new VersionException(Code.INVALID, "This name is not permitted for a dataset: " + name);
        }
        store.send(HttpMethod.PUT, path(name), new HttpHeaders(), new byte[0]).close();
        // An earlier dataset can have the same name. If its deletion was not complete, this completes it.
        forget(name);
        sources.put(name, source == null ? name : source);
    }

    public void delete(String name, HttpHeaders headers) {
        store.send(HttpMethod.DELETE, path(name), headers, null).close();
        forget(name);
    }

    private void forget(String name) {
        register.delete(name);
        exchanges.delete(name);
        validations.delete(name);
        sets.delete(name);
        calculations.forget(name);
        sources.delete(name);
        official.set(name, false);
    }

    public static String path(String name) {
        return "/datasets/" + StoreClient.encode(name);
    }
}
