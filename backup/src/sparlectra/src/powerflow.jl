# Makes the network of Sparlectra, and calculates its power flow.
module PowerFlow

using ..Grid
using ..Grid: flag, objects_of
using ..Parameters: Options
import Sparlectra
using Sparlectra: ControlConfig, DistributedSlackConfig, Net, PowerFlowConfig, PowerTransformerControl, ProSumer, QLimitConfig, StartModeConfig, find_trafo_branch, tap_controllers
using SparlectraAdapters.CGMESImporter: CGMESImportResult, CGMESStore, CIMObject, importCGMES

export Case, Network, State, import_network, number, solve!, state, wrong_taps, wrong_voltages

"""
The control of a voltage by the generators at one node. The node with this voltage can be a different one.
`value` is in per unit. `side` tells if the generators are at a limit: `:none`, `:high` or `:low`.
"""
mutable struct Control
    const units::Vector{ProSumer}
    const node::Int
    const target::Int
    const value::Float64
    side::Symbol
    "The voltages at the node and at the target in the last pass, or 0"
    last::Tuple{Float64,Float64}
end

"The data for one calculation. A copy of it contains everything that a calculation changes."
struct Case
    net::Net
    controls::Vector{Control}
    "The node with the reference for the angles in each part of the grid. Its generators balance the part, thus they have no reactive limits."
    references::Set{Int}
end

"A network with the links to its CIM objects"
struct Network
    imported::CGMESImportResult
    "The nodes that the module itself calculated"
    nodes::Set{String}
    case::Case
end

number(object::CIMObject, name::Symbol) = (text = get(object.attrs, name, nothing); text === nothing ? nothing : tryparse(Float64, text))

"The data set must contain a topology."
function import_network(store::CGMESStore, nodes::Set{String}, options::Options)
    imported = try
        importCGMES(; path = store, require_boundary = false, tap_control = options.has_tap_control, machine_control = false,
            shunt_control = options.has_shunt_control, map_energy_source = true, map_power_electronics = true)
    catch error
        error isa ErrorException && throw(Problem("Sparlectra cannot use the grid: " * error.msg))
        rethrow()
    end
    set_reactive_limits!(imported)
    control_compensators!(imported)
    options.is_distributed && set_shares!(imported, options.key)
    group_tap_changers!(imported.net)
    return Network(imported, nodes, Case(imported.net, controls_of(imported, options), Set{Int}()))
end

"""
Sparlectra needs a calculation for each step of a generator that controls the voltage of a different node, and it cannot use such a generator at the reference node.
Thus this module itself changes the voltages of these generators. Here, it searches the controlled nodes.
"""
function controls_of(imported::CGMESImportResult, options::Options)
    net, store = imported.net, imported.store
    result = Dict{Int,Control}()
    for mrid in sort!(collect(keys(imported.element_by_mrid)))
        kind, place = imported.element_by_mrid[mrid]
        kind in (:generator, :external_grid) || continue
        unit = net.prosumpsVec[place]
        unit.isRegulated || continue
        node = Int(unit.comp.cFrom_bus)
        control = get!(result, node) do
            target, value = options.has_remote_control ? target_of(imported, store.objects[mrid], node) : (node, NaN)
            isnan(value) && (value = something(unit.vm_pu, 1.0))
            return Control(ProSumer[], node, target, value, :none, (0.0, 0.0))
        end
        push!(control.units, unit)
    end
    return sort!(collect(values(result)); by = control -> control.node)
end

"The controlled node and its voltage. If it is the node of the generator, Sparlectra already has the value."
function target_of(imported::CGMESImportResult, equipment::CIMObject, node::Int)
    store = imported.store
    control = get(store.objects, get(equipment.refs, :RegulatingControl, ""), nothing)
    control === nothing && return node, NaN
    terminal = get(store.objects, get(control.refs, :Terminal, ""), nothing)
    terminal === nothing && return node, NaN
    target = get(imported.net.busDict, get(imported.topo.bus_name, get(terminal.refs, :TopologicalNode, ""), ""), node)
    value = something(number(control, :targetValue), NaN) / imported.net.nodeVec[target].comp.cVN
    # A value far from the nominal voltage is an error in the data.
    return target != node && 0.8 < value < 1.2 ? (target, value) : (node, NaN)
end

