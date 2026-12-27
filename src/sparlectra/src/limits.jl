# Compares the result of a power flow with the limits in the data.
# [impl->dsn~sparlectra-limits~1]
module Limits

using ..Grid
using ..Grid: flag, objects_of
using ..PowerFlow
using ..PowerFlow: flow
using SparlectraAdapters.CGMESImporter: CGMESStore, CIMObject

export Checks, Violation, checks_of, equipment_name, violations_of, largest_loading, loadings

"The answer must stay small, because a calculation can have hundreds of times."
const MAXIMUM = 50
const KINDS = ("OVERLOAD", "HIGH_VOLTAGE", "LOW_VOLTAGE")

"The seconds tell how long the equipment permits this value, or nothing if the data has no limits for a short time."
struct Violation
    object::String
    name::String
    kind::String
    value::Float64
    limit::Float64
    unit::String
    percent::Float64
    permittedSeconds::Union{Nothing,Int}
end

"The limits for one end of an element"
struct EndLimit
    object::String
    name::String
    node::Int
    branch::Int
    side::Symbol
    unit::String
    permanent::Float64
    "The limits for a short time: the value and the seconds"
    temporary::Vector{Tuple{Float64,Int}}
end

struct NodeLimit
    object::String
    name::String
    node::Int
    nominal::Float64
    low::Float64
    high::Float64
end

struct Checks
    ends::Vector{EndLimit}
    nodes::Vector{NodeLimit}
    nominal::Vector{Float64}
end

const UNITS = (:CurrentLimit => "A", :ActivePowerLimit => "MW", :ApparentPowerLimit => "MVA")

"A SSH model can change the value of the equipment model."
value_of(limit::CIMObject) = something(number(limit, :value), number(limit, :normalValue), NaN)

"The kind of a limit has a different name in CGMES 2.4 and in CGMES 3.0."
function kind_of(store::CGMESStore, limit::CIMObject)
    type = get(store.objects, get(limit.refs, :OperationalLimitType, ""), nothing)
    type === nothing && return "", nothing
    kind = last(split(get(type.attrs, :kind, get(type.attrs, :limitType, "")), '.'))
    seconds = number(type, :acceptableDuration)
    isempty(kind) && (kind = flag(type, :isInfiniteDuration, false) ? "patl" : "tatl")
    return kind, seconds
end

equipment_name(object::CIMObject) = get(object.attrs, :name, object.mrid)

"The limits do not change during a calculation. Thus the module searches them only one time for each network."
function checks_of(network::Network)
    imported = network.imported
    store = imported.store
    nominal = [node.comp.cVN for node in imported.net.nodeVec]
    limits = Dict{String,Vector{CIMObject}}()
    for class in (first.(UNITS)..., :VoltageLimit), limit in objects_of(store, class)
        push!(get!(Vector{CIMObject}, limits, get(limit.refs, :OperationalLimitSet, "")), limit)
    end
    ends = EndLimit[]
    voltages = Dict{String,Tuple{Float64,Float64}}()
    narrow!(level, low, high) = (old = get(voltages, level, (-Inf, Inf)); voltages[level] = (max(old[1], low), min(old[2], high)))
    for set in objects_of(store, :OperationalLimitSet)
        own = get(limits, set.mrid, nothing)
        own === nothing && continue
        terminal = get(set.refs, :Terminal, nothing)
        terminals = terminal === nothing ? [item.mrid for item in get(imported.topo.terminals, get(set.refs, :Equipment, ""), CIMObject[])] : [terminal]
        for mrid in terminals
            haskey(store.objects, mrid) || continue
            add_ends!(ends, network, store.objects[mrid], own)
            level = level_of(store, store.objects[mrid])
            level === nothing && continue
            for limit in own
                limit.class === :VoltageLimit || continue
                kind, _ = kind_of(store, limit)
                kind == "highVoltage" ? narrow!(level, -Inf, value_of(limit)) : kind == "lowVoltage" && narrow!(level, value_of(limit), Inf)
            end
        end
    end
    for level in objects_of(store, :VoltageLevel)
        low, high = number(level, :lowVoltageLimit), number(level, :highVoltageLimit)
        low === high === nothing || narrow!(level.mrid, something(low, -Inf), something(high, Inf))
    end
    return Checks(ends, nodes_of(network, voltages, nominal), nominal)
end

