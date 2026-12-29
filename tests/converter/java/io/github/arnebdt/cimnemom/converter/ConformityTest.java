package io.github.arnebdt.cimnemom.converter;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.JarURLConnection;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

import org.junit.jupiter.api.Named;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/** The official test grids of both versions. They come from a library, and are not a part of this project. */
// [utest->dsn~conversion-results~1]
// [utest->dsn~conversion-way-back~1]
class ConformityTest {
    private static final Set<ModelKind> ADDITIONS = EnumSet.copyOf(Stream.of(ModelKind.values()).filter(ModelKind::isAddition).toList());

    private record Output(Map<String, byte[]> files, Delivery.Result result) {
        List<Source> sources() {
            return files.entrySet().stream().map(file -> Source.of(file.getKey(), file.getValue())).toList();
        }
    }

    /** @return each directory of the library with a complete grid, together with its boundary */
    static Stream<Named<List<Source>>> grids() throws IOException {
        var directories = new TreeMap<String, List<Source>>();
        var connection = (JarURLConnection) ConformityTest.class.getResource("/conformity/cas-2").openConnection();
        connection.setUseCaches(false);
        try (var jar = connection.getJarFile()) {
            for (var entry : (Iterable<java.util.jar.JarEntry>) jar.stream()::iterator) {
                if (entry.getName().startsWith("conformity/") && entry.getName().endsWith(".xml")) {
                    int slash = entry.getName().lastIndexOf('/');
                    try (var in = jar.getInputStream(entry)) {
                        directories.computeIfAbsent(entry.getName().substring(0, slash), key -> new ArrayList<>())
                                .add(Source.of(entry.getName().substring(slash + 1), in.readAllBytes()));
                    }
                }
            }
        }
        var result = new ArrayList<Named<List<Source>>>();
        directories.forEach((name, files) -> {
            if (isBoundary(name.substring(name.lastIndexOf('/') + 1))) {
                return;
            }
            if (files.stream().noneMatch(file -> isBoundary(file.name()))) {
                var parent = name.substring(0, name.lastIndexOf('/') + 1);
                directories.forEach((other, more) -> {
                    if (other.startsWith(parent) && isBoundary(other.substring(parent.length()))) {
                        files.addAll(more);
                    }
                });
            }
            result.add(Named.of(name.substring("conformity/".length()), files));
        });
        assertThat(result).hasSize(13);
        return result.stream();
    }

    private static boolean isBoundary(String name) {
        return name.matches(".*(_BD|-BD|Boundary).*");
    }

    private static Output convert(List<Source> sources, CgmesVersion target, List<ConversionRecord> earlier) throws IOException {
        var streams = new ConcurrentHashMap<String, ByteArrayOutputStream>();
        var result = Delivery.convert(sources, target, Options.WORKING_DATA, earlier, name -> streams.computeIfAbsent(name, key -> new ByteArrayOutputStream()), 4);
        var files = new TreeMap<String, byte[]>();
        streams.forEach((name, bytes) -> files.put(name, bytes.toByteArray()));
        return new Output(files, result);
    }

    private static CgmesVersion version(List<Source> grid) throws IOException {
        var variables = grid.stream().filter(source -> source.name().contains("_SV")).findFirst().orElseThrow();
        return new CgmesConverter(Options.WORKING_DATA).index(variables).version();
    }

