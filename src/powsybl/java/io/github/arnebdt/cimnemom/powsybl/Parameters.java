package io.github.arnebdt.cimnemom.powsybl;

import com.powsybl.commons.parameters.ParameterType;
import com.powsybl.loadflow.LoadFlowParameters;
import com.powsybl.loadflow.LoadFlowParameters.BalanceType;
import com.powsybl.loadflow.LoadFlowParameters.ComponentMode;
import com.powsybl.loadflow.LoadFlowParameters.VoltageInitMode;
import com.powsybl.openloadflow.OpenLoadFlowParameters;
import com.powsybl.openloadflow.OpenLoadFlowProvider;
import io.github.arnebdt.cimnemom.version.VersionException;
import io.github.arnebdt.cimnemom.version.VersionException.Code;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.BiConsumer;
import java.util.stream.Collectors;

/** The parameters of a calculation: their description, their examination, and their effect in PowSyBl. */
// [impl->dsn~powsybl-parameters~3]
final class Parameters {

    enum Type { BOOLEAN, INTEGER, NUMBER, TEXT, LIST }

    /**
     * The description of one parameter. A client makes a form from it.
     *
     * @param initial  the value if the request does not contain the parameter
     * @param values   the permitted values, or null
     * @param advanced true if most users do not need it
     * @param function the only function that uses this parameter, or null for all functions
     */
    record Parameter(String name, String title, String description, String group, Type type, String initial, List<String> values, boolean advanced, Calculations.Function function) {
    }

    private record Common(Parameter parameter, BiConsumer<LoadFlowParameters, String> set) {
    }

    static final String START = "voltageInitMode";
    /** The module selects the start values. */
    static final String AUTOMATIC = "AUTOMATIC";

    /** Which elements can fail. */
    private static final Parameter OUTAGE_KINDS = new Parameter("outageKinds", "Elements that can fail", "The module examines the outage of each of these elements that is in operation.", "Outages", Type.LIST,
            String.join(",", names(Outages.Kind.values())), names(Outages.Kind.values()), false, Calculations.Function.OUTAGES);
    private static final Parameter OUTAGE_VOLTAGE = new Parameter("outageMinNominalVoltage", "Lowest nominal voltage (kV)", "Elements with a lower nominal voltage do not fail. Use this in a large grid.",
            "Outages", Type.NUMBER, "0", null, false, Calculations.Function.OUTAGES);
    private static final Parameter OUTAGE_QUICK = new Parameter("outageQuick", "Quick calculation", "A generator at its reactive limit keeps this state after an outage. This needs a third of the time. "
            + "In a grid with a high load, some results are then not exact.", "Outages", Type.BOOLEAN, "false", null, false, Calculations.Function.OUTAGES);

    private static final Parameter CAPACITY_KIND = new Parameter("capacityKind", "New connection", "LOAD takes power from the grid. GENERATION supplies power, for example from a solar plant.",
            "Capacity", Type.TEXT, "LOAD", List.of("LOAD", "GENERATION"), false, Calculations.Function.CAPACITY);
    private static final Parameter CAPACITY_MAXIMUM = new Parameter("capacityMaximum", "Largest power (MW)", "The module does not examine more power than this at one place.",
            "Capacity", Type.NUMBER, "500", null, false, Calculations.Function.CAPACITY);
    private static final Parameter CAPACITY_FACTOR = new Parameter("capacityPowerFactor", "Power factor", "The active power divided by the apparent power. With the value 1, the new connection has no reactive power. With a smaller value, a new load takes reactive power, and a new generation supplies it.",
            "Capacity", Type.NUMBER, "1", null, false, Calculations.Function.CAPACITY);
    private static final Parameter CAPACITY_LOWEST = new Parameter("capacityMinNominalVoltage", "Lowest nominal voltage (kV)", "The module does not examine places with a lower nominal voltage.",
            "Capacity", Type.NUMBER, "0", null, false, Calculations.Function.CAPACITY);
    private static final Parameter CAPACITY_HIGHEST = new Parameter("capacityMaxNominalVoltage", "Highest nominal voltage (kV)", "The module does not examine places with a higher nominal voltage.",
            "Capacity", Type.NUMBER, "2000", null, false, Calculations.Function.CAPACITY);

    /** These parameters write files, or the module itself controls them. */
    private static final Set<String> HIDDEN = Set.of("debugDir", "reportedFeatures", "networkCacheEnabled", "networkCacheScope", "networkVariantPoolSize",
            "actionableSwitchesIds", "actionableTransformersIds", "alwaysUpdateNetwork");

