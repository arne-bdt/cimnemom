package io.github.arnebdt.cimnemom.store.query;

import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.NodeFactory;
import org.apache.jena.sparql.algebra.Op;
import org.apache.jena.sparql.algebra.TransformCopy;
import org.apache.jena.sparql.algebra.Transformer;
import org.apache.jena.sparql.algebra.op.OpGroup;
import org.apache.jena.sparql.core.Var;
import org.apache.jena.sparql.engine.ExecutionContext;
import org.apache.jena.sparql.engine.QueryIterator;
import org.apache.jena.sparql.engine.binding.Binding;
import org.apache.jena.sparql.expr.E_Multiply;
import org.apache.jena.sparql.expr.E_StrConcat;
import org.apache.jena.sparql.expr.E_StrEncodeForURI;
import org.apache.jena.sparql.expr.E_StrReplace;
import org.apache.jena.sparql.expr.Expr;
import org.apache.jena.sparql.expr.ExprAggregator;
import org.apache.jena.sparql.expr.ExprEvalException;
import org.apache.jena.sparql.expr.ExprFunction1;
import org.apache.jena.sparql.expr.ExprFunction2;
import org.apache.jena.sparql.expr.ExprFunctionN;
import org.apache.jena.sparql.expr.ExprList;
import org.apache.jena.sparql.expr.ExprTransformCopy;
import org.apache.jena.sparql.expr.NodeValue;
import org.apache.jena.sparql.expr.RegexEngine;
import org.apache.jena.sparql.expr.aggregate.Accumulator;
import org.apache.jena.sparql.expr.aggregate.AccumulatorExpr;
import org.apache.jena.sparql.expr.aggregate.AggFoldList;
import org.apache.jena.sparql.expr.aggregate.AggFoldMap;
import org.apache.jena.sparql.expr.aggregate.AggGroupConcat;
import org.apache.jena.sparql.expr.aggregate.AggGroupConcatDistinct;
import org.apache.jena.sparql.expr.aggregate.Aggregator;
import org.apache.jena.sparql.expr.nodevalue.NodeFunctions;
import org.apache.jena.sparql.function.FunctionBase;
import org.apache.jena.sparql.function.FunctionEnv;
import org.apache.jena.sparql.function.FunctionFactory;
import org.apache.jena.sparql.pfunction.PFuncSimpleAndList;
import org.apache.jena.sparql.pfunction.PropFuncArg;
import org.apache.jena.sparql.util.IterLib;

/**
 * The functions whose result can be much longer than their arguments. Without a limit, a short chain of such functions fills the memory. Each function examines the length
 * before it makes the text.
 */
// [impl->dsn~function-limits~1]
final class LimitedFunctions extends ExprTransformCopy {

    /** One character can become three bytes, and each byte becomes three characters. */
    private static final int ENCODED = 9;
    private static final double DIGITS_OF_BIT = Math.log10(2);
    private static final Pattern NUMBER = Pattern.compile("\\d+");

    private LimitedFunctions() {
    }

    /** Use the functions with a limit in all expressions of a query. */
    static Op in(Op query) {
        return Transformer.transform(new Groups(), new LimitedFunctions(), query);
    }

    private static VersionException error(String message) {
        return QueryWatch.work().fail(new VersionException(Code.INVALID, message));
    }

    private static void require(double characters) {
        long limit = QueryLimits.current().textSize();
        if (characters > limit) {
            throw error("The query makes a text of more than " + limit + " characters. This is the limit of the server for one text. "
                    + "The operator can change it (store.max-text-size).");
        }
    }

    private static NodeValue requireDigits(NodeValue number) {
        long digits = number.isInteger() ? (long) (number.getInteger().bitLength() * DIGITS_OF_BIT) : number.isDecimal() ? number.getDecimal().precision() : 0;
        int limit = QueryLimits.current().digits();
        if (digits > limit) {
            throw error("The query makes a number of more than " + limit + " digits. This is the limit of the server. The operator can change it "
                    + "(store.max-digits).");
        }
        return number;
    }

    private static long length(NodeValue value) {
        return value.asString().length();
    }

    private static long length(List<NodeValue> values) {
        long sum = 0;
        for (var value : values) {
            sum += length(value);
        }
        return sum;
    }

    @Override
    public Expr transform(ExprFunction1 function, Expr argument) {
        return function instanceof E_StrEncodeForURI ? new Encode(argument) : super.transform(function, argument);
    }

    @Override
    public Expr transform(ExprFunction2 function, Expr left, Expr right) {
        return function instanceof E_Multiply ? new Multiply(left, right) : super.transform(function, left, right);
    }

