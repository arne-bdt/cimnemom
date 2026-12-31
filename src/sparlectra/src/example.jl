# A small grid and an NMM service that contains it. The tests use them, and the build of the module compiles its functions with them.
module Example

using ..Grid: NAMESPACE
using ..Jelly
import HTTP
import JSON
import UUIDs

const CIM = "http://iec.ch/TC57/CIM100#"
const AUTHORITY = "http://example.org/grid"
const TIME = "2030-01-01T00:00:00Z"

mrid(name::String) = string(UUIDs.uuid5(NAMESPACE, name))
id(name::String) = string("urn:uuid:", mrid(name))

"""
Two substations with two parallel lines between them. The station B has a transformer to a load and a shunt.
The generator in A controls the voltage. The generator in B can supply a part of the load.
Each line is `name, class, property => value`. A symbol is a link to a different object, and a text with `#` is a value from a list.
"""
const EQUIPMENT = [
    ("BV110", "BaseVoltage", "BaseVoltage.nominalVoltage" => 110), ("BV20", "BaseVoltage", "BaseVoltage.nominalVoltage" => 20),
    ("Region", "GeographicalRegion"), ("Area", "SubGeographicalRegion", "SubGeographicalRegion.Region" => :Region),
    ("A", "Substation", "Substation.Region" => :Area), ("B", "Substation", "Substation.Region" => :Area),
    ("A110", "VoltageLevel", "VoltageLevel.Substation" => :A, "VoltageLevel.BaseVoltage" => :BV110, "VoltageLevel.highVoltageLimit" => 123, "VoltageLevel.lowVoltageLimit" => 100),
    ("B110", "VoltageLevel", "VoltageLevel.Substation" => :B, "VoltageLevel.BaseVoltage" => :BV110),
    ("B20", "VoltageLevel", "VoltageLevel.Substation" => :B, "VoltageLevel.BaseVoltage" => :BV20),
    (("$node", "ConnectivityNode", "ConnectivityNode.ConnectivityNodeContainer" => level) for (node, level) in ("NA" => :A110, "NS" => :A110, "NB" => :B110, "NL" => :B20))...,
    (("$line", "ACLineSegment", "ConductingEquipment.BaseVoltage" => :BV110, "Conductor.length" => 20, "ACLineSegment.r" => 1.2, "ACLineSegment.x" => 8, "ACLineSegment.bch" => 6e-5, "ACLineSegment.gch" => 0) for line in ("Line 1", "Line 2"))...,
    ("Breaker", "Breaker", "Equipment.EquipmentContainer" => :A110, "Switch.normalOpen" => false, "Switch.retained" => false),
    ("Transformer", "PowerTransformer", "Equipment.EquipmentContainer" => :B),
    ("End 1", "PowerTransformerEnd", "PowerTransformerEnd.PowerTransformer" => :Transformer, "TransformerEnd.endNumber" => 1, "TransformerEnd.BaseVoltage" => :BV110, "TransformerEnd.Terminal" => Symbol("Transformer 1"),
        "PowerTransformerEnd.ratedU" => 110, "PowerTransformerEnd.ratedS" => 63, "PowerTransformerEnd.r" => 0.8, "PowerTransformerEnd.x" => 21, "PowerTransformerEnd.g" => 0, "PowerTransformerEnd.b" => 0, "PowerTransformerEnd.connectionKind" => "WindingConnection#Y"),
    ("End 2", "PowerTransformerEnd", "PowerTransformerEnd.PowerTransformer" => :Transformer, "TransformerEnd.endNumber" => 2, "TransformerEnd.BaseVoltage" => :BV20, "TransformerEnd.Terminal" => Symbol("Transformer 2"),
        "PowerTransformerEnd.ratedU" => 21, "PowerTransformerEnd.ratedS" => 63, "PowerTransformerEnd.r" => 0, "PowerTransformerEnd.x" => 0, "PowerTransformerEnd.g" => 0, "PowerTransformerEnd.b" => 0, "PowerTransformerEnd.connectionKind" => "WindingConnection#D"),
    ("Tap changer", "RatioTapChanger", "RatioTapChanger.TransformerEnd" => Symbol("End 1"), "TapChanger.lowStep" => -9, "TapChanger.highStep" => 9, "TapChanger.neutralStep" => 0, "TapChanger.normalStep" => 0,
        "TapChanger.neutralU" => 110, "RatioTapChanger.stepVoltageIncrement" => 1.5, "TapChanger.ltcFlag" => true, "TapChanger.TapChangerControl" => Symbol("Tap control")),
    ("Tap control", "TapChangerControl", "RegulatingControl.Terminal" => Symbol("Transformer 2"), "RegulatingControl.mode" => "RegulatingControlModeKind#voltage"),
    ("Load", "ConformLoad", "Equipment.EquipmentContainer" => :B20),
    ("Capacitor", "LinearShuntCompensator", "Equipment.EquipmentContainer" => :B20, "ShuntCompensator.nomU" => 20, "ShuntCompensator.maximumSections" => 4, "ShuntCompensator.normalSections" => 1, "LinearShuntCompensator.bPerSection" => 0.005, "LinearShuntCompensator.gPerSection" => 0),
    (("$unit", "ThermalGeneratingUnit", "Equipment.EquipmentContainer" => station, "GeneratingUnit.minOperatingP" => 0, "GeneratingUnit.maxOperatingP" => power, "GeneratingUnit.initialP" => 10) for (unit, station, power) in (("Unit A", :A, 200), ("Unit B", :B, 50)))...,
    ("Generator A", "SynchronousMachine", "Equipment.EquipmentContainer" => :A110, "RotatingMachine.GeneratingUnit" => Symbol("Unit A"), "RotatingMachine.ratedS" => 250, "SynchronousMachine.minQ" => -100, "SynchronousMachine.maxQ" => 100,
        "RegulatingCondEq.RegulatingControl" => Symbol("Control A"), "SynchronousMachine.type" => "SynchronousMachineKind#generator"),
    ("Generator B", "SynchronousMachine", "Equipment.EquipmentContainer" => :B110, "RotatingMachine.GeneratingUnit" => Symbol("Unit B"), "RotatingMachine.ratedS" => 60, "SynchronousMachine.minQ" => 0, "SynchronousMachine.maxQ" => 5,
        "RegulatingCondEq.RegulatingControl" => Symbol("Control B"), "SynchronousMachine.type" => "SynchronousMachineKind#generator"),
    (("Control $name", "RegulatingControl", "RegulatingControl.Terminal" => Symbol("Generator $name 1"), "RegulatingControl.mode" => "RegulatingControlModeKind#voltage") for name in ("A", "B"))...,
    (("$equipment $number", "Terminal", "Terminal.ConductingEquipment" => Symbol(equipment), "Terminal.ConnectivityNode" => node, "ACDCTerminal.sequenceNumber" => number) for (equipment, number, node) in (
        ("Line 1", 1, :NA), ("Line 1", 2, :NB), ("Line 2", 1, :NA), ("Line 2", 2, :NB), ("Transformer", 1, :NB), ("Transformer", 2, :NL), ("Load", 1, :NL), ("Capacitor", 1, :NL),
        ("Breaker", 1, :NS), ("Breaker", 2, :NA), ("Generator A", 1, :NS), ("Generator B", 1, :NB)))...,
    ("PATL", "OperationalLimitType", "OperationalLimitType.kind" => "LimitKind#patl", "OperationalLimitType.isInfiniteDuration" => true),
    ("TATL", "OperationalLimitType", "OperationalLimitType.kind" => "LimitKind#tatl", "OperationalLimitType.isInfiniteDuration" => false, "OperationalLimitType.acceptableDuration" => 600),
    (("Limits $line", "OperationalLimitSet", "OperationalLimitSet.Terminal" => Symbol("$line 1")) for line in ("Line 1", "Line 2"))...,
    (("$type $line", "CurrentLimit", "OperationalLimit.OperationalLimitSet" => Symbol("Limits $line"), "OperationalLimit.OperationalLimitType" => type, "CurrentLimit.normalValue" => value) for line in ("Line 1", "Line 2") for (type, value) in (:PATL => 250, :TATL => 400))...,
]