function add_ends!(ends::Vector{EndLimit}, network::Network, terminal::CIMObject, limits::Vector{CIMObject})
    store = network.imported.store
    haskey(network.imported.branch_side_of_terminal, terminal.mrid) || return
    place, side = network.imported.branch_side_of_terminal[terminal.mrid]
    branch = network.imported.net.branchVec[place]
    equipment = store.objects[terminal.refs[:ConductingEquipment]]
    for (class, unit) in UNITS
        permanent = NaN
        temporary = Tuple{Float64,Int}[]
        for limit in limits
            limit.class === class || continue
            kind, seconds = kind_of(store, limit)
            if kind == "patl"
                permanent = isnan(permanent) ? value_of(limit) : min(permanent, value_of(limit))
            elseif kind == "tatl" && seconds !== nothing
                push!(temporary, (value_of(limit), round(Int, seconds)))
            end
        end
        permanent > 0 || continue
        # A limit for a short time below the permanent one is an error in the data.
        filter!(item -> item[1] > permanent, temporary)
        push!(ends, EndLimit(equipment.mrid, equipment_name(equipment), side === :from ? branch.fromBus : branch.toBus, place, side, unit, permanent, temporary))
    end
end

function level_of(store::CGMESStore, terminal::CIMObject)
    node = get(store.objects, get(terminal.refs, :TopologicalNode, ""), nothing)
    node === nothing && return nothing
    container = get(store.objects, get(node.refs, :ConnectivityNodeContainer, ""), nothing)
    return container !== nothing && container.class === :VoltageLevel ? container.mrid : nothing
end

function nodes_of(network::Network, voltages, nominal::Vector{Float64})
    imported = network.imported
    store = imported.store
    result = NodeLimit[]
    for node in objects_of(store, :TopologicalNode)
        level = get(node.refs, :ConnectivityNodeContainer, "")
        place = get(imported.net.busDict, get(imported.topo.bus_name, node.mrid, ""), 0)
        (place == 0 || !haskey(voltages, level)) && continue
        push!(result, NodeLimit(level, level_name(store, level), place, nominal[place], voltages[level]...))
    end
    return result
end

"A person knows the names of the substation and of the voltage level."
function level_name(store::CGMESStore, mrid::String)
    level = store.objects[mrid]
    station = get(store.objects, get(level.refs, :Substation, ""), nothing)
    return station === nothing ? equipment_name(level) : string(equipment_name(station), ", ", equipment_name(level))
end

"The value of each limit in its unit"
function loadings(checks::Checks, state::State)
    return map(checks.ends) do item
        power = flow(state, item.branch, item.side)
        item.unit == "MW" && return abs(real(power))
        item.unit == "MVA" && return abs(power)
        voltage = abs(state.voltages[item.node]) * checks.nominal[item.node]
        return voltage > 0 ? 1000 * abs(power) / (sqrt(3) * voltage) : 0.0
    end
end

"The highest loading in percent, or nothing if no element has a limit"
largest_loading(checks::Checks, values::Vector{Float64}) = isempty(values) ? nothing : maximum(100 .* values ./ (item.permanent for item in checks.ends))

"A temporary limit is the highest value that is permitted for its duration."
permitted_seconds(limits, value) = isempty(limits) ? nothing : maximum((seconds for (limit, seconds) in limits if value <= limit); init = 0)

"""
All violations: overloads before voltages, and the largest ones first. An object with many ends or nodes has only its worst value.
With the values before an outage, the result does not contain violations that were not more than 10 % smaller before it.
"""
function violations_of(checks::Checks, state::State, values::Vector{Float64}; before = nothing)
    worst = Dict{Tuple{String,String},Violation}()
    function add!(object, name, kind, value, limit, unit, seconds)
        item = Violation(identifier(object), name, kind, round(value; digits = 2), round(limit; digits = 2), unit, round(100 * value / limit; digits = 1), seconds)
        old = get(worst, (object, kind), nothing)
        (old === nothing || abs(item.percent - 100) > abs(old.percent - 100)) && (worst[(object, kind)] = item)
    end
    for (place, item) in enumerate(checks.ends)
        value = values[place]
        value > item.permanent || continue
        before !== nothing && before.values[place] > item.permanent && value <= 1.1 * before.values[place] && continue
        add!(item.object, item.name, "OVERLOAD", value, item.permanent, item.unit, permitted_seconds(item.temporary, value))
    end
    for item in checks.nodes
        value = abs(state.voltages[item.node]) * item.nominal
        value > 0 || continue
        old = before === nothing ? NaN : abs(before.state.voltages[item.node]) * item.nominal
        value > item.high && !(old > item.high) && add!(item.object, item.name, "HIGH_VOLTAGE", value, item.high, "kV", nothing)
        value < item.low && !(0 < old < item.low) && add!(item.object, item.name, "LOW_VOLTAGE", value, item.low, "kV", nothing)
    end
    return sort!(collect(values_of(worst)); by = item -> (findfirst(==(item.kind), KINDS), -abs(item.percent - 100), item.name))
end

values_of(dictionary) = Base.values(dictionary)

end