    @Override
    public Expr transform(ExprFunctionN function, ExprList arguments) {
        return switch (function) {
            case E_StrConcat concat -> new Concat(arguments);
            case E_StrReplace replace -> new Replace(arguments);
            default -> super.transform(function, arguments);
        };
    }

    private static final class Encode extends E_StrEncodeForURI {
        Encode(Expr argument) {
            super(argument);
        }

        @Override
        public NodeValue eval(NodeValue value) {
            requireEncoded(value);
            return super.eval(value);
        }

        @Override
        public Expr copy(Expr argument) {
            return new Encode(argument);
        }
    }

    private static final class Multiply extends E_Multiply {
        Multiply(Expr left, Expr right) {
            super(left, right);
        }

        @Override
        public NodeValue eval(NodeValue left, NodeValue right) {
            return requireDigits(super.eval(left, right));
        }

        @Override
        public Expr copy(Expr left, Expr right) {
            return new Multiply(left, right);
        }
    }

    private static final class Concat extends E_StrConcat {
        Concat(ExprList arguments) {
            super(arguments);
        }

        @Override
        public NodeValue eval(List<NodeValue> arguments) {
            require(length(arguments));
            return super.eval(arguments);
        }

        @Override
        public Expr copy(ExprList arguments) {
            return new Concat(arguments);
        }
    }

    private static final class Replace extends E_StrReplace {
        Replace(ExprList arguments) {
            super(arguments.get(0), arguments.get(1), arguments.get(2), arguments.size() > 3 ? arguments.get(3) : null);
        }

        @Override
        public NodeValue eval(List<NodeValue> arguments) {
            requireReplaced(arguments);
            return super.eval(arguments);
        }

        @Override
        public Expr copy(ExprList arguments) {
            return new Replace(arguments);
        }
    }

    private static void requireEncoded(NodeValue value) {
        long length = length(value);
        if (length > QueryLimits.current().textSize() / ENCODED) {
            // Only for such a long text, the exact length is important.
            require(value.asString().chars().asLongStream().map(character -> character < 128 ? Character.isLetterOrDigit((int) character) ? 1 : 3 : ENCODED).sum());
        }
    }

    /** The upper limit for the result of a replacement: each place gets the replacement, and each reference in it can contain the longest group. */
    private static void requireReplaced(List<NodeValue> arguments) {
        long length = length(arguments.get(0));
        var replacement = arguments.get(2).asString();
        long references = replacement.chars().filter(character -> character == '$').count();
        if (length + (length + 1.0) * (replacement.length() + (double) references * length) <= QueryLimits.current().textSize()) {
            return;
        }
        if (!arguments.get(0).isLiteral() || !arguments.get(1).isLiteral()) {
            return;
        }
        // The estimate is far too high for a long text with few places. Thus count them.
        var matcher = RegexEngine.makePattern("REPLACE", arguments.get(1).asString(), arguments.size() > 3 ? arguments.get(3).asString() : null)
                .matcher(RegexEngine.timeBounded(arguments.get(0).asString()));
        double result = length;
        while (matcher.find()) {
            int longest = 0;
            for (int group = 0; group <= matcher.groupCount(); group++) {
                longest = Math.max(longest, matcher.end(group) - matcher.start(group));
            }
            result += replacement.length() + (double) references * longest;
            require(result);
        }
    }

    /** A format can contain the width of a column, and it can use an argument many times. */
    private static void requireFormatted(List<NodeValue> arguments) {
        var format = arguments.getFirst().asString();
        double result = format.length();
        for (var number = NUMBER.matcher(format); number.find(); ) {
            result += Double.parseDouble(number.group());
        }
        long longest = arguments.stream().skip(1).mapToLong(LimitedFunctions::length).max().orElse(0);
        require(result + (double) longest * format.chars().filter(character -> character == '%').count());
    }

    /** Examines the arguments of a function that has an IRI. */
    interface Examination {
        void of(List<NodeValue> arguments);
    }

    /** The functions with an IRI whose result can be long. */
    static final Map<String, Examination> NAMED = Map.of(
            "http://www.w3.org/2005/xpath-functions#concat", arguments -> require(length(arguments)),
            "http://www.w3.org/2005/xpath-functions#replace", LimitedFunctions::requireReplaced,
            "http://www.w3.org/2005/xpath-functions#encode-for-uri", arguments -> requireEncoded(arguments.getFirst()),
            "http://jena.apache.org/ARQ/function#strjoin", arguments -> require(length(arguments) + (double) length(arguments.getFirst()) * arguments.size()),
            "http://jena.apache.org/ARQ/function#sprintf", LimitedFunctions::requireFormatted);

