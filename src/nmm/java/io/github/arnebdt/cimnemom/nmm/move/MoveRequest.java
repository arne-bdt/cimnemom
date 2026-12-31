package io.github.arnebdt.cimnemom.nmm.move;

import io.github.arnebdt.cimnemom.nmm.model.Part;
import io.github.arnebdt.cimnemom.nmm.store.ObjectReader;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import io.github.arnebdt.cimnemom.version.VersionException;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;

/**
 * The move that a user wants. The preview and the move use the same request.
 *
 * @param from    the place that contains the objects now
 * @param to      the place that gets the objects
 * @param objects the selected objects
 * @param without the objects that stay, also if the rule finds them, or null
 * @param times   the scenario times of the move, or null for the selected time and all later ones
 * @param answers the answers to the questions of the preview, or null
 */
// [impl->dsn~move-interface~5]
public record MoveRequest(Place from, Place to, List<Selected> objects, List<String> without, Times times, List<Answer> answers) {

    public MoveRequest {
        if (from == null || to == null || objects == null || objects.isEmpty()
                || Stream.of(objects, without, answers).filter(Objects::nonNull).anyMatch(list -> list.stream().anyMatch(Objects::isNull))) {
            throw invalid("A move needs the members from, to and objects. Their lists cannot contain null.");
        }
        without = without == null ? List.of() : without;
        times = times == null ? Times.LATER : times;
        answers = answers == null ? List.of() : answers;
        if (from.kind().equals(to.kind()) && from.owner().equals(to.owner())) {
            throw invalid("The objects are already at this place. Select a different target.");
        }
        for (var item : objects) {
            if (item.parts() != null && item.parts() && !to.isGrid()) {
                throw invalid("Only the selected objects can move to a boundary or to the common data. Do not use the member parts.");
            }
        }
    }

    public enum Times {
        LATER, ALL
    }

    /** What the user decides about a question. */
    public enum Choice {
        /** Use an object of the target. */
        USE,
        /** Move the other object also. */
        MOVE,
        /** Leave the link open. */
        OPEN,
        /** The object stays at its place. */
        STAY,
        /** Use the value of the source. */
        SOURCE,
        /** Use the value of the target. */
        TARGET,
        /** Make a copy of the object at the target. */
        COPY,
        /** Make the node between the two objects to a boundary point. */
        BORDER,
        /** Remove the objects that only a border needs. */
        REMOVE,
        /** Keep them. */
        KEEP
    }

    /**
     * One authority, one boundary or some common data.
     *
     * @param kind grid, boundary or common
     * @param mas  the authority
     */
    public record Place(String kind, String mas) {
        public Place {
            if (kind == null || mas == null) {
                throw invalid("A place needs the members kind and mas.");
            }
            Part.Kind.parse(kind);
            Part.owner(mas);
        }

        static Place of(Part.Kind kind, String mas) {
            return new Place(kind.name().toLowerCase(Locale.ROOT), mas);
        }

        Part.Kind type() {
            return Part.Kind.parse(kind);
        }

        boolean isGrid() {
            return type() == Part.Kind.GRID;
        }

        String owner() {
            return Part.owner(mas);
        }

        boolean contains(Part part) {
            return part.kind() == type() && part.owner().equals(owner());
        }
    }

    /** @param parts false if only this object moves. Without a value, its parts move also, if the target is an authority. */
    public record Selected(String object, Boolean parts) {
        public Selected {
            if (object == null) {
                throw invalid("Each selected object needs the member object.");
            }
        }
    }

    /**
     * An answer to a question.
     *
     * @param question the identifier of the question
     * @param object   the object of the question, or null if the answer is for all of its objects
     * @param use      the object of the target that replaces the object. Without a value, the sure proposal applies. If there is none, the question stays open.
     * @param boundary the authority of the boundary for the answer BORDER. Without a value, the boundary that the two authorities already use applies.
     * @param option   the option of the template for the answer BORDER, or null for the first one
     */
    public record Answer(String question, String object, Choice answer, String use, String boundary, String option) {
        public Answer {
            if (question == null || answer == null || use != null && (answer != Choice.USE || object == null)) {
                throw invalid("An answer needs the members question and answer. The member use is only for the answer USE for one object.");
            }
            if ((boundary != null || option != null) && answer != Choice.BORDER) {
                throw invalid("The members boundary and option are only for the answer BORDER.");
            }
            if (boundary != null) {
                Part.owner(boundary);
            }
        }
    }

    /** The objects of a request that is not a move. */
    public static Set<Node> objects(List<String> names) {
        if (names == null || names.isEmpty() || names.stream().anyMatch(Objects::isNull)) {
            throw invalid("The request needs the member objects. It cannot be empty and cannot contain null.");
        }
        return names.stream().map(MoveRequest::node).collect(Collectors.toCollection(LinkedHashSet::new));
    }

    static Node node(String object) {
        var node = NodeFactory.createURI(object);
        if (!ObjectReader.isSafe(node)) {
            throw invalid("This is not the IRI of an object: " + object);
        }
        return node;
    }

    static VersionException invalid(String text) {
        return new VersionException(Code.INVALID, text);
    }
}
