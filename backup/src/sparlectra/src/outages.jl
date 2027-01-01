# Examines what happens if one element of the grid fails (N-1).
# [impl->dsn~sparlectra-outages~2]
module Outages

using ..Grid
using ..Grid: objects_of
using ..Limits
using ..Parameters: Options
using ..PowerFlow
using ..PowerFlow: open!, parts_of
import Sparlectra
using Sparlectra: Net

export Outage, elements_of, examine_outages

"The powers are in MW. The count is the number of all violated limits, and the list contains only the largest ones."
struct Outage
    object::String
    name::String
    kind::String
    status::String
    lostLoad::Float64
    lostGeneration::Float64
    count::Int
    violations::Vector{Violation}
end

is_problem(outage::Outage) = outage.status == "NO_SOLUTION" || outage.count > 0 || outage.lostLoad > 0
loading(outage::Outage) = maximum((item.percent for item in outage.violations if item.kind == "OVERLOAD"); init = 0.0)

"An element that can fail: its branches, or its place in the list of the generators and loads"
struct Element
    object::String
    name::String
    kind::String
    branches::Vector{Int}
    unit::Int
end

"The elements in operation. An element without a connection cannot fail."
function elements_of(network::Network, options::Options)
    imported = network.imported
    net, store = imported.net, imported.store
    dead = Set(net.isoNodes)
    is_live(node) = !(node in dead)
    voltage(node) = net.nodeVec[node].comp.cVN
    # The parts of a transformer with three windings belong to one element.
    branches = Dict{String,Vector{Int}}()
    result = Element[]
    for (mrid, (kind, place)) in imported.element_by_mrid
        object = get(store.objects, mrid, nothing)
        object === nothing && continue
        if kind in (:branch, :transformer)
            equipment = object.class === :PowerTransformerEnd ? object.refs[:PowerTransformer] : mrid
            push!(get!(Vector{Int}, branches, equipment), place)
        elseif kind in (:generator, :external_grid) && object.class !== :EquivalentInjection && object.class !== :StaticVarCompensator && "GENERATOR" in options.kinds
            node = Int(net.prosumpsVec[place].comp.cFrom_bus)
            is_live(node) && voltage(node) >= options.voltage && push!(result, Element(mrid, equipment_name(object), "GENERATOR", Int[], place))
        end
    end
    for (mrid, places) in branches
        kind = store.objects[mrid].class === :PowerTransformer ? "TRANSFORMER" : "LINE"
        kind in options.kinds || continue
        closed = filter(place -> Sparlectra.branch_terminal_state(net.branchVec[place]) === :closed && is_live(net.branchVec[place].fromBus), places)
        ends = [node for place in closed for node in (net.branchVec[place].fromBus, net.branchVec[place].toBus)]
        length(closed) >= min(2, length(places)) && any(node -> voltage(node) >= options.voltage, ends) || continue
        push!(result, Element(mrid, equipment_name(store.objects[mrid]), kind, places, 0))
    end
    return sort!(result; by = element -> (element.kind, element.name, element.object))
end

"A load or a generator, with its power in MW in the grid without an outage"
struct Unit
    place::Int
    node::Int
    power::Float64
    is_generator::Bool
end

"The exchange with other grids is not a load and not a generator."
function units_of(network::Network)
    net, store = network.imported.net, network.imported.store
    is_exchange(mrid) = haskey(store.objects, mrid) && store.objects[mrid].class === :EquivalentInjection
    exchange = Set(place for (mrid, (kind, place)) in network.imported.element_by_mrid if kind in (:load, :generator, :external_grid) && is_exchange(mrid))
    # Only the generators get a result, which contains their part of the imbalance.
    power(unit) = something(Sparlectra.isGenerator(unit) ? unit.pRes : nothing, unit.pVal, 0.0)
    return [Unit(place, unit.comp.cFrom_bus, power(unit), Sparlectra.isGenerator(unit)) for (place, unit) in enumerate(net.prosumpsVec) if !(place in exchange)]
end

"The load and the generation in MW at the nodes that lost their voltage, without the element that fails"
function lost(units::Vector{Unit}, before::Net, after::Net, failed::Int)
    dead(net) = setdiff(Set(net.isoNodes), keys(Sparlectra._linkFedIsolatedBuses(net)))
    nodes = setdiff(dead(after), dead(before))
    power(is_generator) = max(0.0, round(sum(unit -> unit.power, (unit for unit in units if unit.node in nodes && unit.is_generator == is_generator && unit.place != failed); init = 0.0); digits = 1))
    return power(false), power(true)
