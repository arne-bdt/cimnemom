# Makes the data set of Sparlectra from the graphs of the NMM service. There are no files and no XML.
# [impl->dsn~sparlectra-data~1]
module Grid

using ..Jelly
using SparlectraAdapters.CGMESImporter: CGMESFileInfo, CGMESMultiRefs, CGMESStore, CIMObject, _ElementName, _property_key!
import UUIDs

export Problem, add!, calculate_topology!, connect_boundaries!, identifier, is_input, overlay, read_objects, store_of

"An error that a user can understand"
struct Problem <: Exception
    message::String
end

Base.showerror(io::IO, problem::Problem) = print(io, problem.message)

const UUID = "urn:uuid:"
const TYPE = "http://www.w3.org/1999/02/22-rdf-syntax-ns#type"
"An IRI in one of these vocabularies is a class or a value, and not an object of the grid."
const VOCABULARIES = ("http://iec.ch/TC57/", "http://entsoe.eu/CIM/", "https://cim4.eu/ns/", "https://cim.ucaiug.io/ns")
const VERSIONS = Dict("http://iec.ch/TC57/2013/CIM-schema-cim16#" => "2.4.15", "http://iec.ch/TC57/CIM100#" => "3.0")
"The header of a model is not a part of the grid."
const HEADERS = (:FullModel, :Dataset)

"The boolean values that this module or Sparlectra reads"
const BOOLEANS = ("open", "normalOpen", "retained", "inService", "connected", "controlEnabled", "enabled", "regulationStatus", "regulationCapability", "grounded", "boundaryPoint", "isInfiniteDuration", "ltcFlag")

"XML Schema also permits 1 and 0. Sparlectra knows only true and false."
boolean(value::String) = value == "1" ? "true" : value == "0" ? "false" : value

"Sparlectra uses the identifiers of CIMXML."
key(iri::String) = startswith(iri, UUID) ? string('_', SubString(iri, 10)) : iri

"The IRI of an object in the NMM service"
identifier(mrid::AbstractString) = startswith(mrid, '_') ? string(UUID, SubString(mrid, 2)) : String(mrid)

local_name(iri::String) = String(SubString(iri, nextind(iri, something(findlast(in(('#', '/')), iri), 0))))

"The objects of one graph"
struct Objects
    objects::Dict{String,CIMObject}
    multirefs::CGMESMultiRefs
    version::String
end

"An object before its class is known"
mutable struct Draft
    class::Symbol
    const attrs::Dict{Symbol,String}
    const refs::Dict{Symbol,String}
end

function read_objects(document::Vector{UInt8}, source::String)
    drafts = Dict{String,Draft}()
    multirefs = CGMESMultiRefs()
    properties = Dict{String,Tuple{_ElementName,Bool}}()
    words = Dict{String,String}()
    version = Ref("")
    last_subject = ""
    draft = Draft(Symbol(""), Dict{Symbol,String}(), Dict{Symbol,String}())
    read_triples(document, key) do subject, predicate, object, is_literal
        if subject != last_subject
            draft = get!(() -> Draft(Symbol(""), Dict{Symbol,String}(), Dict{Symbol,String}()), drafts, subject)
            last_subject = subject
        end
        if predicate == TYPE
            isempty(version[]) && (version[] = get(VERSIONS, object[begin:something(findlast('#', object), 0)], ""))
            draft.class = Symbol(local_name(object))
            return
        end
        property, is_boolean = get!(properties, predicate) do
            name = local_name(predicate)
            return _ElementName(name), last(split(name, '.')) in BOOLEANS
        end
        if is_literal
            _property_key!(draft.attrs, property, is_boolean ? boolean(object) : object)
        elseif startswith(object, '_') || !any(name -> startswith(object, name), VOCABULARIES)
            _property_key!(draft.refs, property, object; multi = multirefs, mrid = subject)
        else
            _property_key!(draft.attrs, property, get!(() -> local_name(object), words, object))
        end
    end
    objects = Dict{String,CIMObject}()
    sizehint!(objects, length(drafts))
    for (mrid, item) in drafts
        item.class === Symbol("") || item.class in HEADERS || (objects[mrid] = CIMObject(mrid, item.class, item.attrs, item.refs, source))
    end
    return Objects(objects, multirefs, version[])
end

store_of() = CGMESStore(Dict{String,CIMObject}(), Dict{Symbol,Vector{String}}(), CGMESFileInfo[], "", Set{String}(), CGMESMultiRefs())