"""
Sparlectra 2.1.2 does not trust the signs of the reactive limits. It makes them symmetrical, for example -350 to 350 Mvar from 0 to 350 Mvar.
Then generators keep a voltage that they cannot keep. CIM defines the signs, thus this function sets the limits of the data.
"""
# [impl->dsn~sparlectra-power-flow~3]
function set_reactive_limits!(imported::CGMESImportResult)
    curves = Dict{String,Vector{NTuple{3,Float64}}}()
    for point in objects_of(imported.store, :CurveData)
        values = (number(point, :xvalue), number(point, :y1value), number(point, :y2value))
        any(isnothing, values) || push!(get!(Vector{NTuple{3,Float64}}, curves, get(point.refs, :Curve, "")), values)
    end
    foreach(sort!, values(curves))
    for class in (:SynchronousMachine, :ExternalNetworkInjection, :PowerElectronicsConnection), machine in objects_of(imported.store, class)
        kind, place = get(imported.element_by_mrid, machine.mrid, (:none, 0))
        kind in (:generator, :external_grid) || continue
        curve = get(curves, get(machine.refs, :InitialReactiveCapabilityCurve, ""), nothing)
        low, high = curve === nothing ? (number(machine, :minQ), number(machine, :maxQ)) : limits_at(curve, -something(number(machine, :p), 0.0))
        # These values have no meaning. If both limits are equal and not 0, the reactive power is fixed.
        low === nothing || high === nothing || (low > high || low == high == 0) && continue
        unit = imported.net.prosumpsVec[place]
        low === nothing || (unit.minQ = low)
        high === nothing || (unit.maxQ = high)
    end
    Sparlectra.buildQLimits!(imported.net)
end

"""
Sparlectra stops the voltage control of a static var compensator if its target is more than 0.005 per unit from the start voltage. It expects the voltage of an SV model there.
But this module does not read SV, thus the start voltage is only a usual value. This function sets the control of the SSH model again.

Sparlectra also uses the mode in the compensator itself if the control object stops the control. In that case, this function stops the control again.
"""
# [impl->dsn~sparlectra-compensators~1]
function control_compensators!(imported::CGMESImportResult)
    net, store = imported.net, imported.store
    for compensator in objects_of(store, :StaticVarCompensator)
        kind, place = get(imported.element_by_mrid, compensator.mrid, (:none, 0))
        kind === :generator && flag(compensator, :controlEnabled, true) || continue
        unit = net.prosumpsVec[place]
        control = get(store.objects, get(compensator.refs, :RegulatingControl, ""), nothing)
        # Old data has no control object. Then the compensator itself contains the mode and the voltage.
        mode, target = control === nothing ? (get(compensator.attrs, :sVCControlMode, ""), number(compensator, :voltageSetPoint)) : (get(control.attrs, :mode, ""), number(control, :targetValue))
        if !endswith(mode, "voltage") || control !== nothing && !flag(control, :enabled, true)
            unit.isRegulated, unit.vm_pu = false, nothing
            continue
        end
        (unit.isRegulated || target === nothing) && continue
        # Sparlectra already uses a compensator that controls the voltage of a different node.
        value = target / net.nodeVec[unit.comp.cFrom_bus].comp.cVN
        0.8 < value < 1.2 || continue
        unit.isRegulated, unit.vm_pu = true, value
    end
    Sparlectra.refreshBusTypesFromProsumers!(net)
    # Sparlectra calculates the limits of a node from the generators with a voltage control.
    Sparlectra.buildQLimits!(net)
end

"The equipment that can compensate a part of the imbalance. The exchange with other grids and the converters have a fixed power."
const GENERATORS = (:SynchronousMachine, :ExternalNetworkInjection, :PowerElectronicsConnection, :EnergySource)

"""
Each generator in operation compensates a part of the imbalance, also a generator at its reactive limit or without a voltage control.
Without this function, Sparlectra uses only the generators that control a voltage at the start of a solution. But this module changes the control of generators at a limit, and then starts a new solution.
Only the key `:imported` of Sparlectra has no such rule. Thus this function calculates the factors for the other keys, and the calculation always uses `:imported`.
"""
# [impl->dsn~sparlectra-imbalance~1]
function set_shares!(imported::CGMESImportResult, key::Symbol)
    key === :imported && return
    for class in GENERATORS, generator in objects_of(imported.store, class)
        kind, place = get(imported.element_by_mrid, generator.mrid, (:none, 0))
        kind in (:generator, :external_grid) || continue
        unit = imported.net.prosumpsVec[place]
        power, highest = something(unit.pVal, 0.0), something(unit.maxP, 0.0)
        share = key === :pmax_weighted ? highest : key === :pg_weighted ? power : highest - power
        # A generator without active power is not in operation.
        unit.participationFactor = power == 0 ? 0.0 : max(share, 0.0)
    end
