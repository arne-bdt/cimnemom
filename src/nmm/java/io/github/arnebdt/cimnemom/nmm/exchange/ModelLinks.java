package io.github.arnebdt.cimnemom.nmm.exchange;

import io.github.arnebdt.cimnemom.nmm.model.CimXml.Header;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * Finds the model that each difference model of a request changes. Only the headers decide. It needs no dataset, thus it can also prepare
 * models that belong to no dataset. All numbers are positions in the request.
 */
// [impl->dsn~import-links~1]
final class ModelLinks {

    /**
     * The model that a difference model changes.
     *
     * @param position the position in the request, or -1 if only the server has the model
     */
    record Base(int position, String model) {
    }

    private static final int NONE = -1;

    private final List<Header> headers;
    private final Base[] bases;
    private final Map<Integer, String> problems = new TreeMap<>();
    /** The number of difference models between a model and a model that is complete at the start. */
    private final int[] depths;

    /** @param isKnown tells if the server has a model, and if the user can read it */
    ModelLinks(List<Header> headers, Predicate<String> isKnown) {
        this.headers = headers;
        bases = new Base[headers.size()];
        depths = new int[headers.size()];
        Arrays.fill(depths, NONE);
        var positions = new HashMap<String, Integer>();
        for (int i = 0; i < headers.size(); i++) {
            positions.putIfAbsent(headers.get(i).model(), i);
        }
        for (int i = 0; i < headers.size(); i++) {
            if (headers.get(i).isDifference()) {
                bases[i] = base(i, positions, isKnown);
            }
        }
        for (int i = 0; i < headers.size(); i++) {
            follow(i);
        }
    }

    private Base base(int i, Map<String, Integer> positions, Predicate<String> isKnown) {
        var ids = headers.get(i).supersedes();
        for (var id : ids) {
            if (positions.getOrDefault(id, i) != i) {
                return new Base(positions.get(id), id);
            }
        }
        var known = ids.stream().filter(isKnown).findFirst();
        if (known.isEmpty()) {
            problems.put(i, "The server does not know the model that the difference model " + headers.get(i).model() + " supersedes: " + ids);
        }
        return known.map(id -> new Base(NONE, id)).orElse(null);
    }

    /** Follow the links to a model whose depth is known. A chain can be long, thus this is not recursive. */
    private void follow(int start) {
        var path = new LinkedHashSet<Integer>();
        int next = start;
        while (depths[next] == NONE) {
            if (!path.add(next)) {
                var all = List.copyOf(path);
                rejectCircle(all.subList(all.indexOf(next), all.size()));
                break;
            }
            if (bases[next] == null || bases[next].position() == NONE) {
                depths[next] = 0;
                break;
            }
            next = bases[next].position();
        }
        for (int i : path.reversed()) {
            if (depths[i] == NONE) {
                depths[i] = depths[bases[i].position()] + 1;
            }
        }
    }

    private void rejectCircle(List<Integer> circle) {
        var names = circle.stream().sorted().map(i -> headers.get(i).model()).collect(Collectors.joining(", "));
        circle.forEach(i -> {
            depths[i] = 0;
            problems.put(i, "These difference models supersede each other in a circle: " + names);
        });
    }

    /** The result is null for a full model, and for a difference model with an unknown base. */
    Base base(int position) {
        return bases[position];
    }

    /** The incorrect links. */
    Map<Integer, String> problems() {
        return problems;
    }

    /** Report the incorrect links, and skip the models that need an incorrect model. */
    void report(FileProblems result) {
        problems.forEach((i, text) -> result.add(i, new VersionException(Code.MODEL_CONFLICT, text)));
        levels().forEach(level -> level.forEach(i -> skip(i, result)));
    }

    /** Skip a model if the model that it needs has a problem. */
    void skip(int i, FileProblems result) {
        if (bases[i] != null && bases[i].position() != NONE && !result.isCorrect(bases[i].position())) {
            result.skip(i, bases[i].position());
        }
    }

    /** The models in a sequence that is possible. The models of one list do not need each other. */
    List<List<Integer>> levels() {
        var levels = new ArrayList<List<Integer>>();
        for (int i = 0; i < depths.length; i++) {
            while (levels.size() <= depths[i]) {
                levels.add(new ArrayList<>());
            }
            levels.get(depths[i]).add(i);
        }
        return levels;
    }
}
