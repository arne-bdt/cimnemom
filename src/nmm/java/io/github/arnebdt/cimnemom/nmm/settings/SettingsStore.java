package io.github.arnebdt.cimnemom.nmm.settings;

import io.github.arnebdt.cimnemom.data.Database;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Keeps the settings of the users for the web interface, and the defaults of the administrators. */
// [impl->dsn~user-settings~1]
public interface SettingsStore {

    /**
     * What an administrator selected for one setting.
     *
     * @param canChange true if a user can select a different value
     */
    record Default(JsonNode value, boolean canChange) {
    }

    /** The defaults by the names of the settings. A setting without an entry has its initial value. */
    Map<String, Default> defaults();

    void setDefault(String name, Default value);

    /** The own values of a user, by the names of the settings. */
    Map<String, JsonNode> of(String user);

    void set(String user, String name, JsonNode value);

    /** The default applies again. */
    void delete(String user, String name);

    /** For a service without a database. */
    final class Memory implements SettingsStore {
        private final Map<String, Default> defaults = new ConcurrentHashMap<>();
        private final Map<String, Map<String, JsonNode>> users = new ConcurrentHashMap<>();

        @Override
        public Map<String, Default> defaults() {
            return Map.copyOf(defaults);
        }

        @Override
        public void setDefault(String name, Default value) {
            defaults.put(name, value);
        }

        @Override
        public Map<String, JsonNode> of(String user) {
            return Map.copyOf(users.getOrDefault(user, Map.of()));
        }

        @Override
        public void set(String user, String name, JsonNode value) {
            users.computeIfAbsent(user, key -> new ConcurrentHashMap<>()).put(name, value);
        }

        @Override
        public void delete(String user, String name) {
            users.getOrDefault(user, new HashMap<>()).remove(name);
        }
    }

    /** The tables default_setting and user_setting. */
    final class Postgres implements SettingsStore {
        private static final JsonMapper JSON = JsonMapper.shared();
        private final Database database;

        public Postgres(Database database) {
            this.database = database;
        }

        @Override
        public Map<String, Default> defaults() {
            return database.read(connection -> {
                try (var statement = connection.prepareStatement("SELECT name, value, can_change FROM default_setting"); var rows = statement.executeQuery()) {
                    var found = new HashMap<String, Default>();
                    while (rows.next()) {
                        found.put(rows.getString(1), new Default(JSON.readTree(rows.getString(2)), rows.getBoolean(3)));
                    }
                    return found;
                }
            });
        }

        @Override
        public void setDefault(String name, Default value) {
            database.write(connection -> {
                try (var statement = connection.prepareStatement("INSERT INTO default_setting (name, value, can_change) VALUES (?, ?, ?)"
                        + " ON CONFLICT (name) DO UPDATE SET value = excluded.value, can_change = excluded.can_change")) {
                    statement.setString(1, name);
                    statement.setString(2, value.value().toString());
                    statement.setBoolean(3, value.canChange());
                    return statement.executeUpdate();
                }
            });
        }

        @Override
        public Map<String, JsonNode> of(String user) {
            return database.read(connection -> {
                try (var statement = connection.prepareStatement("SELECT name, value FROM user_setting WHERE user_name = ?")) {
                    statement.setString(1, user);
                    var found = new HashMap<String, JsonNode>();
                    try (var rows = statement.executeQuery()) {
                        while (rows.next()) {
                            found.put(rows.getString(1), JSON.readTree(rows.getString(2)));
                        }
                    }
                    return found;
                }
            });
        }

        @Override
        public void set(String user, String name, JsonNode value) {
            database.write(connection -> {
                try (var statement = connection.prepareStatement("INSERT INTO user_setting (user_name, name, value) VALUES (?, ?, ?)"
                        + " ON CONFLICT (user_name, name) DO UPDATE SET value = excluded.value")) {
                    statement.setString(1, user);
                    statement.setString(2, name);
                    statement.setString(3, value.toString());
                    return statement.executeUpdate();
                }
            });
        }

        @Override
        public void delete(String user, String name) {
            database.write(connection -> {
                try (var statement = connection.prepareStatement("DELETE FROM user_setting WHERE user_name = ? AND name = ?")) {
                    statement.setString(1, user);
                    statement.setString(2, name);
                    return statement.executeUpdate();
                }
            });
        }
    }
}