end

"""
Independent controllers of the same voltage move parallel transformers in different directions, and then a large current flows between them.
Sparlectra makes a group only if the transformers have the same `TapChangerControl`. Thus this function makes one group for each controlled node.
The first transformer controls the voltage, and the others make the same steps. In a group, the controlled node is at the same side of all transformers.
A transformer in the opposite direction keeps its position.
"""
# [impl->dsn~sparlectra-power-flow~3]
function group_tap_changers!(net::Net)
    leaders = Dict{String,PowerTransformerControl}()
    side(control) = (branch = find_trafo_branch(net, control.trafo); target = net.busDict[control.target_bus]; target == branch.fromBus ? :from : target == branch.toBus ? :to : :none)
    for control in tap_controllers(net)
        control.mode === :voltage || continue
        leader = get!(leaders, control.target_bus, control)
        leader === control && continue
        control.enabled = false
        side(control) === side(leader) && append!(leader.followers, [control.trafo; control.followers])
    end
end

"After an outage, a transformer without a connection cannot control the voltage. Then the next one of the group does it."
function select_leaders!(net::Net)
    for control in tap_controllers(net)
        units = [control.trafo; control.followers]
        place = findfirst(unit -> Sparlectra.branch_terminal_state(find_trafo_branch(net, unit)) === :closed, units)
        place === nothing || ((control.trafo, control.followers) = (units[place], deleteat!(units, place)))
    end
end

"The limits between two points of a curve"
function limits_at(curve::Vector{NTuple{3,Float64}}, power::Float64)
    after = findfirst(point -> point[1] >= power, curve)
    after === nothing && return curve[end][2:3]
    after == 1 && return curve[1][2:3]
    a, b = curve[after-1], curve[after]
    share = (power - a[1]) / (b[1] - a[1])
    return a[2] + share * (b[2] - a[2]), a[3] + share * (b[3] - a[3])
end

function config(net::Net, options::Options; start::Symbol, is_damped::Bool, has_limits::Bool = false)
    return PowerFlowConfig(; max_iter = options.iterations, tol = options.mismatch / net.baseMVA, autodamp = is_damped, rescue = false, auto_slack = true,
        # A DC power flow supplies the start values. A calculation after an outage starts with the values of the network.
        start_mode = StartModeConfig(; dc_seed_unconditional = false, start_projection = start === :dc, flatstart = start === :flat, voltage_mode = :classic),
        qlimits = QLimitConfig(; ignore_q_limits = !has_limits, guard_log = false),
        distributed_slack = DistributedSlackConfig(; enabled = options.is_distributed, p_mode = :imported, fallback = :ref_only))
end

"""
Calculate the power flow. The result is the number of iterations, or nothing if there is no solution.
`starts` contains the methods for the start values. If one has no solution, the module tries the next one.
`before` contains the parts of the grid before an outage.
"""
# [impl->dsn~sparlectra-power-flow~3]
function solve!(case::Case, options::Options; starts = (:dc => false, :flat => false, :flat => true), before = nothing)
    net = case.net
    initial = [(node._vm_pu, node._va_deg) for node in net.nodeVec]
    # The grid without an outage can already have generators that do not reach their voltage.
    permitted = max(PERMITTED, before === nothing ? 0.0 : largest_error(case))
    disconnect_dead_parts!(net, before)
    select_leaders!(net)
    length(net.isoNodes) == length(net.nodeVec) && return nothing
    foreach(control -> set_side!(net, control, :none), case.controls)
    parts, _ = parts_of(net)
    union!(empty!(case.references), (part.chosen_ref_bus for part in parts))
    for (start, is_damped) in starts
        for (node, (magnitude, angle)) in zip(net.nodeVec, initial)
            node._vm_pu, node._va_deg = magnitude, angle
        end
        for control in case.controls
            set_side!(net, control, :none)
            start === :previous || set_voltage!(control, control.value)
        end
        foreach(control -> control.locked = false, tap_controllers(net))
        Sparlectra.refreshBusTypesFromProsumers!(net)
        # The tap changers and shunts move later. Without the reactive limits, they would move to wrong positions.
        iterations = attempt!(net, config(net, options; start, is_damped); has_control = false)
        iterations === nothing && continue
        more = control_voltages!(case, options, permitted)
        more === nothing || return iterations + more
    end
    return nothing