const STATE = [
    ("Breaker", "Breaker", "Switch.open" => false),
    ("Load", "ConformLoad", "EnergyConsumer.p" => 60, "EnergyConsumer.q" => 20),
    ("Capacitor", "LinearShuntCompensator", "ShuntCompensator.sections" => 1, "RegulatingCondEq.controlEnabled" => false),
    ("Tap changer", "RatioTapChanger", "TapChanger.step" => 0, "TapChanger.controlEnabled" => true),
    ("Tap control", "TapChangerControl", "RegulatingControl.enabled" => true, "RegulatingControl.discrete" => true, "RegulatingControl.targetValue" => 20.5, "RegulatingControl.targetDeadband" => 0.5, "RegulatingControl.targetValueUnitMultiplier" => "UnitMultiplier#k"),
    ("Generator A", "SynchronousMachine", "RotatingMachine.p" => -40, "RotatingMachine.q" => 0, "RegulatingCondEq.controlEnabled" => true, "SynchronousMachine.referencePriority" => 1, "SynchronousMachine.operatingMode" => "SynchronousMachineOperatingMode#generator"),
    ("Generator B", "SynchronousMachine", "RotatingMachine.p" => -10, "RotatingMachine.q" => 0, "RegulatingCondEq.controlEnabled" => true, "SynchronousMachine.referencePriority" => 0, "SynchronousMachine.operatingMode" => "SynchronousMachineOperatingMode#generator"),
    (("Control $name", "RegulatingControl", "RegulatingControl.enabled" => true, "RegulatingControl.discrete" => false, "RegulatingControl.targetValue" => value, "RegulatingControl.targetValueUnitMultiplier" => "UnitMultiplier#k") for (name, value) in ("A" => 112, "B" => 111))...,
]

