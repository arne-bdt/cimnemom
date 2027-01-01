package io.github.arnebdt.cimnemom.store.query;

import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.apache.jena.datatypes.xsd.XSDDatatype;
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
import org.apache.jena.sparql.expr.E_Function;
import org.apache.jena.sparql.expr.E_IRI;
import org.apache.jena.sparql.expr.E_IRI2;
import org.apache.jena.sparql.expr.E_Multiply;
import org.apache.jena.sparql.expr.E_Regex;
import org.apache.jena.sparql.expr.E_Str;
import org.apache.jena.sparql.expr.E_StrAfter;
import org.apache.jena.sparql.expr.E_StrBefore;
import org.apache.jena.sparql.expr.E_StrConcat;
import org.apache.jena.sparql.expr.E_StrDatatype;
import org.apache.jena.sparql.expr.E_StrEncodeForURI;
import org.apache.jena.sparql.expr.E_StrLowerCase;
import org.apache.jena.sparql.expr.E_StrReplace;
import org.apache.jena.sparql.expr.E_StrSubstring;
import org.apache.jena.sparql.expr.E_StrUpperCase;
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
import org.apache.jena.sparql.pfunction.library.strSplit;
import org.apache.jena.sparql.util.IterLib;

/**
 * The functions that make texts. Without a limit for the length, a short chain of some functions fills the memory. Each function examines the length before it makes the text.
 *
 * <p>Many texts below the limit can also fill the memory, because Java makes all arguments of a function before the call. Thus the functions also tell the {@link QueryWatch}
 * about each text, and wait until there is memory for a long one.
 */
// [impl->dsn~function-limits~2]
final class LimitedFunctions extends ExprTransformCopy {