end

"The module accepts this difference between a voltage and its target without a second method, in per unit."
const PERMITTED = 0.01
"The tolerances in Mvar and in per unit"
const TOLERANCES = (reactive = 0.01, voltage = 1e-4)

"""
If the generators at a node need more than their reactive limits, they stay at the limit. Some limits have an effect on others, thus there is more than one method.
First, Sparlectra finds the limits. In some grids, generators then stay at a limit although they could control their voltage.
In that case, the module itself changes the generators, and calculates the power flow after each change. The better result is valid.
If both methods have no solution, the tap changers and shunts keep their positions until both methods are complete, and move after that.
"""
function control_voltages!(case::Case, options::Options, permitted::Float64; has_control = !isempty(Sparlectra.collect_outer_controllers(case.net)))
    base = deepcopy(case)
    if !options.has_reactive_limits
        iterations = change!(case, options; has_limits = false)
        # The next method must start with the same positions of the tap changers.
        iterations === nothing && restore!(case, base)
        return iterations
    end
    first_result = attempt!(case.net, config(case.net, options; start = :previous, is_damped = false, has_limits = true); has_control, steps = options.control_steps)
    if first_result !== nothing
        adopt!(case)
        more = change!(case, options; may_release = false, has_control, is_controlled = true)
        first_result = more === nothing ? nothing : first_result + more
        more === nothing || largest_error(case) > permitted || return first_result
    end
    first_error, first_state = largest_error(case), first_result === nothing ? base : deepcopy(case)
    restore!(case, base)
    second_result = change!(case, options; has_control)
    second_result === nothing || first_result === nothing || largest_error(case) <= first_error || (second_result = nothing)
    second_result === nothing || return second_result
    restore!(case, first_state)
    first_result === nothing && has_control || return first_result
    third_result = control_voltages!(case, options, permitted; has_control = false)
    more = third_result === nothing ? nothing : change!(case, options; may_release = false)
    more === nothing || return third_result + more
    restore!(case, base)
    return nothing
end

"""
Set everything that a calculation changes to an earlier state. This includes the positions of the tap changers, and the parts of the imbalance.
The network stays the same object, because the data set refers to it.
"""
function restore!(case::Case, state::Case)
    source = deepcopy(state)
    foreach(name -> setfield!(case.net, name, getfield(source.net, name)), fieldnames(Net))
    copy!(case.controls, source.controls)
end

"""
Change the generators until all of them have a correct state. The result is the number of iterations, or nothing if there is no solution.
`is_controlled` is true if the tap changers and shunts already have their positions. Without `has_control`, they do not move.
"""
function change!(case::Case, options::Options; has_limits = true, may_release = true, has_control = !isempty(Sparlectra.collect_outer_controllers(case.net)), is_controlled = !has_control)
    iterations = 0
    # Each generator can go back to the control of its voltage only one time. Without this rule, some grids have no end.
    released = Set{Int}()
    for _ in 1:options.passes
        # All conditions use the same solution. Thus a generator changes only one time in each pass.
        wrong = may_release ? filter(control -> control.side !== :none && !(control.node in released) && error_of(case.net, control) > TOLERANCES.voltage, case.controls) : Control[]
        is_changed = (has_limits && hold!(case)) | !isempty(wrong) | move!(case)
        is_changed || !is_controlled || return iterations
        is_controlled = true
        for control in wrong
            push!(released, control.node)
            set_side!(case.net, control, :none)
        end
        Sparlectra.refreshBusTypesFromProsumers!(case.net)
        more = attempt!(case.net, config(case.net, options; start = :previous, is_damped = false); has_control, steps = options.control_steps)
        more === nothing && return nothing
        iterations += more
    end
    return nothing
end

"Use the limits that Sparlectra found."
function adopt!(case::Case)
    for control in case.controls
        haskey(case.net.qLimitEvents, control.node) && !(control.node in case.references) && set_side!(case.net, control, case.net.qLimitEvents[control.node] === :max ? :high : :low)
    end
    Sparlectra.refreshBusTypesFromProsumers!(case.net)
