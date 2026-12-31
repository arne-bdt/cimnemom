package io.github.arnebdt.cimnemom.nmm.move;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.arnebdt.cimnemom.nmm.move.MoveRequest.Choice;
import io.github.arnebdt.cimnemom.nmm.move.MoveRequest.Place;
import io.github.arnebdt.cimnemom.web.Access.Operation;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * What a move would do.
 *
 * @param commit        the version of the data. The move needs it.
 * @param isPossible    true if there is no problem and each question has an answer
 * @param isLimited     true if there is data about the effects that the user cannot read
 * @param times         the scenario times of the move
 * @param earlierTimes  the scenario times whose data stays
 * @param objects       the objects that move
 * @param statements    the number of the statements for each pair of graphs
 * @param problems      the reasons why the move is not possible
 * @param questions     the questions, also the ones with an answer
 * @param openLinks     the links to an absent object after the move, because the user leaves them open
 * @param openLinkCount the number of these links. It is larger than the list if an object has very many users.
 * @param brokenLinks   the links of the moved objects that are already broken now
 * @param alsoIn        the data of a third place that also contains some of the objects, before and after the move
 * @param emptied       the data of the source that contains nothing after the move. The place then does not have this data any more.
 * @param notMoved      data about the objects that this function does not move
 * @param results       the results that become out of date
 * @param projects      the open projects that change the objects
 * @param boundaries    the boundaries that can get new points. Without one, no question has the answer BORDER.
 * @param borderPoints  the nodes that become boundary points
 * @param copies        the copies that the target gets
 */
