# The tests of the Sparlectra module:
# julia --project=src/sparlectra --threads=3,1 tests/sparlectra/runtests.jl
using CimnemomSparlectra
using CimnemomSparlectra: Capacity, Calculations, Client, Example, Grid, Jelly, Limits, Loading, Outages, Parameters, PowerFlow, Results, Settings, call, calculate_example, handler
import HTTP
import Logging
import Sparlectra
import UUIDs
using Test

const CIM = Example.CIM

options(; values...) = Parameters.options(Parameters.examine(Dict(string(name) => string(value) for (name, value) in values)))

function triples(document)
    result = NTuple{3,String}[]
    Jelly.read_triples((subject, predicate, object, is_literal) -> push!(result, (string(subject), string(predicate), string(object))), document, string)
    return result
end

function store(; equipment = identity, state = identity, topology = nothing, tables = (Example.EQUIPMENT, Example.STATE))
    result = Grid.store_of()
    documents = [(:EQ, Example.document(tables[1]; change = equipment)), (:SSH, Example.document(tables[2]; change = state))]
    topology === nothing || push!(documents, (:TP, Example.document(topology)))
    for (profile, document) in documents
        result = Grid.add!(result, Grid.read_objects(document, string(profile)), string(profile), profile, Example.AUTHORITY)
    end
    return result
end

function solve(data, options)
    nodes = Grid.calculate_topology!(data)
    network = PowerFlow.import_network(data, nodes, options)
    iterations = PowerFlow.solve!(network.case, options)
    iterations === nothing || Sparlectra.distributeBusResults!(network.imported.net)
    return network, iterations
end

"Change one property of one line of a table."
with(name, property, value) = line -> line[1] == name && any(item -> item isa Pair && first(item) == property, line) ? map(item -> item isa Pair && first(item) == property ? property => value : item, line) : line

"A second transformer with a tap changer and a control of its own. It is parallel to the first one."
function with_second_transformer(table)
    names = ("Transformer", "End 1", "End 2", "Tap changer", "Tap control", "Transformer 1", "Transformer 2")
    rename(value) = value isa Symbol && String(value) in names ? Symbol(value, " B") : value
    copies = [(line[1] * " B", line[2], (first(item) => rename(last(item)) for item in line[3:end])...) for line in table if line[1] in names]
    return [table; copies]
end
"A second breaker in the station B. It is in service."
const SECOND_BREAKER = ([Example.EQUIPMENT; ("NX", "ConnectivityNode", "ConnectivityNode.ConnectivityNodeContainer" => :B110); ("Breaker 2", "Breaker", "Equipment.EquipmentContainer" => :B110, "Switch.normalOpen" => false, "Switch.retained" => false);
        [("Breaker 2 $number", "Terminal", "Terminal.ConductingEquipment" => Symbol("Breaker 2"), "Terminal.ConnectivityNode" => node, "ACDCTerminal.sequenceNumber" => number) for (number, node) in ((1, :NB), (2, :NX))]],
    [Example.STATE; ("Breaker 2", "Breaker", "Switch.open" => false, "Equipment.inService" => true)])
"The breaker is closed, but it is out of service."
out_of_service(line) = line[1] == "Breaker" ? (line..., "Equipment.inService" => false) : line

"A static var compensator at the load, with a control of the voltage"
compensator(; is_on = true, is_enabled = true) = ([Example.EQUIPMENT; ("Compensator", "StaticVarCompensator", "Equipment.EquipmentContainer" => :B20, "StaticVarCompensator.capacitiveRating" => 10, "StaticVarCompensator.inductiveRating" => -10, "StaticVarCompensator.slope" => 0, "RegulatingCondEq.RegulatingControl" => Symbol("Control C"));
        ("Compensator 1", "Terminal", "Terminal.ConductingEquipment" => :Compensator, "Terminal.ConnectivityNode" => :NL, "ACDCTerminal.sequenceNumber" => 1); ("Control C", "RegulatingControl", "RegulatingControl.Terminal" => Symbol("Compensator 1"), "RegulatingControl.mode" => "RegulatingControlModeKind#voltage")],
    [Example.STATE; ("Compensator", "StaticVarCompensator", "StaticVarCompensator.q" => 0, "RegulatingCondEq.controlEnabled" => is_on); ("Control C", "RegulatingControl", "RegulatingControl.enabled" => is_enabled, "RegulatingControl.discrete" => false, "RegulatingControl.targetValue" => 21, "RegulatingControl.targetValueUnitMultiplier" => "UnitMultiplier#k")])

unit_of(network, name, net = network.imported.net) = net.prosumpsVec[network.imported.element_by_mrid["_" * Example.mrid(name)][2]]
"The part of the imbalance that a generator compensates"
part(network, name, net = network.imported.net) = (unit = unit_of(network, name, net); something(unit.pRes, unit.pVal) - unit.pVal)

bus(network, name) = network.imported.net.busDict[network.imported.topo.bus_name[only(mrid for mrid in network.nodes if network.imported.store.objects[mrid].attrs[:name] == name)]]
voltage(network, name) = abs(PowerFlow.state(network.imported.net).voltages[bus(network, name)])

