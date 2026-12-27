# Writes the result of a power flow as CIM models.
# [impl->dsn~sparlectra-results~1]
module Results

using ..Grid
using ..Grid: NAMESPACE, objects_of
using ..Jelly
using ..PowerFlow
using ..PowerFlow: flow, parts_of
import Dates
import Sparlectra
using SparlectraAdapters.CGMESImporter: CIMObject, _netTapPositions
import UUIDs

export Header, document

const TYPE = Grid.TYPE
const MODEL = "http://iec.ch/TC57/61970-552/ModelDescription/1#"
const CIM = Dict("2.4.15" => "http://iec.ch/TC57/2013/CIM-schema-cim16#", "3.0" => "http://iec.ch/TC57/CIM100#")
const PROFILES = Dict(
    ("SV", "2.4.15") => "http://entsoe.eu/CIM/StateVariables/4/1", ("TP", "2.4.15") => "http://entsoe.eu/CIM/Topology/4/1",
    ("SV", "3.0") => "http://iec.ch/TC57/ns/CIM/StateVariables-EU/3.0", ("TP", "3.0") => "http://iec.ch/TC57/ns/CIM/Topology-EU/3.0")

"The time can be nothing. The list contains the links to the data that the calculation used."
struct Header
    authority::String
    time::Union{Nothing,String}
    used::Vector{String}
end

"One CIM model in a document. Each named graph is one model."
struct Writer
    quads::QuadWriter
    graph::String
    cim::String
end

add!(writer::Writer, subject::String, property::String, value::String; is_literal = true) = quad!(writer.quads, subject, string(writer.cim, property), value, writer.graph; is_literal)
link!(writer::Writer, subject::String, property::String, mrid::String) = add!(writer, subject, property, identifier(mrid); is_literal = false)
type!(writer::Writer, subject::String, class::String) = quad!(writer.quads, subject, TYPE, string(writer.cim, class), writer.graph)

"The shortest text for a number"
text(value::Real) = isinteger(value) && abs(value) < 1e15 ? string(Int(value)) : string(value)

function model(quads::QuadWriter, profile::String, version::String, header::Header, used::Vector{String})
    writer = Writer(quads, string("urn:uuid:", UUIDs.uuid4()), CIM[version])
    head!(property, value, is_literal = true) = quad!(quads, writer.graph, string(MODEL, "Model.", property), value, writer.graph; is_literal)
    quad!(quads, writer.graph, TYPE, MODEL * "FullModel", writer.graph)
    head!("created", string(Dates.format(Dates.now(Dates.UTC), "yyyy-mm-ddTHH:MM:SS"), "Z"))
    header.time === nothing || head!("scenarioTime", header.time)
    head!("description", profile * " Model")
    head!("version", "1")
    head!("modelingAuthoritySet", header.authority)
    head!("profile", PROFILES[(profile, version)])
    foreach(link -> head!("DependentOn", link, false), used)
    return writer
end

"""
The document with the SV model. If the module calculated topological nodes, the document also contains them in a TP model.
A topology that is an input of the grid stays the same.
"""
function document(network::Network, state::State, header::Header)
    quads = QuadWriter()
    version = network.imported.store.version
    used = header.used
    if !isempty(network.nodes)
        topology = model(quads, "TP", version, header, used)
        write_topology!(topology, network)
        used = [used; topology.graph]
    end
    write_state!(model(quads, "SV", version, header, used), network, state)
    return finish!(quads)
end

function write_topology!(writer::Writer, network::Network)
    store = network.imported.store
    for mrid in sort!(collect(network.nodes))
        node = store.objects[mrid]
        type!(writer, identifier(mrid), "TopologicalNode")
        add!(writer, identifier(mrid), "IdentifiedObject.mRID", String(SubString(mrid, 2)))
        add!(writer, identifier(mrid), "IdentifiedObject.name", node.attrs[:name])
        link!(writer, identifier(mrid), "TopologicalNode.BaseVoltage", node.refs[:BaseVoltage])
        haskey(node.refs, :ConnectivityNodeContainer) && link!(writer, identifier(mrid), "TopologicalNode.ConnectivityNodeContainer", node.refs[:ConnectivityNodeContainer])
    end
    for class in (:Terminal, :ConnectivityNode), object in objects_of(store, class)
        node = get(object.refs, :TopologicalNode, "")
        node in network.nodes || continue
        type!(writer, identifier(object.mrid), string(class))
        link!(writer, identifier(object.mrid), "$class.TopologicalNode", node)
    end
end

"An object of the SV model. Its identifier depends on the other object. Thus the next result has the same objects, and only the values change."
function state_object!(writer::Writer, class::String, reference::String, mrid::String)
    subject = string("urn:uuid:", UUIDs.uuid5(NAMESPACE, class * mrid))
    type!(writer, subject, class)
    link!(writer, subject, "$class.$reference", mrid)
    return subject
