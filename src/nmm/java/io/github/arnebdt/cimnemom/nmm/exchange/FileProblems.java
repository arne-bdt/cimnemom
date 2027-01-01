package io.github.arnebdt.cimnemom.nmm.exchange;

import io.github.arnebdt.cimnemom.text.TextLimitException;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException.FileProblem;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

/** Collects the problems of the files of a request. One incorrect file does not stop the examination of the others. Many threads can use it. */
// [impl->dsn~import-problems~3]
final class FileProblems {

    /** What the answer tells about a model. */
    interface Names {
        /** The name of the file, or null if the request has no names. */
        String file(int position);

        /** The identifier of the model, or null if nobody could read it. */
        String model(int position);
    }

    private final Map<Integer, VersionException> problems = new TreeMap<>();
    /** For each model without an examination: the incorrect model that it needs. */
    private final Map<Integer, Integer> skipped = new HashMap<>();

    /** Do some work for one model. If it has a problem before, this does nothing. A problem of the complete request stops the work. */
    void attempt(int position, Runnable work) {
        if (!isCorrect(position)) {
            return;
        }
        try {
            work.run();
        } catch (VersionException e) {
            if (e.code() == Code.TOO_LARGE && !(e instanceof TextLimitException)) {
                throw e;
            }
            add(position, e);
        }
    }

    synchronized void add(int position, VersionException problem) {
        problems.putIfAbsent(position, problem);
    }

    /** Do not examine a model, because the model that it needs has a problem. */
    synchronized void skip(int position, int base) {
        if (isCorrect(position)) {
            skipped.put(position, skipped.getOrDefault(base, base));
        }
    }

    synchronized boolean isCorrect(int position) {
        return !problems.containsKey(position) && !skipped.containsKey(position);
    }

    synchronized boolean isEmpty() {
        return problems.isEmpty();
    }

    /**
     * Reject the request if it has a problem.
     *
     * @param number the number of files or models in the request
     * @param type   what each position is: "file" or "model"
     */
    synchronized void check(int number, String type, Names names) {
        if (problems.isEmpty()) {
            return;
        }
        var first = problems.values().iterator().next();
        if (number == 1 && problems.size() == 1 && skipped.isEmpty()) {
            throw first;
        }
        throw first.withProblems(number, type, problems.entrySet().stream().map(entry -> {
            int position = entry.getKey();
            long others = skipped.values().stream().filter(base -> base == position).count();
            var message = entry.getValue().getMessage() + (others == 0 ? "" : " Because of this problem, the server did not examine "
                    + others + " " + type + (others == 1 ? " that starts" : "s that start") + " from this model.");
            return new FileProblem(names.file(position), names.model(position), entry.getValue().code(), message);
        }).toList());
    }
}