end

function set_voltage!(control::Control, value::Float64)
    foreach(unit -> unit.vm_pu = value, control.units)
    control.last = (0.0, 0.0)
end

function set_side!(net::Net, control::Control, side::Symbol)
    control.side = side
    for unit in control.units
        unit.isRegulated = side === :none
        side === :none || (unit.qVal = side === :high ? unit.maxQ : unit.minQ)
    end
    net.nodeVec[control.node]._qƩGen = sum(unit -> something(unit.qVal, 0.0), control.units; init = 0.0)
end

"Keep the generators in their limits."
function hold!(case::Case)
    places = Dict(control.node => control for control in case.controls if control.side === :none && !(control.node in case.references))
    is_changed = false
    for item in Sparlectra.qlimitStabilityReport(case.net)
        haskey(places, item.bus) || continue
        high, low = item.q_MVar - item.qmax_MVar, item.qmin_MVar - item.q_MVar
        max(high, low) > TOLERANCES.reactive || continue
        set_side!(case.net, places[item.bus], high > low ? :high : :low)
        is_changed = true
    end
    return is_changed
end

"""
The difference between the voltage and its target. If the generators are at a limit, only one direction is an error.
For example, at the highest reactive power, a voltage above its target shows that the generators could control it.
"""
function error_of(net::Net, control::Control)
    difference = net.nodeVec[control.target]._vm_pu - control.value
    return control.side === :none ? abs(difference) : control.side === :high ? difference : -difference
end

is_dead(case::Case, control::Control) = control.node in case.net.isoNodes
largest_error(case::Case) = maximum(control -> is_dead(case, control) ? 0.0 : error_of(case.net, control), case.controls; init = 0.0)

"The number of generators whose voltage differs from its target although they could change it"
wrong_voltages(case::Case) = sum(control -> count(can_control, control.units), Iterators.filter(control -> !is_dead(case, control) && error_of(case.net, control) > 10TOLERANCES.voltage, case.controls); init = 0)

"A generator with a fixed reactive power cannot control a voltage, and a compensator is not a generator."
can_control(unit::ProSumer) = unit.comp.cTyp != Sparlectra.StaticVarCompensator && something(unit.maxQ, Inf) - something(unit.minQ, -Inf) > 2TOLERANCES.reactive

"The number of controlled voltages that the tap changers do not reach"
wrong_taps(net::Net) = count(tap_controllers(net)) do control
    control.enabled && control.mode === :voltage || return false
    node = net.busDict[control.target_bus]
    return !(node in net.isoNodes) && abs(net.nodeVec[node]._vm_pu - control.target_vm_pu) > control.deadband_vm_pu
end

"Change the voltages of the generators that control the voltage of a different node."
function move!(case::Case)
    is_changed = false
    for control in case.controls
        (control.node == control.target || control.side !== :none || is_dead(case, control)) && continue
        own, remote = case.net.nodeVec[control.node]._vm_pu, case.net.nodeVec[control.target]._vm_pu
        (remote == 0 || abs(remote - control.value) <= TOLERANCES.voltage) && continue
        # The last pass shows the effect of the generator. Without it, both voltages change equally.
        old, step = control.last, own - control.last[1]
        effect = old[1] > 0 && abs(step) > 1e-6 ? clamp((remote - old[2]) / step, 0.25, 1.0) : 1.0
        next = clamp(own + (control.value - remote) / effect, 0.8, 1.2)
        abs(next - own) <= 1e-6 && continue
        set_voltage!(control, next)
        control.last = (own, remote)
        is_changed = true
    end
    return is_changed
end

function attempt!(net::Net, config::PowerFlowConfig; has_control = true, steps = 20)
    try
        if !has_control || isempty(Sparlectra.collect_outer_controllers(net))
            iterations, status = Sparlectra.runpf!(net; config)
            return status == 0 ? iterations : nothing
        end
        run() = Sparlectra.run_control!(net; pf_config = config, control_config = ControlConfig(; max_outer_iterations = steps, trace = true, log_iterations = false))
        result = run()
        iterations = result.total_pf_iterations
        if result.status === :max_outer_iterations && stop_hunting!(net, result.trace)
            result = run()
            iterations += result.total_pf_iterations
        end
        # If the tap changers and shunts do not stop, the result is not a stable state.
        return result.last_pf_status === :ok && result.status !== :max_outer_iterations ? iterations : nothing
    catch error
        # Sparlectra throws an error of this type if one part of the grid has no solution.
        error isa ErrorException || rethrow()
        @debug "No solution" error
        return nothing
    end