// [impl->dsn~move-interface~5]
public record MovePreview(UUID commit, boolean isPossible, boolean isLimited, Place from, Place to, List<Instant> times, List<Instant> earlierTimes, List<Item> objects,
                          List<Amount> statements, List<Problem> problems, List<Question> questions, List<OpenLink> openLinks, int openLinkCount, List<OpenLink> brokenLinks,
                          List<AlsoIn> alsoIn, List<String> emptied, List<NotMoved> notMoved, List<String> results, List<ProjectName> projects,
                          List<Boundary> boundaries, List<BorderPoint> borderPoints, List<Copy> copies) {

    /** One object with its class and its name. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Item(String object, String type, String name, List<String> profiles) {
    }

    /**
     * The statements of one graph that move into one other graph.
     *
     * @param statements the number of the statements that leave the source
     * @param equal      the number of these statements that the target already contains
     * @param replaced   the number of these statements that get a different value or that an answer leaves out
     * @param isNew      true if the target has no data for this profile and this time
     */
    public record Amount(String from, String to, String profile, int objects, int statements, int equal, int replaced, boolean isNew) {
    }

    public enum ProblemKind {
        /** The user cannot change the data. */
        RIGHTS,
        /** There is data about the objects that the user cannot read. */
        HIDDEN,
        /** The source and the target use different versions of a schema. */
        SCHEMA,
        /** The profile of the target does not contain a class or a property. */
        PROFILE,
        /** The target has no data for a profile. */
        NO_DATA,
        /** The target has the same data for two times, but the source has different values. */
        TIMES,
        /** A boundary or common data uses the object, and it cannot refer to a grid. */
        USED,
        /** The template for a boundary point does not give a correct result. */
        TEMPLATE
    }

    /**
     * @param operations the missing operations, or null
     * @param names      the classes, the properties, the profiles or the objects that are the reason, or null
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Problem(ProblemKind kind, String text, String graph, List<Operation> operations, List<String> names) {
    }

    public enum QuestionKind {
        /** A moved object refers to an object that stays. */
        TO_STAYING,
        /** An object that stays refers to a moved object, for example a line to a node. */
        FROM_STAYING,
        /** An object of a different profile refers to a moved object, for example an object of a diagram. */
        OTHER_PROFILE,
        /** The data of a third place also contains the object. */
        SHARED,
        /** The source and the target have different values for the same object. */
        VALUE,
        /** A different authority refers to an object of a boundary or of the common data. */
        FROM_OTHERS,
        /** After the move, only the target uses this object of a boundary. */
        OLD_BORDER
    }

    /**
     * Equal links, or equal differences. One answer is sufficient for all of them.
     *
     * @param id         the identifier for the answers. It stays the same in the next preview.
     * @param type       the class of the objects
     * @param property   the property with the link or with the values, or null
     * @param choices    the possible answers
     * @param usual      the answer that applies without an answer of the user, or null
     * @param isAnswered true if each object has an answer
     * @param range      the most general class of an object that can replace the objects, or null
     * @param count      the number of the objects. It is larger than the list if an object has very many users.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Question(String id, QuestionKind kind, String profile, String type, String property, List<Choice> choices, Choice usual, boolean isAnswered, String range, int count,
                           List<Subject> objects) {
    }

    /**
     * One object of a question.
     *
     * @param object    the object that stays, or the object with two values. For the kind FROM_OTHERS, it is the name of the graph.
     * @param links     the number of the links
     * @param moved     the moved objects at the other end of the links. For a part, for example a terminal, it is the complete equipment.
     * @param answer    the answer that applies, or null
     * @param use       the object of the target that replaces the object
     * @param joined    the other objects that get the same replacement, or null
     * @param proposals the objects of the target that can replace the object, the best one first
     * @param isInside  true if all connections of this equipment go to moved objects, or null if the links are no connections
     * @param border    the connection to the old border, or null
     * @param source    the values of the source
     * @param target    the values of the target
     * @param places    the data of the third places that also contains the object
     * @param ends      the ends of the connection, or null if no template can make a boundary point there
     * @param boundary  the boundary that gets the new point, for the answer BORDER
     * @param option    the option of the template, for the answer BORDER
     * @param removes   the objects that go away with the answer REMOVE
     * @param notes     what the user must know about the answer REMOVE, or null
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Subject(String object, String type, String name, int links, List<String> moved, Choice answer, String use, List<Item> joined, List<Proposal> proposals,
                          Boolean isInside, Border border, List<Value> source, List<Value> target, List<String> places, List<End> ends, String boundary, String option,
                          List<Item> removes, List<String> notes) {
    }

    /**
     * A node at one end of a connection.
     *
     * @param station    the substation of the node, or null
     * @param isMoved    true if the substation moves
     * @param isBoundary true if the node is already in a boundary
     * @param isBusbar   true if a busbar is directly at the node. As a boundary point, it would divide the substation.
     * @param others     the other connections of the same class at the node. All of them would share one boundary point.
     * @param question   the question about this node if the connection also moves. With it, the client can select the node at the other end.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record End(String object, String name, Item station, boolean isMoved, boolean isBoundary, boolean isBusbar, List<Item> others, String question) {
    }

    /**
     * A boundary that can get new points.
     *
     * @param isUsual  true if it is the only one between the two authorities
     * @param template the name of the template
     */
    public record Boundary(String mas, boolean isUsual, String template, List<BorderOption> options) {
    }

    /** A possible container of a new boundary point. */
    public record BorderOption(String id, String text) {
    }

    /**
     * A node that becomes a boundary point.
     *
     * @param isNew   true if the move also makes the boundary
     * @param created the new objects
     * @param notes   what the user must know, for example that there is no result of a power flow
     */
    public record BorderPoint(Item node, String boundary, boolean isNew, String option, List<Created> created, List<String> notes) {
    }

    /**
     * An object that the move makes.
     *
     * @param mas    the authority of the data that contains the object
     * @param isCopy true if the object is already there at a different place
     */
    public record Created(String object, String type, String name, String mas, boolean isCopy, List<CreatedValue> values) {
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CreatedValue(String profile, String property, String value, String name) {
    }

    /** @param object the identifier of the copy */
    public record Copy(Item original, String object) {
    }

    /** A value. If it is an object, the class and the name are also there. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Value(String value, String type, String name) {
    }

    /**
     * An object of the target.
     *
     * @param sameName   true if the names are equal
     * @param sameValues the number of equal values
     * @param values     the number of the values of the object that stays
     * @param isSure     true if the answer USE without the member "use" takes this object
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Proposal(String object, String type, String name, boolean sameName, int sameValues, int values, boolean isSure) {
    }

    /**
     * Equipment that connects a moved object with an object of a boundary. After the move, it is alone in the source.
     *
     * @param object the object of the boundary
     * @param isUsed true if the target already uses this object. Otherwise, a third grid is on the other side.
     * @param with   other equipment of the source at this object, for example an equivalent injection. It moves together with the equipment.
     */
    public record Border(String object, boolean isUsed, List<Item> with) {
    }

    /**
     * A link to an object at a place that the data with the link cannot use.
     *
     * @param equipment the complete equipment if the object is a part of it, for example a terminal, or null
     * @param graph     the data with the link, if it is not the source of the move. Otherwise null.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record OpenLink(String object, String type, String name, Item equipment, String property, String target, String targetName, String graph) {
    }

    /**
     * Data of a third place that also contains some of the moved objects.
     *
     * @param objects the number of these objects
     * @param example one of them
     */
    public record AlsoIn(String graph, int objects, Item example) {
    }

    /**
     * Data about the moved objects that stays.
     *
     * @param graph   the graph with the data
     * @param objects the number of the moved objects in this graph
     */
    public record NotMoved(String graph, int objects) {
    }

    public record ProjectName(UUID id, String title) {
    }
}
