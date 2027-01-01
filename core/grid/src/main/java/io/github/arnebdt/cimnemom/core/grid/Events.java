package io.github.arnebdt.cimnemom.core.grid;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Function;

/** Tells each listener what is new, if the person behind it can see it: a {@link CallerGrids.Saved} or a {@link Jobs.Status}. */
public final class Events {

    private record Listener(String who, Consumer<Record> action) {
    }

    private final List<Listener> listeners = new CopyOnWriteArrayList<>();

    /** @return the end of the messages */
    public Runnable listen(String who, Consumer<Record> action) {
        var listener = new Listener(who, action);
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    /** @param event the message for a person, or empty if this person cannot see it */
    void send(Function<String, Optional<? extends Record>> event) {
        for (var listener : listeners) {
            event.apply(listener.who()).ifPresent(listener.action());
        }
    }
}