end

"""
Some tap changers go up and down without an end. For example, a step moves generators to a limit, and then the next step has the opposite effect.
This function stops these tap changers at their last position. The result is true if there is such a tap changer.
"""
# [impl->dsn~sparlectra-power-flow~3]
function stop_hunting!(net::Net, trace)
    is_stopped = false
    for control in tap_controllers(net)
        control.enabled && !control.locked || continue
        name = Sparlectra.control_name(control)
        steps = diff([row.tap_ratio for row in trace if row.controller_name == name])
        any(>(1e-9), steps) && any(<(-1e-9), steps) || continue
        control.locked = is_stopped = true
    end
    return is_stopped
end

"The parts of the grid that have no connection to each other. The second result gives the part of each node, or 0."
function parts_of(net::Net)
    merged, members, _ = Sparlectra._merged_pf_net(net; readonly = true)
    parts = Sparlectra.detect_ac_islands(merged; promote_generators = true).rows
    part_of = Dict(node => place for (place, part) in enumerate(parts) for node in part.buses)
    return parts, [get(part_of, member, 0) for member in members]
end

"""
A part of the grid without a generator has no voltage. Sparlectra would reject the complete grid.
Thus this function disconnects the part. Its nodes are then in the list `isoNodes`.

`before` gives the parts before an outage. A part that the outage separates has no supply, because its generators cannot control the frequency.
"""
function disconnect_dead_parts!(net::Net, before::Union{Nothing,Vector{Int}})
    Sparlectra.markIsolatedBuses!(; net, links = true)
    parts, part_of = parts_of(net)
    dead = Set(place for (place, part) in enumerate(parts) if part.chosen_ref_bus == 0)
    if before !== nothing
        largest = Dict{Int,Int}()
        for (place, part) in enumerate(parts)
            old = before[first(part.buses)]
            (place in dead || haskey(largest, old) && parts[largest[old]].n_bus >= part.n_bus) || (largest[old] = place)
        end
        setdiff!(union!(dead, eachindex(parts)), values(largest))
    end
    isempty(dead) && return
    for branch in net.branchVec
        (part_of[branch.fromBus] in dead || part_of[branch.toBus] in dead) && open!(branch)
    end
    Sparlectra.markIsolatedBuses!(; net, links = true)
end

function open!(branch)
    branch.status = branch.from_status = branch.to_status = 0
end

"The voltages of a solution. A node without a voltage has the value 0."
struct State
    net::Net
    voltages::Vector{ComplexF64}
end

function state(net::Net)
    voltages = [node._vm_pu * cis(deg2rad(node._va_deg)) for node in net.nodeVec]
    fed = Sparlectra._linkFedIsolatedBuses(net)
    for node in net.isoNodes
        voltages[node] = haskey(fed, node) ? voltages[fed[node]] : 0
    end
    return State(net, voltages)
end

"The power that flows from a node into one end of a branch, in MVA"
function flow(state::State, place::Int, side::Symbol)
    branch = state.net.branchVec[place]
    voltages = state.voltages
    (iszero(voltages[branch.fromBus]) && iszero(voltages[branch.toBus])) && return 0.0im
    closed = Sparlectra.branch_terminal_state(branch)
    closed === :closed && return Sparlectra._sv_branch_terminal_flow(branch, voltages, side, state.net.baseMVA)
    # One end is open. The other end supplies only the losses and the charging of the branch.
    (closed === :open_to && side === :from || closed === :open_from && side === :to) || return 0.0im
    series = inv(complex(branch.r_pu, branch.x_pu))
    from, to = Sparlectra._branch_y0_from(branch), Sparlectra._branch_y0_to(branch)
    if side === :from
        ratio = branch.ratio == 0 ? 1.0 : branch.tap_ratio
        return abs2(voltages[branch.fromBus] / ratio) * conj(from + series * to / (series + to)) * state.net.baseMVA
    end
    return abs2(voltages[branch.toBus]) * conj(to + series * from / (series + from)) * state.net.baseMVA
end

end