"""
A new data set with the same objects. A calculation can then add its own values, and other calculations can read the first one at the same time.
"""
overlay(store::CGMESStore) = CGMESStore(copy(store.objects), Dict(class => copy(ids) for (class, ids) in store.byclass), copy(store.files), store.version, store.boundary, copy(store.multirefs))

"An object that this data set can change"
function own!(store::CGMESStore, object::CIMObject)
    result = CIMObject(object.mrid, object.class, copy(object.attrs), copy(object.refs), object.source)
    store.objects[object.mrid] = result
    return result
end

"Add the objects of a graph. If an object exists, it gets the new values."
function add!(store::CGMESStore, graph::Objects, source::String, profile::Symbol, authority::String)
    # The sequence of a dictionary depends on the program. With sorted identifiers, the same data always gives the same result.
    for mrid in sort!(collect(keys(graph.objects)))
        object = graph.objects[mrid]
        old = get(store.objects, mrid, nothing)
        if old === nothing
            store.objects[mrid] = object
            push!(get!(Vector{String}, store.byclass, object.class), mrid)
            profile === :EQ_BD && push!(store.boundary, mrid)
        else
            store.objects[mrid] = CIMObject(mrid, old.class, merge(old.attrs, object.attrs), merge(old.refs, object.refs), old.source)
        end
    end
    merge!(store.multirefs, graph.multirefs)
    push!(store.files, CGMESFileInfo(source, :FullModel, String[], Set([profile]), graph.version, length(graph.objects), false, "", source, String[], "", authority, [source]))
    return CGMESStore(store.objects, store.byclass, store.files, isempty(store.version) ? graph.version : store.version, store.boundary, store.multirefs)
end

objects_of(store::CGMESStore, class::Symbol) = (store.objects[mrid] for mrid in get(store.byclass, class, String[]))

"""
The topology of an authority is an input if a terminal has no connection in the equipment model. Then only the TP model contains it.
In all other cases, the module calculates the topology from the switches.
"""
is_input(graph::Objects) = any(object -> object.class === :Terminal && !haskey(object.refs, :ConnectivityNode), values(graph.objects))

const SWITCHES = (:Switch, :Breaker, :Disconnector, :LoadBreakSwitch, :Jumper, :ProtectedSwitch, :Fuse, :Cut, :DisconnectingCircuitBreaker)

"Sparlectra keeps these switches between two nodes if the data needs their flow."
const RETAINED = SWITCHES[1:6]

flag(object::CIMObject, name::Symbol, default::Bool) = (value = get(object.attrs, name, nothing); value === nothing ? default : value == "true")

"A switch that is out of service does not conduct. Equipment without a value is in service. Sparlectra itself obeys the values of all other equipment."
# [impl->dsn~sparlectra-switch-service~1]
is_open(switch::CIMObject) = flag(switch, :open, flag(switch, :normalOpen, false)) || !flag(switch, :inService, true)