    /** One character can become three bytes, and each byte becomes three characters. */
    private static final int ENCODED = 9;
    private static final double DIGITS_OF_BIT = Math.log10(2);
    /** A part of a format, with the number of the argument, the signs, the width and the precision. Other numbers in the format are normal text. */
    private static final Pattern CONVERSION = Pattern.compile("%(?:\\d+\\$)?[-#+ 0,(<]*(\\d+)?(?:\\.(\\d+))?");
    /** Unicode replaces some characters with this number of others. */
    private static final int NORMALIZED = 18;
    /** The approximate memory for one character of a regular expression */
    private static final int PATTERN = 96;
    /** The approximate memory for a part of a text, and for its copy without spaces */
    private static final int PART = 128;
    private static final String XPATH = "http://www.w3.org/2005/xpath-functions#";
    private static final String ARQ_FUNCTION = "http://jena.apache.org/ARQ/function#";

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
        requireDigits(number.isInteger() ? (long) (number.getInteger().bitLength() * DIGITS_OF_BIT) : number.isDecimal() ? number.getDecimal().precision() : 0);
        return number;
    }

    private static void requireDigits(long digits) {
        int limit = QueryLimits.current().digits();
        if (digits > limit) {
            throw error("The query makes a number of more than " + limit + " digits. This is the limit of the server. The operator can change it "
                    + "(store.max-digits).");
        }
    }

    /** Java needs hours to read a number with some million digits, and nobody can end this. */
    private static void requireNumber(NodeValue text) {
        if (text(text) != null) {
            requireDigits(text(text).length());
        }
    }

    /** The text of a value, or null for other values, for example a number. */
    private static String text(NodeValue value) {
        return value.isString() || value.isLangString() ? value.asString() : value.isIRI() ? value.asNode().getURI() : null;
    }

    /** Wait until there is memory for a result that is not longer than the arguments together. */
    private static void prepareCopy(List<NodeValue> arguments) {
        long characters = 0;
        for (var argument : arguments) {
            var text = text(argument);
            characters += text == null ? 0 : text.length();
        }
        QueryWatch.work().prepare(characters);
    }

    /**
     * Tell the watch about a new text. An unchanged argument can belong to the data of the store. A short text can belong to the values that Jena remembers, and the short texts of one
     * row do not need much memory.
     */
    private static NodeValue made(List<NodeValue> arguments, NodeValue result) {
        var work = QueryWatch.work();
        work.release();
        var text = text(result);
        if (text != null && text.length() > QueryLimits.current().remembered() && arguments.stream().noneMatch(argument -> isSame(text(argument), text))) {
            require(text.length());
            work.made(text, text.length());
        }
        return result;
    }

    private static boolean isSame(Object one, Object other) {
        return one == other;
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
        return switch (function) {
            case E_StrEncodeForURI encode -> new Encode(argument);
            case E_StrUpperCase upper -> new Copy(upper, argument);
            case E_StrLowerCase lower -> new Copy(lower, argument);
            // The text of a number is new.
            case E_Str text -> new Copy(text, argument);
            case E_IRI iri -> new Copy(iri, argument);
            default -> super.transform(function, argument);
        };
    }

    @Override
    public Expr transform(ExprFunction2 function, Expr left, Expr right) {
        return switch (function) {
            case E_Multiply multiply -> new Multiply(left, right);
            case E_StrBefore before -> new CopyOfTwo(before, left, right);
            case E_StrAfter after -> new CopyOfTwo(after, left, right);
            case E_StrDatatype datatype -> new Typed(left, right);
            case E_IRI2 iri -> new Result(super.transform(iri, left, right));
            default -> super.transform(function, left, right);
        };
    }

    @Override
    public Expr transform(ExprFunctionN function, ExprList arguments) {
        return switch (function) {
            case E_StrConcat concat -> new Concat(arguments);
            case E_StrReplace replace -> new Replace(arguments);
            case E_StrSubstring part -> new Substring(arguments);
            case E_Regex regex -> new Regex(arguments);
            // Jena reads a constant pattern of this function only one time.
            case E_Function matches when matches.getFunctionIRI().equals(XPATH + "matches") && (arguments.size() == 2 || arguments.size() == 3) -> new Regex(arguments);
            default -> super.transform(function, arguments);
        };
    }

    /** The result of a function that calculates its arguments itself */
    private static final class Result extends ExprFunction1 {
        Result(Expr function) {
            super(function, "result");
        }

        @Override
        public NodeValue eval(NodeValue value) {
            return made(List.of(), value);
        }

        @Override
        public Expr copy(Expr function) {
            return new Result(function);
        }
    }

    /** A function whose result is a part or a copy of its argument */
    private static final class Copy extends ExprFunction1 {
        private final ExprFunction1 function;

        Copy(ExprFunction1 function, Expr argument) {
            super(argument, function.getFunctionSymbol().getSymbol());
            this.function = function;
        }

        @Override
        public NodeValue eval(NodeValue value, FunctionEnv environment) {
            var arguments = List.of(value);
            prepareCopy(arguments);
            return made(arguments, function.eval(value, environment));
        }

        @Override
        public NodeValue eval(NodeValue value) {
            return eval(value, null);
        }

        @Override
        public Expr copy(Expr argument) {
            return new Copy(function, argument);
        }
    }

    /** The same for a function with two arguments */
    private static final class CopyOfTwo extends ExprFunction2 {
        private final ExprFunction2 function;

        CopyOfTwo(ExprFunction2 function, Expr left, Expr right) {
            super(left, right, function.getFunctionSymbol().getSymbol());
            this.function = function;
        }

        @Override
        public NodeValue eval(NodeValue left, NodeValue right) {
            var arguments = List.of(left, right);
            prepareCopy(arguments);
            return made(arguments, function.eval(left, right));
        }

        @Override
        public Expr copy(Expr left, Expr right) {
            return new CopyOfTwo(function, left, right);
        }
    }

    private static final class Substring extends E_StrSubstring {
        Substring(ExprList arguments) {
            super(arguments.get(0), arguments.get(1), arguments.size() > 2 ? arguments.get(2) : null);
        }

        @Override
        public NodeValue eval(List<NodeValue> arguments) {
            prepareCopy(arguments);
            return made(arguments, super.eval(arguments));
        }

        @Override
        public Expr copy(ExprList arguments) {
            return new Substring(arguments);
        }
    }

    private static final class Regex extends E_Regex {
        Regex(ExprList arguments) {
            super(arguments.get(0), arguments.get(1), arguments.size() > 2 ? arguments.get(2) : null);
        }

        @Override
        public NodeValue eval(List<NodeValue> arguments) {
            requirePattern(arguments.get(1));
            var result = super.eval(arguments);
            QueryWatch.work().release();
            return result;
        }

        @Override
        public Expr copy(ExprList arguments) {
            return new Regex(arguments);
        }
    }

    /** Wait until there is memory for a regular expression that comes from a function. */
    private static void requirePattern(NodeValue pattern) {
        var text = text(pattern);
        QueryWatch.work().require(text == null ? 0 : (double) text.length() * PATTERN);
    }

    private static final class Typed extends E_StrDatatype {
        Typed(Expr text, Expr datatype) {
            super(text, datatype);
        }

        @Override
        public NodeValue eval(NodeValue text, NodeValue datatype) {
            if (datatype.isIRI() && NUMBERS.contains(datatype.asNode().getURI())) {
                requireNumber(text);
            }
            return super.eval(text, datatype);
        }

        @Override
        public Expr copy(Expr text, Expr datatype) {
            return new Typed(text, datatype);
        }
    }

    private static final class Encode extends E_StrEncodeForURI {
        Encode(Expr argument) {
            super(argument);
        }

        @Override
        public NodeValue eval(NodeValue value) {
            requireEncoded(value);
            return made(List.of(value), super.eval(value));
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
            requireTogether(arguments);
            return made(arguments, super.eval(arguments));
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
            return made(arguments, super.eval(arguments));
        }

        @Override
        public Expr copy(ExprList arguments) {
            return new Replace(arguments);
        }
    }

    private static void requireTogether(List<NodeValue> arguments) {
        long length = length(arguments);
        require(length);
        QueryWatch.work().prepare(length);
    }

    private static void requireEncoded(NodeValue value) {
        long length = length(value);
        if (length > QueryLimits.current().textSize() / ENCODED) {
            // Only for such a long text, the exact length is important.
            require(value.asString().chars().asLongStream().map(character -> character < 128 ? Character.isLetterOrDigit((int) character) ? 1 : 3 : ENCODED).sum());
        }
        QueryWatch.work().prepare(Math.min((double) length * ENCODED, QueryLimits.current().textSize()));
    }

    /** The upper limit for the result of a replacement: each place gets the replacement, and each reference in it can contain the longest group. */
    private static void requireReplaced(List<NodeValue> arguments) {
        requirePattern(arguments.get(1));
        long length = length(arguments.get(0));
        var replacement = arguments.get(2).asString();
        long references = replacement.chars().filter(character -> character == '$').count();
        double most = length + (length + 1.0) * (replacement.length() + (double) references * length);
        if (most <= QueryLimits.current().textSize()) {
            QueryWatch.work().prepare(most);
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
        QueryWatch.work().prepare(result);
    }

    /** A format can contain the width of a column, and it can use an argument many times. */
    private static void requireFormatted(List<NodeValue> arguments) {
        var format = arguments.getFirst().asString();
        double result = format.length();
        for (var conversion = CONVERSION.matcher(format); conversion.find(); ) {
            for (int number = 1; number <= conversion.groupCount(); number++) {
                result += conversion.group(number) == null ? 0 : Double.parseDouble(conversion.group(number));
            }
        }
        long longest = arguments.stream().skip(1).mapToLong(LimitedFunctions::length).max().orElse(0);
        result += (double) longest * format.chars().filter(character -> character == '%').count();
        require(result);
        QueryWatch.work().prepare(result);
    }

    private static void requireNormalized(List<NodeValue> arguments) {
        double result = (double) length(arguments.getFirst()) * NORMALIZED;
        require(result);
        QueryWatch.work().prepare(result);
    }

    /** Examines the arguments of a function that has an IRI. */
    interface Examination {
        void of(List<NodeValue> arguments);
    }

    /** The datatypes whose values are numbers with many digits */
    private static final Set<String> NUMBERS = Stream.of(XSDDatatype.XSDdecimal, XSDDatatype.XSDinteger, XSDDatatype.XSDlong, XSDDatatype.XSDint, XSDDatatype.XSDshort, XSDDatatype.XSDbyte,
            XSDDatatype.XSDnonPositiveInteger, XSDDatatype.XSDnegativeInteger, XSDDatatype.XSDnonNegativeInteger, XSDDatatype.XSDpositiveInteger, XSDDatatype.XSDunsignedLong,
            XSDDatatype.XSDunsignedInt, XSDDatatype.XSDunsignedShort, XSDDatatype.XSDunsignedByte).map(XSDDatatype::getURI).collect(Collectors.toUnmodifiableSet());

    /** The functions with an IRI that make texts, or numbers from texts. */
    static final Map<String, Examination> NAMED = named();

    private static Map<String, Examination> named() {
        var result = new HashMap<String, Examination>();
        for (var name : List.of("substring", "upper-case", "lower-case", "substring-before", "substring-after", "normalize-space", "format-number")) {
            result.put(XPATH + name, LimitedFunctions::prepareCopy);
        }
        for (var name : List.of("substr", "substring", "localname", "namespace")) {
            result.put(ARQ_FUNCTION + name, LimitedFunctions::prepareCopy);
        }
        result.put(XSDDatatype.XSDstring.getURI(), LimitedFunctions::prepareCopy);
        NUMBERS.forEach(name -> result.put(name, arguments -> arguments.forEach(LimitedFunctions::requireNumber)));
        result.put(XPATH + "concat", LimitedFunctions::requireTogether);
        result.put(XPATH + "replace", LimitedFunctions::requireReplaced);
        result.put(XPATH + "encode-for-uri", arguments -> requireEncoded(arguments.getFirst()));
        result.put(XPATH + "normalize-unicode", LimitedFunctions::requireNormalized);
        result.put(ARQ_FUNCTION + "strjoin", arguments -> {
            double length = length(arguments) + (double) length(arguments.getFirst()) * arguments.size();
            require(length);
            QueryWatch.work().prepare(length);
        });
        result.put(ARQ_FUNCTION + "sprintf", LimitedFunctions::requireFormatted);
        return Map.copyOf(result);
    }

    /** A function that examines its arguments first */
    static FunctionFactory limited(FunctionFactory original, Examination examination) {
        return name -> {
            var function = (FunctionBase) original.create(name);
            return new FunctionBase() {
                @Override
                public NodeValue exec(List<NodeValue> arguments) {
                    examination.of(arguments);
                    return made(arguments, function.exec(arguments));
                }

                @Override
                public void checkBuild(String uri, ExprList arguments) {
                    function.checkBuild(uri, arguments);
                }
            };
        };
    }

    /** The function fn:matches if a query calls it by a calculated name */
    static final class Matches extends FunctionBase {
        @Override
        public NodeValue exec(List<NodeValue> arguments) {
            requirePattern(arguments.get(1));
            var result = new E_Regex(arguments.get(0), arguments.get(1), arguments.size() > 2 ? arguments.get(2) : null).eval(arguments);
            QueryWatch.work().release();
            return result;
        }

        @Override
        public void checkBuild(String uri, ExprList arguments) {
            if (arguments.size() != 2 && arguments.size() != 3) {
                throw new ExprEvalException("fn:matches needs two or three arguments.");
            }
        }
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
        private double prepared;
        private boolean isFirst = true;

        Texts(Expr expression, String separator, boolean isDistinct) {
            super(expression, isDistinct);
            this.separator = separator == null ? " " : separator;
        }

        @Override
        protected void accumulate(NodeValue value, Binding row, FunctionEnv environment) {
            var next = value.asString();
            long added = (long) separator.length() + next.length();
            double length = (double) text.length() + added;
            require(length);
            if (length > prepared) {
                // The text grows in steps, and each step needs a copy.
                prepared = 2 * length;
                QueryWatch.work().prepare(prepared);
            }
            text.append(isFirst ? "" : separator).append(next);
            isFirst = false;
            QueryWatch.work().made(this, added);
        }

        @Override
        protected void accumulateError(Binding row, FunctionEnv environment) {
            // The group has no result then.
        }

        @Override
        protected NodeValue getAccValue() {
            QueryWatch.work().prepare(text.length());
            return made(List.of(), NodeValue.makeString(text.toString()));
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
                double length = (double) text.length() + next.length();
                require(length);
                QueryWatch.work().prepare(length);
                text.append(next);
            }
            var result = text.toString();
            QueryWatch.work().made(result, result.length());
            return IterLib.oneResult(row, Var.alloc(subject), NodeFactory.createLiteralString(result), context);
        }
    }

    /** The property apf:strSplit. Jena makes all parts before it uses the first one. */
    static final class Split extends strSplit {
        @Override
        public QueryIterator execEvaluated(Binding row, Node subject, Node predicate, PropFuncArg object, ExecutionContext context) {
            var work = QueryWatch.work();
            long length = object.getArg(0).isLiteral() ? object.getArg(0).getLiteralLexicalForm().length() : 0;
            work.require((double) length * PART);
            if (object.getArg(1).isLiteral()) {
                work.require((double) object.getArg(1).getLiteralLexicalForm().length() * PATTERN);
            }
            var parts = super.execEvaluated(row, subject, predicate, object, context);
            work.made(parts, length * PART / 2);
            return parts;
        }
    }
}