    /** All statements, with the model and the object that contain them. */
    private static Set<String> statements(List<Source> sources, Set<ModelKind> kinds) throws IOException {
        var result = new TreeSet<String>();
        for (var source : sources) {
            var header = new TreeMap<String, List<String>>();
            byte[] bytes;
            try (var in = source.open()) {
                bytes = in.readAllBytes();
            }
            var objects = Cim.read(bytes, header);
            var profile = ModelKind.PROFILES.get(header.get("Model.profile").getFirst());
            if (profile == null || !kinds.contains(profile.kind())) {
                continue;
            }
            header.forEach((name, values) -> values.forEach(value -> result.add(profile.kind() + " header " + name + " "
                    // Some models have the identifier urn:uuid:_x. This is only a different form (rule I3).
                    + (Set.of("id", Header.DEPENDENT_ON.substring(3), Header.SUPERSEDES.substring(3)).contains(name) ? Identifiers.strip(value) : value.strip()))));
            objects.forEach((id, object) -> object.forEach((name, values) -> values.forEach(value -> result.add(profile.kind() + " " + id + " " + name + " " + value))));
        }
        return result;
    }

    @ParameterizedTest
    @MethodSource("grids")
    void eachGridIsTheSameAfterBothWays(List<Source> grid) throws IOException {
        var version = version(grid);
        var next = convert(grid, version.other(), List.of());
        assertThat(next.result().records()).flatMap(ConversionRecord::entries).noneMatch(entry -> entry.kind() == EntryKind.UNKNOWN);
        // MiniGrid has no GL.
        assertThat(next.result().records()).extracting(ConversionRecord::kind).containsAll(ADDITIONS.stream()
                .filter(kind -> grid.stream().anyMatch(source -> source.name().contains("_" + kind))).toList());
        var known = next.result().records().stream().map(ConversionRecord::file).toList();
        var sources = grid.stream().filter(source -> known.contains(source.name())).toList();
        assertThat(sources).hasSize(grid.size() - next.result().skipped().size() - next.result().copies().size());

        var back = convert(next.sources(), version, next.result().records());
        var all = EnumSet.allOf(ModelKind.class);
        var expected = statements(sources, all);
        var actual = statements(back.sources(), all);
        assertThat(difference(expected, actual)).isEmpty();
        assertThat(difference(actual, expected)).isEmpty();
    }

    private static Set<String> difference(Set<String> one, Set<String> two) {
        var result = new TreeSet<>(one);
        result.removeAll(two);
        return result;
    }

    /** Without a record, only the values that one version does not know are different, and the first conversion reports each of them. */
    @ParameterizedTest
    @MethodSource("grids")
    void withoutARecordNoKnownValueIsLost(List<Source> grid) throws IOException {
        var version = version(grid);
        var next = convert(grid, version.other(), List.of());
        var back = convert(next.sources(), version, List.of());
        var expected = values(grid, next.result().records());
        assertThat(expected).hasSizeGreaterThan(50);
        assertThat(difference(expected, values(back.sources(), List.of()))).isEmpty();
    }

    /** All values of SV and similar files, but not the reported ones, the identifiers of the switch results and the header. */
    private static Set<String> values(List<Source> sources, List<ConversionRecord> records) throws IOException {
        var reported = new TreeSet<String>();
        records.stream().filter(record -> record.kind().isAddition()).flatMap(record -> record.entries().stream())
                .filter(entry -> entry.kind() == EntryKind.LOST).flatMap(entry -> entry.items().stream())
                .forEach(item -> reported.add(Identifiers.forVersion3(item.object()) + " " + item.property()));
        var result = new TreeSet<String>();
        for (var statement : statements(sources, ADDITIONS)) {
            var parts = statement.split(" ", 4);
            if (parts[1].equals("header") || parts[2].equals("cim:IdentifiedObject.mRID") || statement.contains(" cim:SvSwitch")) {
                continue;
            }
            var id = Identifiers.forVersion3(parts[1]);
            if (!reported.contains(id + " " + parts[2])) {
                // Only the names of references start with an upper-case letter. Their identifiers can be new.
                result.add(id + " " + parts[2] + " " + (isReference(parts[2]) ? Identifiers.forVersion3(parts[3]) : parts[3]));
            }
        }
        return result;
    }

    private static boolean isReference(String property) {
        return Character.isUpperCase(property.charAt(property.indexOf('.') + 1));
    }
}