"""
Calculate the topological nodes of all connectivity nodes that have none, and connect the terminals with them.
The boundary of CGMES 3.0 contains no topological nodes and no voltage. There, the voltage comes from the connected equipment.
Returns the identifiers of the new nodes.
"""
function calculate_topology!(store::CGMESStore)
    parent = Dict(mrid => mrid for mrid in get(store.byclass, :ConnectivityNode, String[]))
    function root(mrid::String)
        while parent[mrid] != mrid
            mrid = parent[mrid] = parent[parent[mrid]]
        end
        return mrid
    end
    terminals = Dict{String,Vector{CIMObject}}()
    for terminal in objects_of(store, :Terminal)
        haskey(terminal.refs, :ConductingEquipment) && push!(get!(Vector{CIMObject}, terminals, terminal.refs[:ConductingEquipment]), terminal)
    end
    for class in SWITCHES, switch in objects_of(store, class)
        ends = get(terminals, switch.mrid, CIMObject[])
        (is_open(switch) || flag(switch, :retained, false) && class in RETAINED || !all(terminal -> flag(terminal, :connected, true), ends)) && continue
        nodes = [root(terminal.refs[:ConnectivityNode]) for terminal in ends if haskey(parent, get(terminal.refs, :ConnectivityNode, ""))]
        # The smallest identifier represents the group. Thus the result does not depend on the sequence.
        length(nodes) == 2 && nodes[1] != nodes[2] && (parent[maximum(nodes)] = minimum(nodes))
    end
    groups = Dict{String,Vector{String}}()
    foreach(mrid -> push!(get!(Vector{String}, groups, root(mrid)), mrid), keys(parent))
    connected, used = Set{String}(), Set{String}()
    names = Dict{String,String}()
    voltages = Dict{String,String}()
    for (equipment, ends) in terminals
        object = get(store.objects, equipment, nothing)
        object === nothing && continue
        for terminal in ends
            node = get(terminal.refs, :ConnectivityNode, nothing)
            haskey(parent, something(node, "")) || continue
            push!(connected, root(node))
            object.class in SWITCHES || push!(used, root(node))
            object.class === :BusbarSection && haskey(object.attrs, :name) && (names[node] = object.attrs[:name])
            haskey(object.refs, :BaseVoltage) && (voltages[node] = object.refs[:BaseVoltage])
        end
    end
    result = Set{String}()
    node_of = Dict{String,String}()
    for first_node in sort!(collect(keys(groups)))
        first_node in connected || continue
        members = sort!(groups[first_node])
        known = unique(store.objects[mrid].refs[:TopologicalNode] for mrid in members if haskey(store.objects[mrid].refs, :TopologicalNode))
        if isempty(known)
            node = topological_node(store, members, names, voltages)
            if !haskey(node.refs, :BaseVoltage)
                first_node in used && throw(Problem("The node $(node.attrs[:name]) has no nominal voltage. Its voltage level or the connected equipment must have one."))
                # Only switches are at this node. Thus it has no effect.
                continue
            end
            store.objects[node.mrid] = node
            push!(get!(Vector{String}, store.byclass, :TopologicalNode), node.mrid)
            push!(result, node.mrid)
            push!(known, node.mrid)
        end
        foreach(mrid -> node_of[mrid] = first(known), members)
    end
    for class in (:Terminal, :ConnectivityNode), object in collect(objects_of(store, class))
        haskey(object.refs, :TopologicalNode) && continue
        node = get(node_of, class === :Terminal ? get(object.refs, :ConnectivityNode, "") : object.mrid, nothing)
        node === nothing || (own!(store, object).refs[:TopologicalNode] = node)
    end
    return result
end

"""
A terminal without a connectivity node gets the node of a boundary if both have the same topological node.
Sparlectra finds the two sides of a boundary with this node. Without it, the injections of both sides stay in the network.
"""
function connect_boundaries!(store::CGMESStore)
    nodes = Dict(node.refs[:TopologicalNode] => node.mrid for node in objects_of(store, :ConnectivityNode) if node.mrid in store.boundary && haskey(node.refs, :TopologicalNode))
    for terminal in collect(objects_of(store, :Terminal))
        haskey(terminal.refs, :ConnectivityNode) && continue
        node = get(nodes, get(terminal.refs, :TopologicalNode, ""), nothing)
        node === nothing || (own!(store, terminal).refs[:ConnectivityNode] = node)
    end
end

const NAMESPACE = UUIDs.UUID("5f0b4f4e-6d0c-5d63-9d0e-5a7c5f1c3f57")

function topological_node(store::CGMESStore, members::Vector{String}, names, voltages)
    refs = Dict{Symbol,String}()
    for mrid in members
        container = get(store.objects, get(store.objects[mrid].refs, :ConnectivityNodeContainer, ""), nothing)
        container === nothing || container.class !== :Bay || (container = get(store.objects, get(container.refs, :VoltageLevel, ""), nothing))
        container === nothing && continue
        refs[:ConnectivityNodeContainer] = container.mrid
        haskey(container.refs, :BaseVoltage) && (refs[:BaseVoltage] = container.refs[:BaseVoltage]; break)
    end
    if !haskey(refs, :BaseVoltage)
        found = findfirst(mrid -> haskey(voltages, mrid), members)
        found === nothing || (refs[:BaseVoltage] = voltages[members[found]])
    end
    named = findfirst(mrid -> haskey(names, mrid), members)
    name = named === nothing ? get(store.objects[first(members)].attrs, :name, first(members)) : names[members[named]]
    # The identifier depends on the group. Thus the next result contains the same nodes, and only the values change.
    return CIMObject(string('_', UUIDs.uuid5(NAMESPACE, first(members))), :TopologicalNode, Dict(:name => name), refs, "calculated")
end

end