    private static final Map<String, Common> COMMON = common();
    private static final Map<String, Parameter> ALL = all();

    private Parameters() {
    }

    private static Map<String, Common> common() {
        var result = new LinkedHashMap<String, Common>();
        var modes = new ArrayList<String>(List.of(AUTOMATIC));
        Arrays.stream(VoltageInitMode.values()).map(Enum::name).forEach(modes::add);
        add(result, START, "Start values", "AUTOMATIC continues from the last calculation in memory. If there is none, or if this fails, it starts with a DC power flow.",
                "Start", Type.TEXT, AUTOMATIC, modes, (all, value) -> all.setVoltageInitMode(value.equals(AUTOMATIC) ? VoltageInitMode.DC_VALUES : VoltageInitMode.valueOf(value)));
        flag(result, "distributedSlack", "Distribute the imbalance", "More than one generator or load compensates the difference between generation and load.", "Balance", true, LoadFlowParameters::setDistributedSlack);
        add(result, "balanceType", "Distribution key", "The size that controls how much each generator or load compensates.", "Balance", Type.TEXT,
                BalanceType.PROPORTIONAL_TO_GENERATION_P_MAX.name(), names(BalanceType.values()), (all, value) -> all.setBalanceType(BalanceType.valueOf(value)));
        flag(result, "useReactiveLimits", "Reactive power limits of generators", "A generator at its limit does not control the voltage.", "Control", true, LoadFlowParameters::setUseReactiveLimits);
        flag(result, "transformerVoltageControlOn", "Voltage control of transformers", "Tap changers control the voltage.", "Control", false, LoadFlowParameters::setTransformerVoltageControlOn);
        flag(result, "shuntCompensatorVoltageControlOn", "Voltage control of shunt compensators", "Shunt compensators control the voltage.", "Control", false,
                LoadFlowParameters::setShuntCompensatorVoltageControlOn);
        flag(result, "phaseShifterRegulationOn", "Control of phase shifters", "Phase tap changers control the active power.", "Control", false, LoadFlowParameters::setPhaseShifterRegulationOn);
        flag(result, "hvdcAcEmulation", "HVDC lines operate like AC lines", "The power of an HVDC line depends on the angles, if the line has this type of control.", "Control", true, LoadFlowParameters::setHvdcAcEmulation);
        add(result, "componentMode", "Parts of the grid", "Calculate the largest connected part, or all parts.", "Grid", Type.TEXT, ComponentMode.MAIN_CONNECTED.name(),
                names(ComponentMode.values()), (all, value) -> all.setComponentMode(ComponentMode.valueOf(value)));
        flag(result, "twtSplitShuntAdmittance", "Divide the admittance of transformers", "One half of the shunt admittance is at each side of a transformer.", "Grid", false, LoadFlowParameters::setTwtSplitShuntAdmittance);
        return result;
    }

    private static List<String> names(Enum<?>[] values) {
        return Arrays.stream(values).map(Enum::name).toList();
    }

    private static void flag(Map<String, Common> result, String name, String title, String description, String group, boolean initial, BiConsumer<LoadFlowParameters, Boolean> set) {
        add(result, name, title, description, group, Type.BOOLEAN, String.valueOf(initial), null, (all, value) -> set.accept(all, Boolean.valueOf(value)));
    }

    private static void add(Map<String, Common> result, String name, String title, String description, String group, Type type, String initial, List<String> values,
                            BiConsumer<LoadFlowParameters, String> set) {
        result.put(name, new Common(new Parameter(name, title, description, group, type, initial, values, false, null), set));
    }

    private static Map<String, Parameter> all() {
        var result = new LinkedHashMap<String, Parameter>();
        COMMON.forEach((name, common) -> result.put(name, common.parameter()));
        List.of(OUTAGE_KINDS, OUTAGE_VOLTAGE, OUTAGE_QUICK, CAPACITY_KIND, CAPACITY_MAXIMUM, CAPACITY_FACTOR, CAPACITY_LOWEST, CAPACITY_HIGHEST).forEach(item -> result.put(item.name(), item));
        for (var item : new OpenLoadFlowProvider().getSpecificParameters()) {
            if (!HIDDEN.contains(item.getName())) {
                var initial = item.getDefaultValue();
                result.put(item.getName(), new Parameter(item.getName(), item.getDescription(), null, item.getCategoryKey().replaceAll("(?<=[a-z])(?=[A-Z])", " "),
                        type(item.getType()), initial == null ? "" : initial instanceof List<?> list ? String.join(",", list.stream().map(String::valueOf).toList()) : initial.toString(),
                        item.getPossibleValues() == null ? null : item.getPossibleValues().stream().map(String::valueOf).toList(), true, null));
            }
        }
        return result;
    }

