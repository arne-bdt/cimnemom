package io.github.arnebdt.cimnemom.nmm.project;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.apache.jena.graph.Node;

/**
 * Something that a planner must know about a project.
 *
 * @param graph   the working data that the finding is about, or null
 * @param from    the older working data that contains the change of the project, if it is not the same
 * @param before  the values in the common version
 * @param project the values in the project
 * @param other   the values in the parent or in the other project
 * @param with    the other project, or null
 * @param message the text of a rule, or null
 * @param rules   the title of the rule set, or null
 */
// [impl->dsn~project-checks~4]
@JsonInclude(JsonInclude.Include.NON_NULL)
public record Finding(Kind kind, String graph, String from, String subject, String predicate, List<Value> before, List<Value> project, List<Value> other,
               UUID with, String message, String rules) {

    Finding(Kind kind, String graph, String from, String subject, String predicate, List<Value> before, List<Value> project, List<Value> other, UUID with) {
        this(kind, graph, from, subject, predicate, before, project, other, with, null, null);
    }

    /** The check that found it. Each check is one column in the list of the projects. */
    public enum Check {
        PARENT, MODEL, PROJECTS, RULES, DATES
    }

    public enum Severity {
        /** A person must decide before the merge. */
        CONFLICT,
        WARNING, INFO
    }

    public enum Kind {
        /** The parent and the project changed the same property. */
        VALUE(Check.PARENT, Severity.CONFLICT),
        /** The parent deleted an object that the project changes. */
        DELETED_IN_PARENT(Check.PARENT, Severity.CONFLICT),
        /** The project deletes an object that the parent changed. */
        DELETED_IN_PROJECT(Check.PARENT, Severity.CONFLICT),
        /** One side deleted a complete graph and the other side changed it, or the two sides made it. */
        GRAPH(Check.PARENT, Severity.CONFLICT),
        /** The parent deleted an object that the project refers to. */
        MISSING_OBJECT(Check.PARENT, Severity.WARNING),
        /** The project deletes an object, and the parent has a new reference to it. */
        STILL_USED(Check.PARENT, Severity.WARNING),
        /** The project refers to too many objects. The service did not search for MISSING_OBJECT. */
        MISSING_NOT_EXAMINED(Check.PARENT, Severity.WARNING),
        /** The project deletes too many objects. The service did not search for STILL_USED. */
        USED_NOT_EXAMINED(Check.PARENT, Severity.WARNING),
        /** The parent has a newer model. The change of the project is in the older one. */
        NEWER_MODEL(Check.MODEL, Severity.WARNING),
        /** The project contains a complete model. The service uses only its differences. */
        COMPLETE_MODEL(Check.MODEL, Severity.INFO),
        /** The parent changed the model that the complete model of the project replaces. */
        COMPLETE_MODEL_OLD(Check.MODEL, Severity.WARNING),
        /** The complete model of the project has too few objects or values in common with the model of the parent. */
        DIFFERENT_MODEL(Check.PARENT, Severity.WARNING),
        OTHER_VALUE(Check.PROJECTS, Severity.CONFLICT),
        /** The other project deletes an object that this project changes or uses. */
        OTHER_DELETES(Check.PROJECTS, Severity.CONFLICT),
        /** This project deletes an object that the other project changes or uses. */
        OTHER_USES(Check.PROJECTS, Severity.CONFLICT),
        OTHER_GRAPH(Check.PROJECTS, Severity.CONFLICT),
        /** The two projects change different properties of one object. */
        SAME_OBJECT(Check.PROJECTS, Severity.INFO),
        /** The grid with this project does not conform to a rule, and the grid without it does. */
        RULE(Check.RULES, Severity.WARNING),
        /** The target date is in the past. */
        DUE(Check.DATES, Severity.WARNING),
        /** A project that must be ready before has a later date. */
        NEEDS_LATER(Check.DATES, Severity.WARNING),
        NEEDS_CANCELLED(Check.DATES, Severity.WARNING);

        final Check check;
        final Severity severity;

        Kind(Check check, Severity severity) {
            this.check = check;
            this.severity = severity;
        }
    }

    /** An RDF term in the form of the SPARQL results. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Value(String type, String value, String datatype, @JsonProperty("xml:lang") String language) {

        static Value of(Node node) {
            if (!node.isLiteral()) {
                return new Value(node.isBlank() ? "bnode" : "uri", node.isBlank() ? node.getBlankNodeLabel() : node.toString(), null, null);
            }
            var language = node.getLiteralLanguage();
            return new Value("literal", node.getLiteralLexicalForm(), language.isEmpty() ? node.getLiteralDatatypeURI() : null, language.isEmpty() ? null : language);
        }

        static List<Value> of(Collection<Node> nodes) {
            return nodes.stream().map(Value::of).sorted(Comparator.comparing(Value::value)).toList();
        }
    }

    @JsonProperty
    public Check check() {
        return kind.check;
    }

    @JsonProperty
    public Severity severity() {
        return kind.severity;
    }

    static Finding ofGraph(Kind kind, Node graph, Node from, UUID with) {
        return new Finding(kind, graph.toString(), from == null || from.equals(graph) ? null : from.toString(), null, null, null, null, null, with);
    }

    /** A finding about the complete project. Each user can read it. */
    static Finding ofProject(Kind kind) {
        return ofDates(kind, null);
    }

    static Finding ofDates(Kind kind, UUID with) {
        return new Finding(kind, null, null, null, null, null, null, null, with);
    }

    static Finding ofObject(Kind kind, Node graph, Node subject, Node predicate, Collection<Node> project, Collection<Node> other, UUID with) {
        return new Finding(kind, graph.toString(), null, subject.toString(), predicate == null ? null : predicate.toString(), null,
                project == null ? null : Value.of(project), other == null ? null : Value.of(other), with);
    }
}
