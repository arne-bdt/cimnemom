package io.github.arnebdt.cimnemom.nmm.web;

import io.github.arnebdt.cimnemom.nmm.access.Needs;
import io.github.arnebdt.cimnemom.nmm.access.Right;
import io.github.arnebdt.cimnemom.nmm.access.Users;
import io.github.arnebdt.cimnemom.nmm.settings.SettingsStore;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** The settings of the user for the web interface, and the defaults for all users. */
// [impl->dsn~user-settings~5]
@RestController
class SettingsController {

    /** All settings. The service accepts no others, thus nobody can use it to keep different data. */
    enum Setting {
        /** The light or the dark appearance. */
        APPEARANCE("appearance", "\"system\"", value -> value.isString() && Set.of("system", "light", "dark").contains(value.asString())),
        /** The types of pages that load again after each change of their data. */
        AUTOMATIC_RELOAD("automatic-reload", "[]", value -> value.isArray() && value.size() <= 50
                && value.valueStream().allMatch(item -> item.isString() && item.asString().matches("[a-z]{1,30}"))),
        /** Short names, or the names of the schemas. */
        NAMES("names", "\"readable\"", value -> value.isString() && Set.of("readable", "cim").contains(value.asString())),
        /** The properties that the tables show, for each type. The keys and the values are IRIs. */
        COLUMNS("columns", "{}", value -> value.isObject() && value.size() <= 200 && value.propertyStream().allMatch(type -> isIri(type.getKey())
                && type.getValue().isArray() && type.getValue().size() <= 50 && type.getValue().valueStream().allMatch(item -> item.isString() && isIri(item.asString())))),
        /** The base power in MVA for values in per unit. With 0, the pages do not show them. */
        BASE_POWER("base-power", "100", value -> value.isNumber() && value.asDouble() >= 0 && value.asDouble() <= 1e6),
        /** The module for calculations, and its parameters with a different value than usual. The module examines the values. */
        CALCULATION("calculation", "{}", value -> value.isObject() && value.propertyStream().allMatch(item -> item.getKey().equals("module") ? isShort(item.getValue(), 60)
                : item.getKey().equals("parameters") && item.getValue().isObject() && item.getValue().size() <= 20 && item.getValue().propertyStream().allMatch(module -> module.getKey().length() <= 60
                && module.getValue().isObject() && module.getValue().size() <= 200 && module.getValue().propertyStream().allMatch(entry -> entry.getKey().length() <= 100 && isShort(entry.getValue(), 1000))))),
        /** The groups of the menu that stay open. */
        MENU("menu", "[]", value -> value.isArray() && value.size() <= 10 && value.valueStream().allMatch(item -> item.isString() && item.asString().matches("[A-Za-z]{1,30}")));

        private static boolean isShort(JsonNode value, int length) {
            return value.isString() && value.asString().length() <= length;
        }

        private static boolean isIri(String text) {
            return text.length() <= 300 && text.matches("[A-Za-z][A-Za-z0-9+.-]*:[^\\s<>\"{}|^`\\\\]*");
        }

        private final String id;
        private final JsonNode initial;
        private final Predicate<JsonNode> isValid;

        Setting(String id, String initial, Predicate<JsonNode> isValid) {
            this.id = id;
            this.initial = JsonMapper.shared().readTree(initial);
            this.isValid = isValid;
        }

        static Setting of(String id) {
            return Stream.of(values()).filter(setting -> setting.id.equals(id)).findFirst()
                    .orElseThrow(() -> new VersionException(Code.NOT_FOUND, "There is no setting " + id + "."));
        }

        private void requireValid(JsonNode value) {
            if (value == null || !isValid.test(value)) {
                throw new VersionException(Code.INVALID, "This is not a value for the setting " + id + ".");
            }
        }
    }

    /**
     * One setting for the user of the request.
     *
     * @param value        the value that applies
     * @param defaultValue the value for users who selected none
     * @param canChange    false if the default applies to all users
     * @param isOwn        true if the user selected the value
     */
    record Effective(String name, JsonNode value, JsonNode defaultValue, boolean canChange, boolean isOwn) {
    }

    private final Users users;
    private final SettingsStore log;

    SettingsController(Users users, SettingsStore log) {
        this.users = users;
        this.log = log;
    }

    @Needs({})
    @GetMapping("/settings")
    List<Effective> get() {
        var user = users.current();
        var defaults = log.defaults();
        var own = user.isLocal() ? Map.<String, JsonNode>of() : log.of(user.name());
        return Stream.of(Setting.values()).map(setting -> {
            var common = defaults.getOrDefault(setting.id, new SettingsStore.Default(setting.initial, true));
            var isOwn = common.canChange() && own.containsKey(setting.id);
            return new Effective(setting.id, isOwn ? own.get(setting.id) : common.value(), common.value(), common.canChange(), isOwn);
        }).toList();
    }

    @Needs({})
    @PutMapping("/settings/{setting}")
    List<Effective> put(@PathVariable String setting, @RequestBody JsonNode value) {
        var changed = Setting.of(setting);
        changed.requireValid(value);
        var name = requireUser();
        var common = log.defaults().get(changed.id);
        if (common != null && !common.canChange()) {
            throw new VersionException(Code.FORBIDDEN, "An administrator selected the setting " + setting + " for all users.");
        }
        log.set(name, changed.id, value);
        return get();
    }

    /** The default applies to the user again. */
    @Needs({})
    @DeleteMapping("/settings/{setting}")
    List<Effective> delete(@PathVariable String setting) {
        log.delete(requireUser(), Setting.of(setting).id);
        return get();
    }

    /** Select the value for all users who have no own value. If they cannot change it, it applies to all users. */
    @Needs(Right.CONFIGURE)
    @PutMapping("/settings/{setting}/default")
    List<Effective> putDefault(@PathVariable String setting, @RequestBody SettingsStore.Default value) {
        var changed = Setting.of(setting);
        changed.requireValid(value.value());
        log.setDefault(changed.id, value);
        return get();
    }

    private String requireUser() {
        var user = users.current();
        if (user.isLocal()) {
            throw new VersionException(Code.INVALID, "Without a login, the service does not know the user. The browser keeps the settings.");
        }
        return user.name();
    }
}
