package io.github.arnebdt.cimnemom.nmm.move;

import io.github.arnebdt.cimnemom.nmm.move.MovePreview.Border;
import io.github.arnebdt.cimnemom.nmm.move.BorderOffer.Decision;
import io.github.arnebdt.cimnemom.nmm.move.MovePreview.End;
import io.github.arnebdt.cimnemom.nmm.move.MovePreview.Item;
import io.github.arnebdt.cimnemom.nmm.move.MovePreview.Proposal;
import io.github.arnebdt.cimnemom.nmm.move.MovePreview.QuestionKind;
import io.github.arnebdt.cimnemom.nmm.move.MoveRequest.Answer;
import io.github.arnebdt.cimnemom.nmm.move.MoveRequest.Choice;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;

/** The questions of one move, in groups, and the answers of the user. */
// [impl->dsn~move-links~5]
final class Questions {

    /** Equal questions have the same key. */
    record Key(QuestionKind kind, String profile, Node type, Node property) {

        /** The client sends this text back. */
        String id() {
            return Stream.of(kind, profile, type, property).map(part -> part == null ? "-" : part.toString()).collect(Collectors.joining(" "));
        }
    }

    /** One object of a question. */
    static final class Entry {
        final Node object;
        final List<Triple> links = new ArrayList<>();
        List<Proposal> proposals;
        /** The only object of the target that surely replaces this object, or null */
        Node suggested;
        /** Other objects that get the same replacement. Their connections are then one connection. */
        List<Item> joined;
        /** The number of the links, if the list contains only some of them */
        int count;
        Boolean isInside;
        Border border;
        List<Node> source;
        List<Node> target;
        /** The ends of the connection, or null if no template operates with this link */
        List<End> ends;
        /** The nodes that the answer BORDER makes to boundary points, or null if this answer is not possible */
        Set<Node> points;
        /** The decision about a different line at the same node, or null */
        Decision implied;
        /** The objects that the answer REMOVE removes */
        List<Item> removes;
        /** What the user must know about the answer REMOVE */
        List<String> notes;
        /** A different decision keeps the object at its place, thus the answer MOVE is not possible. */
        boolean isRefused;

        private Entry(Node object) {
            this.object = object;
        }

        int count() {
            return Math.max(count, links.size());
        }
    }

    /** Objects with the same question. */
    static final class Group {
        private final List<Choice> choices;
        private final Choice usual;
        private final Map<Node, Entry> entries = new LinkedHashMap<>();
        /** The number of more objects that are not in the list */
        int more;

        private Group(List<Choice> choices, Choice usual) {
            this.choices = choices;
            this.usual = usual;
        }

        List<Choice> choices() {
            return choices;
        }

        Choice usual() {
            return usual;
        }

        Map<Node, Entry> entries() {
            return entries;
        }
    }

    private final Map<String, Map<String, Answer>> answers = new HashMap<>();
    private final BorderOffer offer;
    private final Map<Key, Group> groups = new LinkedHashMap<>();
    /** The questions whose answer changed the objects of the move. The new selection does not cause them again. */
    private final Map<Key, Group> decided = new LinkedHashMap<>();

    Questions(Collection<Answer> answers, BorderOffer offer) {
        this.offer = offer;
        answers.forEach(answer -> this.answers.computeIfAbsent(answer.question(), id -> new HashMap<>()).put(answer.object(), answer));
    }

    Map<Key, Group> groups() {
        return groups;
    }

    /** Forget the questions, because the objects of the move are different now. The answers stay. */
    void clear() {
        groups.clear();
    }

    /** Remember a question whose answer changes the objects of the move. */
    void decide(Key key, Entry entry) {
        var group = groups.get(key);
        decided.computeIfAbsent(key, k -> new Group(group.choices(), group.usual())).entries().putIfAbsent(entry.object, entry);
    }

    /** Add the decided questions to the others. Thus the user sees each answer and can change it. */
    void addDecided() {
        decided.forEach((key, group) -> group.entries().forEach(groups.computeIfAbsent(key, k -> new Group(group.choices(), group.usual())).entries()::putIfAbsent));
    }

    /** @param usual the answer that applies without an answer of the user, or null */
    Entry add(Key key, Node object, List<Choice> choices, Choice usual) {
        return groups.computeIfAbsent(key, k -> new Group(choices, usual)).entries().computeIfAbsent(object, Entry::new);
    }

    private Answer answer(Key key, Node object) {
        var known = answers.get(key.id());
        return known == null ? null : known.getOrDefault(object.toString(), known.get(null));
    }

    /** The answer for all objects of a question, or null. */
    Choice general(Key key) {
        var known = answers.get(key.id());
        var answer = known == null ? null : known.get(null);
        return answer == null ? null : answer.answer();
    }

    /** Add objects that are not in the list of the question. */
    void addMore(Key key, List<Choice> choices, int number) {
        groups.computeIfAbsent(key, k -> new Group(choices, null)).more += number;
    }

    /** What the user already decided, also if there is no such question at this time. */
    Choice decision(Key key, Node object) {
        var answer = answer(key, object);
        return answer == null ? null : answer.answer();
    }

    /** The answer for an object, or null. */
    Choice choice(Key key, Node object) {
        var group = groups.get(key);
        var answer = answer(key, object);
        if (answer != null && !group.choices().contains(answer.answer())) {
            throw MoveRequest.invalid("The answer " + answer.answer() + " is not possible for the question \"" + key.id() + "\". Use one of " + group.choices() + ".");
        }
        var entry = group.entries().get(object);
        if (entry != null && (entry.isRefused || answer != null && answer.answer() == Choice.BORDER && entry.points == null)) {
            return null;
        }
        return answer != null ? answer.answer() : entry != null && entry.implied != null ? Choice.BORDER : group.usual();
    }

    /** The decision of the answer BORDER, or null if there is a different answer or no boundary. */
    // [impl->dsn~move-border-points~2]
    Decision border(Key key, Entry entry) {
        if (choice(key, entry.object) != Choice.BORDER) {
            return null;
        }
        var answer = answer(key, entry.object);
        return answer == null ? entry.implied : offer.decide(answer);
    }

    /** The object of the target that the user selected, or null. */
    String selected(Key key, Node object) {
        var answer = answer(key, object);
        return answer == null ? null : answer.use();
    }

    /** The object that replaces an object after the answer USE, or null. Without a selected object, only a sure replacement applies. */
    // [impl->dsn~move-proposals~2]
    String replacement(Key key, Entry entry) {
        if (choice(key, entry.object) != Choice.USE) {
            return null;
        }
        var use = selected(key, entry.object);
        return use != null || entry.suggested == null ? use : entry.suggested.toString();
    }

    /** The answer that the preview shows. The answer USE without a replacement decides nothing. */
    Choice shown(Key key, Entry entry) {
        return isAnswered(key, entry) ? choice(key, entry.object) : null;
    }

    boolean isAnswered(Key key, Entry entry) {
        var choice = choice(key, entry.object);
        return choice != null && (choice != Choice.USE || replacement(key, entry) != null) && (choice != Choice.BORDER || border(key, entry) != null);
    }

    /** The questions without an answer. */
    List<String> open() {
        return groups.entrySet().stream().filter(group -> group.getValue().entries().values().stream().anyMatch(entry -> !isAnswered(group.getKey(), entry))
                // The objects that are not in the list need an answer for the complete question.
                || group.getValue().more > 0 && general(group.getKey()) == null).map(group -> group.getKey().id()).toList();
    }
}