"A Jelly document with the objects of a table. `change` can give a different line, or nothing to remove the line."
function document(table; change = identity)
    writer = QuadWriter()
    for line in Iterators.filter(!isnothing, change(line) for line in table)
        name, class, properties = line[1], line[2], line[3:end]
        add!(property, value, is_literal) = quad!(writer, id(name), property, value, "urn:example"; is_literal)
        add!("http://www.w3.org/1999/02/22-rdf-syntax-ns#type", CIM * class, false)
        add!(CIM * "IdentifiedObject.mRID", mrid(name), true)
        add!(CIM * "IdentifiedObject.name", name, true)
        for (property, value) in properties
            value isa Symbol ? add!(CIM * property, id(String(value)), false) : value isa String ? add!(CIM * property, CIM * replace(value, '#' => '.'), false) : add!(CIM * property, string(value), true)
        end
    end
    return finish!(writer)
end

"The grid with two parts. The lines end at the open breaker, thus the generator B alone supplies the load."
function in_two_parts(line)
    line[1] == "Breaker" && line[2] == "Breaker" && return (line[1:2]..., "Switch.normalOpen" => true, "Switch.open" => true)
    node = get(Dict("Line 1 2" => :NS, "Line 2 2" => :NS, "Generator A 1" => :NA), line[1], nothing)
    return node === nothing ? line : (line[1:3]..., "Terminal.ConnectivityNode" => node, line[5:end]...)
end

"An NMM service with the grid. The channel gets the documents that a module sends."
function service(; graphs = Dict("EQ" => document(EQUIPMENT), "SSH" => document(STATE)), missing_objects = [])
    received = Channel{Vector{UInt8}}(Inf)
    model(profile) = (model = "cgmes:model:$profile:grid", profile, mas = AUTHORITY, scenarioTime = TIME, data = "cgmes:model:$profile:grid", revision = "1")
    server = HTTP.serve!("127.0.0.1", 0) do request
        path = HTTP.URI(request.target).path
        endswith(path, "/context") && return HTTP.Response(200, ["Content-Type" => "application/json"], JSON.json((models = [model(profile) for profile in sort!(collect(keys(graphs)))], missing = [], missingObjects = missing_objects)))
        if endswith(path, "/sparql")
            profile = match(r"cgmes:file:([A-Z]+):", String(request.body))[1]
            return HTTP.Response(200, ["Content-Type" => "application/x-jelly-rdf"], graphs[profile])
        end
        put!(received, Vector{UInt8}(request.body))
        return HTTP.Response(204)
    end
    return server, "http://127.0.0.1:$(HTTP.port(server))", received
end

end