    /** A function that examines its arguments first */
    static FunctionFactory limited(FunctionFactory original, Examination examination) {
        return name -> {
            var function = (FunctionBase) original.create(name);
            return new FunctionBase() {
                @Override
                public NodeValue exec(List<NodeValue> arguments) {
                    examination.of(arguments);
                    return function.exec(arguments);
                }

                @Override
                public void checkBuild(String uri, ExprList arguments) {
                    function.checkBuild(uri, arguments);
                }
            };
        };
    }

    private static final class Groups extends TransformCopy {
        @Override
        public Op transform(OpGroup group, Op rows) {
            var aggregators = group.getAggregators().stream().map(item -> new ExprAggregator(item.getVar(), limited(item.getAggregator()))).toList();
            return OpGroup.create(rows, group.getGroupVars(), aggregators);
        }

        private static Aggregator limited(Aggregator aggregator) {
            return switch (aggregator) {
                case AggGroupConcat concat -> new GroupConcat(concat.getExprList().get(0), concat.getSeparator());
                case AggGroupConcatDistinct concat -> new GroupConcatDistinct(concat.getExprList().get(0), concat.getSeparator());
                case AggFoldList fold -> throw noFold();
                case AggFoldMap fold -> throw noFold();
                default -> aggregator;
            };
        }

        private static VersionException noFold() {
            return new VersionException(Code.INVALID, "The server does not support FOLD. It is not a part of SPARQL.");
        }
    }

    private static final class GroupConcat extends AggGroupConcat {
        GroupConcat(Expr expression, String separator) {
            super(expression, separator);
        }

        @Override
        public Aggregator copy(ExprList expressions) {
            return new GroupConcat(expressions.get(0), getSeparator());
        }

        @Override
        public Accumulator createAccumulator() {
            return new Texts(getExprList().get(0), getSeparator(), false);
        }

        @Override
        public boolean equals(Aggregator other, boolean bySyntax) {
            return super.equals(other, bySyntax);
        }

        @Override
        public int hashCode() {
            return super.hashCode();
        }
    }

    private static final class GroupConcatDistinct extends AggGroupConcatDistinct {
        GroupConcatDistinct(Expr expression, String separator) {
            super(expression, separator);
        }

        @Override
        public Aggregator copy(ExprList expressions) {
            return new GroupConcatDistinct(expressions.get(0), getSeparator());
        }

        @Override
        public Accumulator createAccumulator() {
            return new Texts(getExprList().get(0), getSeparator(), true);
        }

        @Override
        public boolean equals(Aggregator other, boolean bySyntax) {
            return super.equals(other, bySyntax);
        }

        @Override
        public int hashCode() {
            return super.hashCode();
        }
    }

    /** Collects the texts of one group. */
    private static final class Texts extends AccumulatorExpr {
        private final StringBuilder text = new StringBuilder();
        private final String separator;
        private boolean isFirst = true;

        Texts(Expr expression, String separator, boolean isDistinct) {
            super(expression, isDistinct);
            this.separator = separator == null ? " " : separator;
        }

        @Override
        protected void accumulate(NodeValue value, Binding row, FunctionEnv environment) {
            var next = value.asString();
            require((double) text.length() + separator.length() + next.length());
            text.append(isFirst ? "" : separator).append(next);
            isFirst = false;
        }

        @Override
        protected void accumulateError(Binding row, FunctionEnv environment) {
            // The group has no result then.
        }

        @Override
        protected NodeValue getAccValue() {
            return NodeValue.makeString(text.toString());
        }
    }

    /** The property apf:concat */
    static final class Joined extends PFuncSimpleAndList {
        @Override
        public QueryIterator execEvaluated(Binding row, Node subject, Node predicate, PropFuncArg object, ExecutionContext context) {
            if (!Var.isVar(subject)) {
                throw new ExprEvalException("Subject is not a variable (" + subject + ")");
            }
            if (object.getArgList().stream().anyMatch(Var::isVar)) {
                return IterLib.noResults(context);
            }
            var text = new StringBuilder();
            for (var node : object.getArgList()) {
                var next = NodeFunctions.str(node);
                require((double) text.length() + next.length());
                text.append(next);
            }
            return IterLib.oneResult(row, Var.alloc(subject), NodeFactory.createLiteralString(text.toString()), context);
        }
    }
}