end

"""
Calculate each outage, with many threads. The network must contain the solution without an outage.
The function `progress` gets the number of complete outages. An exception from it stops the calculation.
The report contains the worst outages, and the largest violations of each one.
"""
function examine_outages(network::Network, checks::Checks, options::Options, base::State, progress, threads::Int; max_outages::Int = 1000, max_outage_violations::Int = 10)
    elements = elements_of(network, options)
    before = (values = loadings(checks, base), state = base, parts = last(parts_of(network.imported.net)))
    units = units_of(network)
    results = Vector{Outage}(undef, length(elements))
    next = Threads.Atomic{Int}(1)
    done = Threads.Atomic{Int}(0)
    storage = task_local_storage(:sparlectra_abort_token)
    # A copy of a network must not start in two threads at the same time, because it contains objects of a native library.
    cases = [deepcopy(network.case) for _ in 1:min(threads, length(elements))]
    try
        @sync for case in cases
            Threads.@spawn begin
                task_local_storage(:sparlectra_abort_token, storage)
                while (place = Threads.atomic_add!(next, 1)) <= length(elements)
                    results[place] = examine_outage(elements[place], case, checks, options, before, units, max_outage_violations)
                    progress(Threads.atomic_add!(done, 1) + 1, length(elements))
                end
            end
        end
    catch error
        # The error of a thread is in the list of the errors. All threads have the same reason if somebody stopped the calculation.
        throw(first_cause(error))
    end
    problems = sort!(filter(is_problem, results); by = item -> (item.status == "SOLVED", -loading(item), -item.lostLoad, -item.count, item.name))
    amount(condition) = string(count(condition, problems))
    return problems[1:min(end, max_outages)], [
        ("Examined outages", string(length(results)), nothing),
        ("Outages with a problem", string(length(problems)), nothing),
        ("Outages without a solution", amount(item -> item.status == "NO_SOLUTION"), nothing),
        ("Outages with violated limits", amount(item -> item.count > 0), nothing),
        ("Outages with lost load", amount(item -> item.lostLoad > 0), nothing),
    ]
end

first_cause(error) = error isa CompositeException ? first_cause(first(error.exceptions)) : error isa TaskFailedException ? first_cause(error.task.exception) : error

function examine_outage(element::Element, base::Case, checks::Checks, options::Options, before, units::Vector{Unit}, most::Int)
    case = deepcopy(base)
    net = case.net
    foreach(place -> open!(net.branchVec[place]), element.branches)
    element.unit == 0 || remove_unit!(case, element.unit)
    # The voltages of the grid without an outage are near the result. If there is no solution, the module tries neutral values.
    iterations = solve!(case, options; starts = (:previous => false, :dc => false, :flat => true), before = before.parts)
    load, generation = lost(units, base.net, net, element.unit)
    solved = iterations !== nothing
    violations = Violation[]
    if solved
        after = state(net)
        violations = violations_of(checks, after, loadings(checks, after); before)
    end
    return Outage(identifier(element.object), element.name, element.kind, solved ? "SOLVED" : "NO_SOLUTION", load, generation,
        length(violations), violations[1:min(end, most)])
end

"Sparlectra keeps the sums of each node. Thus they must change together with the list."
function remove_unit!(case::Case, place::Int)
    net = case.net
    unit = net.prosumpsVec[place]
    foreach(control -> filter!(other -> other !== unit, control.units), case.controls)
    filter!(control -> !isempty(control.units), case.controls)
    node = Int(unit.comp.cFrom_bus)
    deleteat!(net.prosumpsVec, place)
    others = [unit for unit in net.prosumpsVec if Sparlectra.isGenerator(unit) && unit.comp.cFrom_bus == node]
    net.nodeVec[node]._pƩGen = sum(unit -> something(unit.pVal, 0.0), others; init = 0.0)
    net.nodeVec[node]._qƩGen = sum(unit -> something(unit.qVal, 0.0), others; init = 0.0)
    Sparlectra.refreshBusTypesFromProsumers!(net)
    Sparlectra.buildQLimits!(net)
end

end
