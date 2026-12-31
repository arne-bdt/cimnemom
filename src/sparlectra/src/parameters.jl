# The parameters of a calculation. A client makes a form from their descriptions.
# [impl->dsn~calculation-module-interface~11]
module Parameters

using ..Grid: Problem

export DESCRIPTIONS, Options, examine, options

"The function is the only one that uses the parameter, or nothing for all functions."
struct Parameter
    name::String
    title::String
    description::String
    group::String
    type::String
    initial::String
    values::Union{Nothing,Vector{String}}
    advanced::Bool
    var"function"::Union{Nothing,String}
end

const KEYS = Dict(
    "PROPORTIONAL_TO_GENERATION_P_MAX" => :pmax_weighted,
    "PROPORTIONAL_TO_GENERATION_P" => :pg_weighted,
    "PROPORTIONAL_TO_GENERATION_REMAINING_MARGIN" => :headroom_weighted,
    "PROPORTIONAL_TO_GENERATION_PARTICIPATION_FACTOR" => :imported,
)
const KINDS = ["LINE", "TRANSFORMER", "GENERATOR"]

flag(name, title, description, group, initial, advanced = false) = Parameter(name, title, description, group, "BOOLEAN", string(initial), nothing, advanced, nothing)

"The names and the usual values are the same as in the PowSyBl module if the meaning is the same. Thus a user can compare the results."
const DESCRIPTIONS = [
    flag("distributedSlack", "Distribute the imbalance", "More than one generator compensates the difference between generation and load.", "Balance", true),
    Parameter("balanceType", "Distribution key", "The size that controls how much each generator compensates.", "Balance", "TEXT", "PROPORTIONAL_TO_GENERATION_P_MAX", sort!(collect(keys(KEYS))), false, nothing),
    flag("useReactiveLimits", "Reactive power limits of generators", "A generator at its limit does not control the voltage.", "Control", true),
    flag("remoteVoltageControlOn", "Remote voltage control of generators", "A generator can control the voltage at a different node.", "Control", true),
    flag("tapChangerControlOn", "Control of tap changers", "Ratio tap changers control the voltage, and phase tap changers control the active power.", "Control", false),
    flag("shuntCompensatorVoltageControlOn", "Voltage control of shunt compensators", "Shunt compensators control the voltage.", "Control", false),
    Parameter("maxIterations", "Most iterations", "The calculation has no solution if it needs more iterations.", "Solver", "INTEGER", "60", nothing, true, nothing),
    Parameter("maxMismatch", "Largest mismatch (MW, Mvar)", "The calculation is complete if the balance of each node is better than this value.", "Solver", "NUMBER", "0.0001", nothing, true, nothing),
    Parameter("outageKinds", "Elements that can fail", "The module examines the outage of each of these elements that is in operation.", "Outages", "LIST", join(KINDS, ","), KINDS, false, "OUTAGES"),
    Parameter("outageMinNominalVoltage", "Lowest nominal voltage (kV)", "Elements with a lower nominal voltage do not fail. Use this in a large grid.", "Outages", "NUMBER", "0", nothing, false, "OUTAGES"),
]
const NAMES = Dict(item.name => item for item in DESCRIPTIONS)

function is_valid(parameter::Parameter, value::String)
    type = parameter.type
    type == "BOOLEAN" && return value in ("true", "false")
    type == "INTEGER" && return something(tryparse(Int32, value), Int32(-1)) > 0
    type == "NUMBER" && return (number = tryparse(Float64, value); number !== nothing && isfinite(number) && number >= 0)
    type == "TEXT" && return value in parameter.values
    return issubset(split(value, ','; keepempty = false), parameter.values)
end

"Examine the parameters of a request."
function examine(values::AbstractDict)
    for (name, value) in values
        parameter = get(NAMES, name, nothing)
        parameter === nothing && throw(Problem("There is no parameter $name."))
        if !(value isa String && is_valid(parameter, value))
            reason = parameter.values === nothing ? "The type is $(parameter.type)." : "Permitted: " * join(parameter.values, ", ")
            throw(Problem("The value of the parameter $name is not correct: $value. $reason"))
        end
    end
    return Dict{String,String}(values)
end

struct Options
    is_distributed::Bool
    key::Symbol
    has_reactive_limits::Bool
    has_remote_control::Bool
    has_tap_control::Bool
    has_shunt_control::Bool
    iterations::Int
    mismatch::Float64
    kinds::Set{String}
    voltage::Float64
    "The limits for the repetitions of a power flow"
    passes::Int
    control_steps::Int
end

function options(values::Dict{String,String}; passes::Int = 40, control_steps::Int = 20)
    text(name) = get(values, name, NAMES[name].initial)
    is_on(name) = text(name) == "true"
    return Options(is_on("distributedSlack"), KEYS[text("balanceType")], is_on("useReactiveLimits"), is_on("remoteVoltageControlOn"), is_on("tapChangerControlOn"),
        is_on("shuntCompensatorVoltageControlOn"), parse(Int, text("maxIterations")), parse(Float64, text("maxMismatch")),
        Set(String.(split(text("outageKinds"), ','; keepempty = false))), parse(Float64, text("outageMinNominalVoltage")), passes, control_steps)
end

end