Logging.with_logger(Logging.NullLogger()) do
    @testset "Jelly" begin
        # [utest->dsn~sparlectra-data~3]
        writer = Jelly.QuadWriter()
        expected = [("urn:s$(i % 7)", "http://example.org/p#$(i % 3)", i % 2 == 0 ? "text ä $i" : "http://example.org/o/$i") for i in 1:5000]
        for (i, (subject, predicate, object)) in enumerate(expected)
            Jelly.quad!(writer, subject, predicate, object, "urn:graph"; is_literal = i % 2 == 0)
        end
        @test triples(Jelly.finish!(writer)) == expected
    end

    @testset "Topology" begin
        # [utest->dsn~sparlectra-data~3]
        data = store()
        nodes = Grid.calculate_topology!(data)
        # The closed breaker connects two of the four connectivity nodes.
        @test length(nodes) == 3
        @test all(node -> haskey(data.objects[node].refs, :BaseVoltage), nodes)
        # The same data gives the same identifiers.
        @test Grid.calculate_topology!(store()) == nodes
        is_opened = store(; state = with("Breaker", "Switch.open", true))
        @test length(Grid.calculate_topology!(is_opened)) == 4
        no_nodes = Grid.read_objects(Example.document(Example.EQUIPMENT; change = line -> line[2] == "ConnectivityNode" ? nothing : line[2] == "Terminal" ? line[[1:3; 5]] : line), "EQ")
        @test Grid.is_input(no_nodes)
        @test !Grid.is_input(Grid.read_objects(Example.document(Example.EQUIPMENT), "EQ"))
    end

    @testset "Equipment out of service" begin
        # [utest->dsn~sparlectra-switch-service~1]
        loaded(change; tables = (Example.EQUIPMENT, Example.STATE)) = (data = store(; tables, state = change); (data, Grid.calculate_topology!(data)))
        # A closed switch that is out of service does not conduct, also if it is the only switch or if no switch is in service.
        @test length(last(loaded(identity))) == 3
        @test length(last(loaded(out_of_service))) == 4
        @test length(last(loaded(out_of_service; tables = SECOND_BREAKER))) == 4
        @test length(last(loaded(line -> line[1] == "Breaker" ? (line..., "Equipment.inService" => true) : line))) == 3
        # XML Schema permits 1 and 0 for true and false.
        @test length(last(loaded(line -> line[1] == "Breaker" ? (line..., "Equipment.inService" => 0) : line))) == 4
        @test length(last(loaded(with("Breaker", "Switch.open", 1)))) == 4

        # An SSH model can use the general class for equipment that has no other value in it. Then the class comes from the EQ model.
        general(names, value) = [Example.STATE; [(name, "Equipment", "Equipment.inService" => value) for name in names]]
        for value in (false, 0)
            network, iterations = solve(store(; tables = (Example.EQUIPMENT, general(["Line 1"], value))), options())
            line(name) = network.imported.net.branchVec[network.imported.element_by_mrid["_" * Example.mrid(name)][2]]
            state = PowerFlow.state(network.imported.net)
            flow(name) = haskey(network.imported.element_by_mrid, "_" * Example.mrid(name)) ? abs(PowerFlow.flow(state, network.imported.element_by_mrid["_" * Example.mrid(name)][2], :from)) : 0.0
            @test iterations > 0 && flow("Line 1") == 0 && flow("Line 2") > 30
            @test Sparlectra.branch_terminal_state(line("Line 2")) === :closed
        end
        # All objects of a kind can be out of service at the same time. The part behind them then has no voltage.
        network, _ = solve(store(; tables = (Example.EQUIPMENT, general(["Transformer"], false))), options())
        @test voltage(network, "NL") == 0 && voltage(network, "NB") > 1
        without(name) = first(solve(store(; state = line -> line[1] == name ? (line..., "Equipment.inService" => false) : line), options()))
        units(network, is_generator) = count(unit -> Sparlectra.isGenerator(unit) == is_generator, network.imported.net.prosumpsVec)
        @test units(without("Load"), false) == 0 && units(without("Load"), true) == 2
        @test units(without("Generator B"), true) == 1 && units(without("Generator B"), false) == 1
        network, _ = solve(store(), options())
        @test voltage(without("Capacitor"), "NL") < voltage(network, "NL") - 1e-4
        # 1 is in service, and 0 is not. Only the boolean values change.
        network, _ = solve(store(; state = line -> line[1] == "Generator A" ? (line..., "Equipment.inService" => 1) : line[1] == "Generator B" ? (line..., "Equipment.inService" => 0) : line), options())
        @test units(network, true) == 1 && haskey(network.imported.element_by_mrid, "_" * Example.mrid("Generator A"))
        @test network.imported.store.objects["_" * Example.mrid("Capacitor")].attrs[:sections] == "1"
    end

    @testset "Power flow" begin
        # [utest->dsn~sparlectra-power-flow~3]
        network, iterations = solve(store(), options())
        @test iterations > 0
        @test voltage(network, "NA") ≈ 112 / 110 atol = 1e-6
        @test voltage(network, "NB") ≈ 111 / 110 atol = 1e-6
        state = PowerFlow.state(network.imported.net)
        # Two equal lines have the same flow.
        flows = [PowerFlow.flow(state, network.imported.element_by_mrid["_" * Example.mrid(line)][2], :from) for line in ("Line 1", "Line 2")]
        @test flows[1] ≈ flows[2]
        @test 15 < real(flows[1]) < 30
        # The larger generator compensates four times as much.
        status = Sparlectra.rectangular_pf_status(network.imported.net)
        @test status.distributed_slack_active && 10 < status.distributed_slack_lambda_p_mw < 11

        # Without enough reactive power, the generator does not reach its voltage.
        network, _ = solve(store(; state = with("Control B", "RegulatingControl.targetValue", 118)), options())
        @test voltage(network, "NB") < 118 / 110 - 0.01
        control = only(control for control in network.case.controls if control.node == bus(network, "NB"))
        @test control.side === :high
        @test sum(unit -> unit.qRes, control.units) ≈ 5 atol = 0.1
        @test PowerFlow.wrong_voltages(network.case) == 0
        network, _ = solve(store(; state = with("Control B", "RegulatingControl.targetValue", 118)), options(; useReactiveLimits = false))
        @test voltage(network, "NB") ≈ 118 / 110 atol = 1e-6

        # The minimum is 0, and not the negative value of the maximum.
        network, _ = solve(store(; state = with("Control B", "RegulatingControl.targetValue", 100)), options())
        @test only(control.side for control in network.case.controls if control.node == bus(network, "NB")) === :low

        # Equal limits fix the reactive power.
        fixed = line -> with("Generator B", "SynchronousMachine.minQ", 20)(with("Generator B", "SynchronousMachine.maxQ", 20)(line))
        network, _ = solve(store(; equipment = fixed), options())
        unit = only(only(control.units) for control in network.case.controls if control.node == bus(network, "NB"))
        @test (unit.minQ, unit.maxQ) == (20, 20)
        @test unit.qRes ≈ 20 atol = 0.1

        # A generator can control the voltage of a different node.
        remote = with("Control A", "RegulatingControl.Terminal", Symbol("Transformer 2"))
        change = line -> with("Generator B", "RegulatingCondEq.controlEnabled", false)(with("Control A", "RegulatingControl.targetValue", 20.4)(line))
        network, _ = solve(store(; equipment = remote, state = change), options())
        @test voltage(network, "NL") ≈ 20.4 / 20 atol = 2e-4

        # A grid with two parts has one reference for the angles in each part.
        network, iterations = solve(store(; equipment = Example.in_two_parts, state = Example.in_two_parts), options())
        @test iterations > 0 && length(network.case.references) == 2

        # A generator at the wrong limit is in the result, but not a generator with a fixed reactive power.
        network, iterations = solve(store(; state = with("Control B", "RegulatingControl.targetValue", 118)), options())
        control = only(control for control in network.case.controls if control.node == bus(network, "NB"))
        PowerFlow.set_side!(network.imported.net, control, :low)
        @test ("Generators that do not reach their voltage", "1") in [(item.name, item.value) for item in Calculations.balance(network, iterations, options())]
        only(control.units).minQ = 5
        @test PowerFlow.wrong_voltages(network.case) == 0

        # A load that the lines cannot supply has no solution.
        @test last(solve(store(; state = with("Load", "EnergyConsumer.p", 3000)), options())) === nothing
    end

    @testset "Imbalance" begin
        # [utest->dsn~sparlectra-imbalance~1]
        # The generator B is at its limit, or it has no voltage control. In both cases, it compensates its part.
        states = [with("Control B", "RegulatingControl.targetValue", 118), with("Generator B", "RegulatingCondEq.controlEnabled", false)]
        keys_and_ratios = ("PROPORTIONAL_TO_GENERATION_P_MAX" => 200 / 50, "PROPORTIONAL_TO_GENERATION_P" => 40 / 20, "PROPORTIONAL_TO_GENERATION_REMAINING_MARGIN" => 160 / 30)
        for change in states, (balanceType, ratio) in keys_and_ratios
            network, _ = solve(store(; state = line -> with("Generator B", "RotatingMachine.p", -20)(change(line))), options(; balanceType))
            @test !unit_of(network, "Generator B").isRegulated && part(network, "Generator B") > 0.01
            @test part(network, "Generator A") / part(network, "Generator B") ≈ ratio atol = 1e-4
        end
        # A generator without power is not in operation.
        network, _ = solve(store(; state = with("Generator B", "RotatingMachine.p", 0)), options())
        @test part(network, "Generator B") == 0 && part(network, "Generator A") > 20
        # Without a distribution, only the reference compensates the imbalance.
        network, _ = solve(store(; state = states[1]), options(; distributedSlack = false))
        @test part(network, "Generator B") ≈ 0 atol = 1e-6

        # The factors come from the data if the user wants this.
        factors = (line -> line[1] in ("Unit A", "Unit B") ? (line..., "GeneratingUnit.normalPF" => line[1] == "Unit A" ? 1 : 3) : line)
        network, _ = solve(store(; equipment = factors, state = states[1]), options(; balanceType = "PROPORTIONAL_TO_GENERATION_PARTICIPATION_FACTOR"))
        @test part(network, "Generator B") / part(network, "Generator A") ≈ 3 atol = 1e-4

        # The exchange with a different grid has a fixed power.
        exchange = ([Example.EQUIPMENT; ("Exchange", "EquivalentInjection", "Equipment.EquipmentContainer" => :B20, "EquivalentInjection.minP" => 0, "EquivalentInjection.maxP" => 100); ("Exchange 1", "Terminal", "Terminal.ConductingEquipment" => :Exchange, "Terminal.ConnectivityNode" => :NL, "ACDCTerminal.sequenceNumber" => 1)],
            [Example.STATE; ("Exchange", "EquivalentInjection", "EquivalentInjection.p" => -5, "EquivalentInjection.q" => 0, "EquivalentInjection.regulationStatus" => false)])
        network, _ = solve(store(; tables = exchange), options())
        @test part(network, "Exchange") == 0
        @test part(network, "Generator A") / part(network, "Generator B") ≈ 4 atol = 1e-4

        # The same rule applies after an outage, and with the control of tap changers.
        # [utest->dsn~sparlectra-outages~2]
        network, _ = solve(store(; state = states[1]), options(; tapChangerControlOn = true))
        @test part(network, "Generator A") / part(network, "Generator B") ≈ 4 atol = 1e-4
        case = deepcopy(network.case)
        PowerFlow.open!(case.net.branchVec[network.imported.element_by_mrid["_" * Example.mrid("Line 1")][2]])
        @test PowerFlow.solve!(case, options(; tapChangerControlOn = true); starts = (:previous => false,), before = last(PowerFlow.parts_of(network.imported.net))) > 0
        Sparlectra.distributeBusResults!(case.net)
        @test only(control.side for control in case.controls if control.node == bus(network, "NB")) === :high
        @test part(network, "Generator A", case.net) / part(network, "Generator B", case.net) ≈ 4 atol = 1e-4
        @test part(network, "Generator B", case.net) > part(network, "Generator B")
    end

    @testset "Compensators" begin
        # [utest->dsn~sparlectra-compensators~1]
        # The target is 5 % above the nominal voltage. This is not an error of the data.
        network, _ = solve(store(; tables = compensator()), options())
        @test voltage(network, "NL") ≈ 21 / 20 atol = 1e-6
        power = unit_of(network, "Compensator").qRes
        @test 1 < abs(power) < 40
        # At its limit, the compensator does not control the voltage.
        weak(line) = with("Compensator", "StaticVarCompensator.capacitiveRating", 200)(with("Compensator", "StaticVarCompensator.inductiveRating", -200)(line))
        network, _ = solve(store(; tables = compensator(), equipment = weak), options())
        @test voltage(network, "NL") < 21 / 20 - 0.001
        @test unit_of(network, "Compensator").qRes ≈ 2 atol = 0.02
        # The SSH model can stop the control.
        for tables in (compensator(; is_on = false), compensator(; is_enabled = false))
            network, _ = solve(store(; tables), options())
            @test unit_of(network, "Compensator").qRes ≈ 0 atol = 1e-6
        end
        # In old data, the compensator itself contains the mode and the voltage. They have no effect if a control object exists.
        own(value) = line -> line[1] == "Compensator" && any(item -> item isa Pair && first(item) == "StaticVarCompensator.slope", line) ? (line..., "StaticVarCompensator.sVCControlMode" => "SVCControlMode#voltage", "StaticVarCompensator.voltageSetPoint" => value) : line
        without_control(value) = line -> filter(item -> !(item isa Pair && first(item) == "RegulatingCondEq.RegulatingControl" && line[1] == "Compensator"), own(value)(line))
        for value in (20, 21)
            old, _ = solve(store(; tables = compensator(), equipment = without_control(value)), options())
            @test unit_of(old, "Compensator").isRegulated
            @test voltage(old, "NL") ≈ value / 20 atol = 1e-6
            network, _ = solve(store(; tables = compensator(; is_enabled = false), equipment = own(value)), options())
            @test !unit_of(network, "Compensator").isRegulated
            @test unit_of(network, "Compensator").qRes ≈ 0 atol = 1e-6
        end
        # A compensator is not a generator, thus it compensates no active power.
        @test part(network, "Compensator") == 0
    end

    @testset "Tap changers" begin
        # [utest->dsn~sparlectra-power-flow~3]
        # [utest->dsn~sparlectra-outages~2]
        # Two parallel transformers have different controls for the same voltage. They make the same steps.
        tables = with_second_transformer.((Example.EQUIPMENT, Example.STATE))
        target = with("Tap control", "RegulatingControl.targetValue", 21.8)
        data = store(; tables, state = target)
        network, _ = solve(data, options(; tapChangerControlOn = true))
        net = network.imported.net
        @test PowerFlow.wrong_taps(net) == 0
        @test voltage(network, "NL") ≈ 21.8 / 20 atol = 0.0125
        without, _ = solve(data, options())
        ratio(network, name) = network.imported.net.branchVec[network.imported.element_by_mrid["_" * Example.mrid(name)][2]].tap_ratio
        @test ratio(network, "Transformer") == ratio(network, "Transformer B") != ratio(without, "Transformer")
        # The positions are complete steps.
        statements = triples(Results.document(network, PowerFlow.state(net), Results.Header(Example.AUTHORITY, Example.TIME, String[])))
        positions = [item[3] for item in statements if item[2] == CIM * "SvTapStep.position"]
        @test length(positions) == 2 && allequal(positions) && tryparse(Int, positions[1]) !== nothing
        # If the first transformer fails, the second one controls the voltage alone.
        case = deepcopy(network.case)
        leader = only(control for control in Sparlectra.tap_controllers(case.net) if control.enabled)
        failed = leader.trafo
        PowerFlow.open!(PowerFlow.find_trafo_branch(case.net, failed))
        @test PowerFlow.solve!(case, options(; tapChangerControlOn = true); starts = (:previous => false,), before = last(PowerFlow.parts_of(net))) > 0
        @test leader.trafo != failed && PowerFlow.wrong_taps(case.net) == 0
        # The module can go back to an earlier state. Then the positions and the powers are also the earlier ones.
        case, state = deepcopy(network.case), deepcopy(network.case)
        for control in Sparlectra.tap_controllers(case.net)
            control.target_vm_pu = 1.0
        end
        @test PowerFlow.solve!(case, options(; tapChangerControlOn = true)) > 0
        ratios(item) = [branch.tap_ratio for branch in item.net.branchVec]
        share(item) = Sparlectra.rectangular_pf_status(item.net).distributed_slack_lambda_p_mw
        @test ratios(case) != ratios(state) && share(case) != share(state)
        network_before = case.net
        PowerFlow.restore!(case, state)
        @test case.net === network_before && ratios(case) == ratios(state) && share(case) == share(state)
        @test all(control -> all(unit -> any(other -> other === unit, case.net.prosumpsVec), control.units), case.controls)
        # If a method has no solution, the next one starts with the first positions, also without reactive limits.
        for useReactiveLimits in (true, false)
            settings = options(; tapChangerControlOn = true, maxIterations = 3, useReactiveLimits)
            data = store(; state = with("Tap control", "RegulatingControl.targetValue", 23))
            network = PowerFlow.import_network(data, Grid.calculate_topology!(data), settings)
            positions = ratios(network.case)
            @test PowerFlow.solve!(network.case, settings) === nothing && ratios(network.case) == positions
        end
        # The permitted range of the voltage is smaller than one step. Thus the tap changer would go up and down without an end.
        network, iterations = solve(store(; state = with("Tap control", "RegulatingControl.targetDeadband", 0.02)), options(; tapChangerControlOn = true))
        @test iterations > 0 && abs(voltage(network, "NL") - 20.5 / 20) < 0.0125
        @test only(Sparlectra.tap_controllers(network.imported.net)).locked && PowerFlow.wrong_taps(network.imported.net) == 1
        # The next calculation starts without this stop.
        only(Sparlectra.tap_controllers(network.imported.net)).deadband_vm_pu = 0.0125
        @test PowerFlow.solve!(network.case, options(; tapChangerControlOn = true)) > 0
        @test !only(Sparlectra.tap_controllers(network.imported.net)).locked && PowerFlow.wrong_taps(network.imported.net) == 0
        # The result shows a voltage that the tap changers cannot reach.
        network, iterations = solve(store(; tables, state = with("Tap control", "RegulatingControl.targetValue", 30)), options(; tapChangerControlOn = true))
        @test ("Voltages that the tap changers do not reach", "1") in [(item.name, item.value) for item in Calculations.balance(network, iterations, options())]
    end

    @testset "Limits and outages" begin
        # [utest->dsn~sparlectra-limits~1]
        # [utest->dsn~sparlectra-outages~2]
        network, _ = solve(store(), options())
        state = PowerFlow.state(network.imported.net)
        checks = Limits.checks_of(network)
        values = Limits.loadings(checks, state)
        @test length(values) == 2 && isempty(Limits.violations_of(checks, state, values))
        task_local_storage(:sparlectra_abort_token, Threads.Atomic{Bool}(false))
        outages, _ = Outages.examine_outages(network, checks, options(), state, (_, _) -> nothing, 2)
        @test [outage.name for outage in outages] == ["Line 1", "Line 2", "Transformer"]
        overload = only(outages[1].violations)
        @test (overload.name, overload.kind, overload.unit, overload.limit, overload.permittedSeconds) == ("Line 2", "OVERLOAD", "A", 250.0, 600)
        @test overload.percent > 100
        @test outages[3].lostLoad == 60
        # The network of the first calculation stays the same.
        @test Limits.loadings(checks, PowerFlow.state(network.imported.net)) == values
        only_lines, amounts = Outages.examine_outages(network, checks, options(; outageKinds = "LINE"), state, (_, _) -> nothing, 1)
        @test amounts[1] == ("Examined outages", "2", nothing) && length(only_lines) == 2

        # The exchange with a different grid is not a generator.
        exchange = ([Example.EQUIPMENT; ("Exchange", "EquivalentInjection", "Equipment.EquipmentContainer" => :B20); ("Exchange 1", "Terminal", "Terminal.ConductingEquipment" => :Exchange, "Terminal.ConnectivityNode" => :NL, "ACDCTerminal.sequenceNumber" => 1)],
            [Example.STATE; ("Exchange", "EquivalentInjection", "EquivalentInjection.p" => -30, "EquivalentInjection.q" => 0, "EquivalentInjection.regulationStatus" => false)])
        network, _ = solve(store(; tables = exchange), options())
        @test voltage(network, "NL") > 0 && length(network.imported.net.prosumpsVec) == 4
        outages, _ = Outages.examine_outages(network, Limits.checks_of(network), options(; outageKinds = "TRANSFORMER"), PowerFlow.state(network.imported.net), (_, _) -> nothing, 1)
        @test only((item.lostLoad, item.lostGeneration) for item in outages) == (60, 0)

        # A limit for a short time below the permanent one has no effect.
        low = store(; equipment = line -> with("PATL Line 1", "CurrentLimit.normalValue", 100)(with("TATL Line 1", "CurrentLimit.normalValue", 50)(line)))
        network, _ = solve(low, options())
        checks, state = Limits.checks_of(network), PowerFlow.state(network.imported.net)
        violation = only(Limits.violations_of(checks, state, Limits.loadings(checks, state)))
        @test violation.name == "Line 1" && violation.limit == 100 && violation.permittedSeconds === nothing
        # The module compares the voltages with the limits of the voltage level.
        network, _ = solve(store(; equipment = with("A110", "VoltageLevel.highVoltageLimit", 111)), options())
        checks, state = Limits.checks_of(network), PowerFlow.state(network.imported.net)
        violation = only(Limits.violations_of(checks, state, Limits.loadings(checks, state)))
        @test (violation.name, violation.kind, violation.value, violation.unit) == ("A, A110", "HIGH_VOLTAGE", 112.0, "kV")
    end

    @testset "Results" begin
        # [utest->dsn~sparlectra-results~1]
        network, _ = solve(store(), options())
        header = Results.Header(Example.AUTHORITY, Example.TIME, ["cgmes:model:EQ:grid#1"])
        state = PowerFlow.state(network.imported.net)
        statements = triples(Results.document(network, state, header))
        amount(class) = count(item -> item[2] == Grid.TYPE && item[3] == CIM * class, statements)
        @test amount("SvVoltage") == amount("TopologicalNode") == 3
        @test amount("SvPowerFlow") == 10 && amount("SvTapStep") == 1 && amount("SvShuntCompensatorSections") == 1 && amount("TopologicalIsland") == 1
        value(class, reference, name, property) = parse(Float64, only(item[3] for item in statements if item[2] == CIM * "$class.$property" && (item[1], CIM * "$class.$reference", Example.id(name)) in statements))
        flow(name) = complex(value("SvPowerFlow", "Terminal", name, "p"), value("SvPowerFlow", "Terminal", name, "q"))
        @test flow("Load 1") ≈ 60 + 20im
        # The sum of the powers at each node is 0.
        for node in (["Line 1 1", "Line 2 1", "Generator A 1"], ["Line 1 2", "Line 2 2", "Transformer 1", "Generator B 1"], ["Transformer 2", "Load 1", "Capacitor 1"])
            @test abs(sum(flow, node)) < 0.01
        end
        @test count(item -> item[2] == Results.MODEL * "Model.scenarioTime" && item[3] == Example.TIME, statements) == 2
        # The next result has the same objects.
        objects(items) = Set(item[1] for item in items if item[2] == Grid.TYPE && !endswith(item[3], "FullModel"))
        @test objects(triples(Results.document(network, state, header))) == objects(statements)
    end

    @testset "Settings" begin
        # [utest->dsn~settings~2]
        # [utest->dsn~limit-settings~1]
        mktempdir() do directory
            file = joinpath(directory, "sparlectra.toml")
            none = Dict{String,String}()
            @test Settings(none; file).timeout == 300
            write(file, "timeout = 60\ncalculations = 5\nnmm-url = \"http://nmm:1/\"\n")
            @test Settings(none; file) == Settings("http://nmm:1", 60, 8083, Capacity(; calculations = 5))
            # A variable has priority.
            @test Settings(Dict("SPARLECTRA_TIMEOUT" => "61"); file) == Settings("http://nmm:1", 61, 8083, Capacity(; calculations = 5))
            @test_throws "The setting SPARLECTRA_TIMEOUT (timeout in $file) has the value 0. It must be from 1 to 86400." Settings(Dict("SPARLECTRA_TIMEOUT" => "0"); file)
            @test_throws "has the value many. It must be from 0 to 10000." Settings(Dict("SPARLECTRA_CALCULATIONS" => "many"); file)
            # [utest->dsn~capability-limits~1]
            # The text of the setting has the same words as the member of the structure.
            for member in fieldnames(Capacity)
                name = "SPARLECTRA_" * uppercase(string(member))
                @test getfield(Settings(Dict(name => "1234"); file).capacity, member) == 1234
                @test_throws "The setting $name" Settings(Dict(name => "-1"); file)
                @test_throws "The setting $name" Settings(Dict(name => "1000000000"); file)
            end
            defaults = Settings(none; file = "absent").capacity
            @test defaults == Capacity(; calculations = max(2, Threads.nthreads(:default) ÷ 3))
            @test occursin(r"^calculations = \d+, networks = 2, .* max-outages = 1000, ", CimnemomSparlectra.text_of(defaults))
        end
    end

    @testset "Interface" begin
        # [utest->dsn~calculation-module-interface~10]
        nmm, nmm_address, received = Example.service()
        capacity = Capacity(; calculations = 2, query_threads = 1)
        engine = Calculations.Engine(capacity)
        server = HTTP.serve!(handler(engine, Settings(nmm_address, 60, 0, capacity)), "127.0.0.1", 0)
        address = "http://127.0.0.1:$(HTTP.port(server))"
        path(id = UUIDs.uuid4()) = "/calculations/$id"
        body(; values...) = merge(Dict{String,Any}("dataset" => "example", "commit" => "1", "branch" => "result", "key" => "key"), Dict(string(name) => value for (name, value) in values))
        try
            status, description = call(address, "GET", "/description")
            @test status == 200 && description["functions"] == ["POWER_FLOW", "OUTAGES"]
            @test all(item -> !isempty(item["title"]) && !isempty(item["description"]) && !isempty(item["group"]), description["parameters"])
            @test description["limits"][1] == Dict("setting" => "sparlectra.max-violations", "value" => 50)
            @test last(description["limits"]) == Dict("setting" => "sparlectra.status-wait", "value" => 20, "unit" => "s")

            state = calculate_example(address, "POWER_FLOW", Dict())
            @test state["status"] == "DONE" && state["result"]["converged"]
            @test issetequal(keys(state["result"]["milliseconds"]), ["load", "calculate", "store"])
            @test any(item -> item[3] == CIM * "SvVoltage", triples(take!(received)))
            state = calculate_example(address, "OUTAGES", Dict("outageKinds" => "LINE"))
            @test state["status"] == "DONE" && length(state["result"]["outages"]) == 2 && !isready(received)

            for (content, message) in ((body(; parameters = Dict("other" => "1")), "There is no parameter other."), (body(; parameters = Dict("maxIterations" => "0")), "maxIterations is not correct"),
                (body(; function_ = 1, dataset = nothing), "The members dataset, commit and key are mandatory"), (merge(body(), Dict("function" => "CAPACITY")), "The module has no function CAPACITY."))
                status, problem = call(address, "PUT", path(), content)
                @test status == 400 && occursin(message, problem["detail"])
            end
            @test first(call(address, "GET", path())) == 404
            @test first(call(address, "GET", "/calculations/1")) == 400
            id = UUIDs.uuid4()
            @test first(call(address, "PUT", path(id), body())) == 202
            @test first(call(address, "PUT", path(id), body())) == 409
            state = calculate_example(address, "POWER_FLOW", Dict("maxIterations" => "1"))
            @test state["status"] == "FAILED" && state["result"]["converged"] == false && occursin("no solution", state["message"])

            # Many calculations at the same time give the same result as one.
            tasks = [Threads.@spawn(calculate_example(address, name, Dict())) for name in repeat(["POWER_FLOW", "POWER_FLOW", "OUTAGES"], 6)]
            results = fetch.(tasks)
            @test all(result -> result["status"] == "DONE", results)
            @test allequal(result["result"]["values"] for result in results[1:3:end])
            @test allequal(result["result"]["outages"] for result in results[3:3:end])
        finally
            Calculations.stop_all!(engine)
            HTTP.forceclose(server)
            HTTP.forceclose(nmm)
        end
    end

    @testset "Small limits" begin
        # [utest->dsn~capability-limits~1]
        # Both lines are too weak if the other one fails, but the report contains only one of these outages.
        nmm, nmm_address, _ = Example.service()
        capacity = Capacity(; calculations = 1, networks = 1, reports = 2, report_threads = 2, waiting_results = 1, report_entries = 1, kept = 1, status_wait = 1, max_outages = 1, max_outage_violations = 1, max_passes = 1, max_control_steps = 1)
        engine = Calculations.Engine(capacity)
        server = HTTP.serve!(handler(engine, Settings(nmm_address, 60, 0, capacity)), "127.0.0.1", 0)
        address = "http://127.0.0.1:$(HTTP.port(server))"
        try
            state = calculate_example(address, "OUTAGES", Dict())
            @test state["status"] == "DONE"
            amount = only(item["value"] for item in state["result"]["values"] if item["name"] == "Outages with a problem")
            @test length(state["result"]["outages"]) == 1 && parse(Int, amount) > 1
            @test all(item -> length(item["violations"]) <= 1, state["result"]["outages"])
            # The memory keeps only one calculation.
            @test calculate_example(address, "OUTAGES", Dict())["status"] == "DONE"
            @test first(call(address, "GET", "/calculations/$(state["id"])")) == 404
        finally
            Calculations.stop_all!(engine)
            HTTP.forceclose(server)
            HTTP.forceclose(nmm)
        end
        # A request for the status ends after its longest time.
        gate = Base.Event()
        slow = HTTP.serve!(_ -> (wait(gate); HTTP.Response(500)), "127.0.0.1", 0)
        engine = Calculations.Engine(capacity)
        request = Calculations.Request(Client.Service("http://127.0.0.1:$(HTTP.port(slow))", "example", "key", 60), Client.Selection("1", "result", String[], nothing, false), nothing, "", options(), true)
        try
            Calculations.start!(engine, "1", request)
            @test Calculations.get_state(engine, "1", "WAITING").status == "LOADING"
            @test 0.9 < @elapsed(Calculations.get_state(engine, "1", "LOADING")) < 10
        finally
            Calculations.stop!(engine, "1")
            notify(gate)
            Calculations.stop_all!(engine)
            HTTP.forceclose(slow)
        end
    end

    @testset "Many time stamps" begin
        # [utest->dsn~sparlectra-imbalance~1]
        # [utest->dsn~sparlectra-data~3]
        # The calculations use the same equipment from the memory, but each one has its own SSH model.
        engine = Calculations.Engine(Capacity(; calculations = 3))
        services = [Example.service(; graphs = Dict("EQ" => Example.document(Example.EQUIPMENT), "SSH" => Example.document(Example.STATE; change = line -> with("Generator B", "RotatingMachine.p", -power)(line[1] == "Breaker" && power == 20 ? out_of_service(line) : line)))) for power in (5, 20, 45)]
        function calculate(place, id)
            request = Calculations.Request(Client.Service(services[place][2], "example", "key", 60), Client.Selection("1", "result", String[], nothing, false), nothing, "", options(; balanceType = "PROPORTIONAL_TO_GENERATION_P"), true)
            Calculations.start!(engine, id, request)
            state = Calculations.get_state(engine, id, nothing)
            while !(state.status in ("DONE", "FAILED"))
                state = Calculations.get_state(engine, id, state.status)
            end
            return [(item.name, item.value) for item in state.result.values]
        end
        try
            alone = [calculate(place, "alone $place") for place in 1:3]
            @test allunique(alone)
            together = fetch.([Threads.@spawn(calculate(mod1(i, 3), "together $i")) for i in 1:18])
            @test all(i -> together[i] == alone[mod1(i, 3)], 1:18)
        finally
            Calculations.stop_all!(engine)
            foreach(service -> HTTP.forceclose(service[1]), services)
        end
    end

    @testset "Topology as an input" begin
        # [utest->dsn~sparlectra-data~3]
        # [utest->dsn~sparlectra-results~1]
        # A grid without connectivity nodes and switches. The TP model contains the connections.
        names = Dict(:NA => "TA", :NS => "TA", :NB => "TB", :NL => "TL")
        equipment = Example.document(Example.EQUIPMENT; change = line -> line[2] in ("ConnectivityNode", "Breaker") || startswith(line[1], "Breaker") ? nothing : line[2] == "Terminal" ? line[[1:3; 5]] : line)
        topology = Example.document([
            [(name, "TopologicalNode", "TopologicalNode.BaseVoltage" => name == "TL" ? :BV20 : :BV110) for name in ("TA", "TB", "TL")];
            [(line[1], "Terminal", "Terminal.TopologicalNode" => Symbol(names[last(line[4])])) for line in Example.EQUIPMENT if line[2] == "Terminal" && !startswith(line[1], "Breaker")]])
        state = Example.document(Example.STATE; change = line -> line[1] == "Breaker" ? nothing : line)
        nmm, nmm_address, _ = Example.service(; graphs = Dict("EQ" => equipment, "SSH" => state, "TP" => topology))
        try
            loaded = Loading.load(Loading.Cache(1), Client.Service(nmm_address, "example", "key", 60), Client.Selection("1", "result", String[], nothing, false))
            @test isempty(loaded.nodes)
            @test any(contains("TP"), loaded.used)
            network = PowerFlow.import_network(loaded.store, loaded.nodes, options())
            @test PowerFlow.solve!(network.case, options()) !== nothing
            statements = triples(Results.document(network, PowerFlow.state(network.imported.net), Results.Header(Example.AUTHORITY, Example.TIME, loaded.used)))
            # The result refers to the given nodes, and it contains no TP model.
            @test count(item -> item[2] == Grid.TYPE && item[3] == CIM * "TopologicalNode", statements) == 0
            @test Set(item[3] for item in statements if item[2] == CIM * "SvVoltage.TopologicalNode") == Set(Example.id.(["TA", "TB", "TL"]))
        finally
            HTTP.forceclose(nmm)
        end
    end

    @testset "Boundary of a grid without connectivity nodes" begin
        # [utest->dsn~sparlectra-data~3]
        # A line of each grid ends at the node X of the boundary. Only the topology tells this.
        data = Grid.store_of()
        for (profile, table) in ((:EQ_BD, [("X", "ConnectivityNode"), ("Y", "ConnectivityNode")]),
            (:EQ, [("A", "Terminal"), ("B", "Terminal"), ("C", "Terminal"), ("D", "Terminal", "Terminal.ConnectivityNode" => :Y), ("Inner", "ConnectivityNode")]),
            (:TP, [("X", "ConnectivityNode", "ConnectivityNode.TopologicalNode" => :TX); ("Inner", "ConnectivityNode", "ConnectivityNode.TopologicalNode" => :TC);
                [(name, "Terminal", "Terminal.TopologicalNode" => node) for (name, node) in (("A", :TX), ("B", :TX), ("C", :TC), ("D", :TX))]]))
            data = Grid.add!(data, Grid.read_objects(Example.document(table), string(profile)), string(profile), profile, Example.AUTHORITY)
        end
        Grid.connect_boundaries!(data)
        expected(name) = string('_', Example.mrid(name))
        node(name) = get(data.objects[expected(name)].refs, :ConnectivityNode, nothing)
        @test node("A") == node("B") == expected("X")
        @test node("C") === nothing
        @test node("D") == expected("Y")
    end

    @testset "Errors and stop" begin
        # [utest->dsn~calculation-module-interface~10]
        input = Example.document(Example.EQUIPMENT; change = line -> line[2] == "ConnectivityNode" ? nothing : line[2] == "Terminal" ? line[[1:3; 5]] : line)
        for (graphs, message) in ((Dict("EQ" => input, "SSH" => Example.document(Example.STATE)), "no TP model"), (Dict("EQ" => input), "The selected data contains no SSH model."))
            nmm, nmm_address, _ = Example.service(; graphs)
            try
                service = Client.Service(nmm_address, "example", "key", 60)
                problem = try
                    Loading.load(Loading.Cache(1), service, Client.Selection("1", "result", String[], nothing, false))
                catch error
                    error
                end
                @test problem isa Grid.Problem && occursin(message, problem.message)
            finally
                HTTP.forceclose(nmm)
            end
        end
        # The valid boundary does not contain an object of the grid.
        nmm, nmm_address, _ = Example.service(; missing_objects = [(object = "urn:uuid:1", neededBy = "cgmes:model:EQ:grid")])
        try
            service = Client.Service(nmm_address, "example", "key", 60)
            problem = try
                Client.context(service, Client.Selection("1", "result", String[], nothing, false))
            catch error
                error
            end
            @test problem isa Grid.Problem && occursin("does not contain the object urn:uuid:1. cgmes:model:EQ:grid uses it.", problem.message)
            @test length(Client.context(service, Client.Selection("1", "result", String[], nothing, true))) == 2
        finally
            HTTP.forceclose(nmm)
        end
        # A service that does not answer, until the user stops the calculation
        gate = Base.Event()
        slow = HTTP.serve!(_ -> (wait(gate); HTTP.Response(500)), "127.0.0.1", 0)
        engine = Calculations.Engine(Capacity(; calculations = 1))
        request = Calculations.Request(Client.Service("http://127.0.0.1:$(HTTP.port(slow))", "example", "key", 60), Client.Selection("1", "result", String[], nothing, false), nothing, "", options(), true)
        try
            Calculations.start!(engine, "1", request)
            @test Calculations.get_state(engine, "1", "WAITING").status == "LOADING"
            Calculations.stop!(engine, "1")
            state = Calculations.get_state(engine, "1", nothing)
            @test state.status == "FAILED" && state.message == "The calculation was stopped."
        finally
            notify(gate)
            Calculations.stop_all!(engine)
            HTTP.forceclose(slow)
        end
    end
end
