package io.github.arnebdt.cimnemom.store.web;

import io.github.arnebdt.cimnemom.store.query.QueryWatch;
import java.util.regex.Pattern;
import org.apache.jena.graph.Node;
import org.apache.jena.shacl.Shapes;
import org.apache.jena.shacl.engine.ValidationContext;
import org.apache.jena.shacl.engine.constraint.PatternConstraint;
import org.apache.jena.shacl.parser.Constraint;
import org.apache.jena.shacl.parser.Shape;
import org.apache.jena.shacl.validation.ReportItem;
import org.apache.jena.sparql.expr.RegexEngine;
import org.apache.jena.sparql.expr.nodevalue.NodeFunctions;

/** Replaces the comparison of texts in a SHACL validation, because the one of Jena does not end before it is complete. */
// [impl->dsn~shacl-time-limit~2]
final class ShapePatterns {

    /** The number of characters between two examinations */
    private static final int STEP = 1 << 10;

    private ShapePatterns() {
    }

    /** Change all shapes, also the ones inside of other shapes. */
    static void limit(Shapes shapes) {
        shapes.getShapeMap().values().forEach(ShapePatterns::limit);
        shapes.iteratorAll().forEachRemaining(ShapePatterns::limit);
    }

    private static void limit(Shape shape) {
        var constraints = shape.getConstraints();
        if (constraints.stream().noneMatch(ShapePatterns::isOriginal)) {
            return;
        }
        var limited = constraints.stream().map(constraint -> isOriginal(constraint) ? new Limited((PatternConstraint) constraint) : constraint).toList();
        constraints.clear();
        constraints.addAll(limited);
    }

    private static boolean isOriginal(Constraint constraint) {
        return constraint instanceof PatternConstraint && !(constraint instanceof Limited);
    }

    private static final class Limited extends PatternConstraint {
        private final Pattern pattern;

        Limited(PatternConstraint original) {
            // The original already changed the text if the flags contain "q".
            super(original.getPattern(), original.getFlagsStr() == null ? null : original.getFlagsStr().replace("q", ""));
            pattern = Pattern.compile(original.getPattern(), RegexEngine.makeMask(original.getFlagsStr()));
        }

        @Override
        protected ReportItem validate(ValidationContext context, Node node) {
            if (node.isBlank() || !pattern.matcher(new WatchedText(NodeFunctions.str(node), new Counter())).find()) {
                return new ReportItem(this + (node.isBlank() ? ": Blank node: " + node : ": Does not match: '" + NodeFunctions.str(node) + "'"), node);
            }
            return null;
        }

        @Override
        public boolean equals(Object other) {
            return super.equals(other);
        }

        @Override
        public int hashCode() {
            return super.hashCode();
        }
    }

    /** The number of characters that a comparison read. Parts of the text use the same one. */
    private static final class Counter {
        private final QueryWatch.Work work = QueryWatch.work();
        private int characters;

        void count() {
            if (++characters % STEP == 0) {
                work.check();
            }
        }
    }

    private record WatchedText(CharSequence text, Counter counter) implements CharSequence {
        @Override
        public int length() {
            return text.length();
        }

        @Override
        public char charAt(int index) {
            counter.count();
            return text.charAt(index);
        }

        @Override
        public CharSequence subSequence(int start, int end) {
            return new WatchedText(text.subSequence(start, end), counter);
        }

        @Override
        public String toString() {
            return text.toString();
        }
    }
}