end

function write_state!(writer::Writer, network::Network, state::State)
    imported = network.imported
    net, store = imported.net, imported.store
    node_of = Dict(net.busDict[name] => mrid for (mrid, name) in imported.topo.bus_name if haskey(net.busDict, name))
    for place in sort!(collect(keys(node_of)))
        voltage = state.voltages[place]
        subject = state_object!(writer, "SvVoltage", "TopologicalNode", node_of[place])
        add!(writer, subject, "SvVoltage.v", text(abs(voltage) * net.nodeVec[place].comp.cVN))
        add!(writer, subject, "SvVoltage.angle", text(iszero(voltage) ? 0.0 : rad2deg(angle(voltage))))
    end
    for terminal in objects_of(store, :Terminal)
        power = power_at(network, state, terminal)
        power === nothing && continue
        subject = state_object!(writer, "SvPowerFlow", "Terminal", terminal.mrid)
        add!(writer, subject, "SvPowerFlow.p", text(real(power)))
        add!(writer, subject, "SvPowerFlow.q", text(imag(power)))
    end
    positions = _netTapPositions(net, String[])
    for class in (:RatioTapChanger, :PhaseTapChangerLinear, :PhaseTapChangerAsymmetrical, :PhaseTapChangerSymmetrical, :PhaseTapChangerTabular), changer in objects_of(store, class)
        position = get(positions, changer.mrid, number(changer, :step))
        position === nothing && continue
        # Sparlectra calculates the position from the ratio of the transformer. This gives small rounding errors.
        isapprox(position, round(position); atol = 1e-6) && (position = round(position))
        add!(writer, state_object!(writer, "SvTapStep", "TapChanger", changer.mrid), "SvTapStep.position", text(position))
    end
    for class in (:LinearShuntCompensator, :NonlinearShuntCompensator), shunt in objects_of(store, class)
        sections = sections_of(network, shunt)
        sections === nothing && continue
        add!(writer, state_object!(writer, "SvShuntCompensatorSections", "ShuntCompensator", shunt.mrid), "SvShuntCompensatorSections.sections", text(sections))
    end
    write_islands!(writer, network, node_of)
end

"The power in MVA that flows from the node into the equipment, or nothing if the network does not contain the equipment"
function power_at(network::Network, state::State, terminal::CIMObject)
    imported = network.imported
    net = imported.net
    haskey(imported.branch_side_of_terminal, terminal.mrid) && return flow(state, imported.branch_side_of_terminal[terminal.mrid]...)
    kind, place = get(imported.element_by_mrid, get(terminal.refs, :ConductingEquipment, ""), (:none, 0))
    if kind === :shunt
        shunt = net.shuntVec[place]
        return shunt.status == 0 ? 0.0im : abs2(state.voltages[shunt.busIdx]) * conj(shunt.y_pu_shunt) * net.baseMVA
    end
    kind in (:load, :generator, :external_grid) || return nothing
    unit = net.prosumpsVec[place]
    iszero(state.voltages[unit.comp.cFrom_bus]) && return 0.0im
    Sparlectra.isGenerator(unit) || return complex(something(unit.pVal, 0.0), something(unit.qVal, 0.0))
    return -complex(something(unit.pRes, unit.pVal, 0.0), something(unit.qRes, unit.qVal, 0.0))
end

"The voltage control can change the number of sections. The network then contains the new reactive power."
function sections_of(network::Network, shunt::CIMObject)
    kind, place = get(network.imported.element_by_mrid, shunt.mrid, (:none, 0))
    for control in Sparlectra.collect_outer_controllers(network.imported.net)
        kind === :shunt && control isa Sparlectra.ShuntVoltageControl && control.shunt_idx == place && return round(Int, abs(control.bs_mvar / control.step_mvar))
    end
    return something(number(shunt, :sections), number(shunt, :normalSections), Some(nothing))
end

function write_islands!(writer::Writer, network::Network, node_of::Dict{Int,String})
    net = network.imported.net
    parts, part_of = parts_of(net)
    for (place, part) in enumerate(parts)
        nodes = sort!([node_of[node] for (node, own) in enumerate(part_of) if own == place && haskey(node_of, node)])
        (isempty(nodes) || !haskey(node_of, part.chosen_ref_bus)) && continue
        reference = node_of[part.chosen_ref_bus]
        subject = string("urn:uuid:", UUIDs.uuid5(NAMESPACE, "TopologicalIsland" * reference))
        type!(writer, subject, "TopologicalIsland")
        add!(writer, subject, "IdentifiedObject.mRID", String(SubString(subject, 10)))
        add!(writer, subject, "IdentifiedObject.name", "Island $place")
        link!(writer, subject, "TopologicalIsland.AngleRefTopologicalNode", reference)
        foreach(node -> link!(writer, subject, "TopologicalIsland.TopologicalNodes", node), nodes)
    end
end

end