    private static Type type(ParameterType type) {
        return type == ParameterType.BOOLEAN ? Type.BOOLEAN : type == ParameterType.INTEGER ? Type.INTEGER : type == ParameterType.DOUBLE ? Type.NUMBER
                : type == ParameterType.STRING_LIST ? Type.LIST : Type.TEXT;
    }

    static List<Parameter> descriptions() {
        return List.copyOf(ALL.values());
    }

    /** Examine the parameters of a request, and remove those with the usual value. */
    static Map<String, String> examine(Map<String, String> values) {
        var result = new TreeMap<String, String>();
        values.forEach((name, value) -> {
            var parameter = ALL.get(name);
            if (parameter == null) {
                throw new VersionException(Code.INVALID, "There is no parameter " + name + ".");
            }
            if (value == null || !isValid(parameter, value)) {
                throw new VersionException(Code.INVALID, "The value of the parameter " + name + " is not correct: " + value
                        + (parameter.values() == null ? ". The type is " + parameter.type() + "." : ". Permitted: " + String.join(", ", parameter.values())));
            }
            if (!value.equals(parameter.initial())) {
                result.put(name, value);
            }
        });
        return result;
    }

    private static boolean isValid(Parameter parameter, String value) {
        if (value.isEmpty()) {
            return parameter.initial().isEmpty() || parameter.type() == Type.LIST;
        }
        try {
            return switch (parameter.type()) {
                case BOOLEAN -> value.equals("true") || value.equals("false");
                case INTEGER -> Integer.parseInt(value) >= 0;
                case NUMBER -> Double.isFinite(Double.parseDouble(value));
                case TEXT -> parameter.values() == null || parameter.values().contains(value);
                case LIST -> parameter.values() == null || parameter.values().containsAll(List.of(value.split(",")));
            };
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** @param values the result of {@link #examine} */
    static LoadFlowParameters of(Map<String, String> values) {
        var result = new LoadFlowParameters();
        COMMON.forEach((name, common) -> common.set().accept(result, values.getOrDefault(name, common.parameter().initial())));
        var specific = new LinkedHashMap<String, String>();
        values.forEach((name, value) -> {
            if (ALL.get(name).function() == null && !COMMON.containsKey(name)) {
                specific.put(name, value);
            }
        });
        OpenLoadFlowParameters.create(result).update(specific).setNetworkCacheEnabled(true);
        return result;
    }

    static Outages.Options outages(Map<String, String> values) {
        var kinds = Arrays.stream(values.getOrDefault(OUTAGE_KINDS.name(), OUTAGE_KINDS.initial()).split(",")).filter(name -> !name.isEmpty()).map(Outages.Kind::valueOf).collect(Collectors.toSet());
        return new Outages.Options(kinds, Double.parseDouble(values.getOrDefault(OUTAGE_VOLTAGE.name(), OUTAGE_VOLTAGE.initial())),
                Boolean.parseBoolean(values.getOrDefault(OUTAGE_QUICK.name(), OUTAGE_QUICK.initial())));
    }

    static Capacities.Options capacities(Map<String, String> values) {
        double maximum = number(values, CAPACITY_MAXIMUM);
        double factor = number(values, CAPACITY_FACTOR);
        if (!(maximum > 0)) {
            throw new VersionException(Code.INVALID, "The largest power must be more than 0.");
        }
        if (!(factor > 0 && factor <= 1)) {
            throw new VersionException(Code.INVALID, "The power factor must be more than 0, and not more than 1.");
        }
        return new Capacities.Options(values.getOrDefault(CAPACITY_KIND.name(), CAPACITY_KIND.initial()).equals("GENERATION"), maximum, factor, number(values, CAPACITY_LOWEST),
                number(values, CAPACITY_HIGHEST));
    }

    private static double number(Map<String, String> values, Parameter parameter) {
        return Double.parseDouble(values.getOrDefault(parameter.name(), parameter.initial()));
    }

    /** Only these keys need the extension of the loads that stops the fast repetition of a calculation. */
    static boolean needsLoadDetails(LoadFlowParameters parameters) {
        return parameters.getBalanceType() == BalanceType.PROPORTIONAL_TO_CONFORM_LOAD;
    }
}
