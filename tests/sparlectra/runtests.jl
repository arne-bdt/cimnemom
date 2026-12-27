# The tests of the Sparlectra module:
# julia --project=src/sparlectra --threads=3,1 tests/sparlectra/runtests.jl
using CimnemomSparlectra
using CimnemomSparlectra: Calculations, Client, Example, Grid, Jelly, Limits, Loading, Outages, Parameters, PowerFlow, Results, Settings, call, calculate_example, handler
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
bus(network, name) = network.imported.net.busDict[network.imported.topo.bus_name[only(mrid for mrid in network.nodes if network.imported.store.objects[mrid].attrs[:name] == name)]]
voltage(network, name) = abs(PowerFlow.state(network.imported.net).voltages[bus(network, name)])

Logging.with_logger(Logging.NullLogger()) do
    @testset "Jelly" begin
        # [utest->dsn~sparlectra-data~1]
        writer = Jelly.QuadWriter()
        expected = [("urn:s$(i % 7)", "http://example.org/p#$(i % 3)", i % 2 == 0 ? "text ä $i" : "http://example.org/o/$i") for i in 1:5000]
        for (i, (subject, predicate, object)) in enumerate(expected)
            Jelly.quad!(writer, subject, predicate, object, "urn:graph"; is_literal = i % 2 == 0)
        end
        @test triples(Jelly.finish!(writer)) == expected
    end

    @testset "Topology" begin
        # [utest->dsn~sparlectra-data~1]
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

    @testset "Power flow" begin
        # [utest->dsn~sparlectra-power-flow~1]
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

        # A load that the lines cannot supply has no solution.
        @test last(solve(store(; state = with("Load", "EnergyConsumer.p", 3000)), options())) === nothing
    end

    @testset "Tap changers" begin
        # [utest->dsn~sparlectra-power-flow~1]
        # [utest->dsn~sparlectra-outages~1]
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
        # The result shows a voltage that the tap changers cannot reach.
        network, iterations = solve(store(; tables, state = with("Tap control", "RegulatingControl.targetValue", 30)), options(; tapChangerControlOn = true))
        @test ("Voltages that the tap changers do not reach", "1") in [(item.name, item.value) for item in Calculations.balance(network, iterations, options())]
    end

    @testset "Limits and outages" begin
        # [utest->dsn~sparlectra-limits~1]
        # [utest->dsn~sparlectra-outages~1]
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

    @testset "Interface" begin
        # [utest->dsn~calculation-module-interface~7]
        nmm, nmm_address, received = Example.service()
        engine = Calculations.Engine(2)
        server = HTTP.serve!(handler(engine, Settings(nmm_address, 60, 2, 0)), "127.0.0.1", 0)
        address = "http://127.0.0.1:$(HTTP.port(server))"
        path(id = UUIDs.uuid4()) = "/calculations/$id"
        body(; values...) = merge(Dict{String,Any}("dataset" => "example", "commit" => "1", "branch" => "result", "key" => "key"), Dict(string(name) => value for (name, value) in values))
        try
            status, description = call(address, "GET", "/description")
            @test status == 200 && description["functions"] == ["POWER_FLOW", "OUTAGES"]
            @test all(item -> !isempty(item["title"]) && !isempty(item["description"]) && !isempty(item["group"]), description["parameters"])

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

    @testset "Topology as an input" begin
        # [utest->dsn~sparlectra-data~1]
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

    @testset "Errors and stop" begin
        # [utest->dsn~calculation-module-interface~7]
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
        # A service that does not answer, until the user stops the calculation
        gate = Base.Event()
        slow = HTTP.serve!(_ -> (wait(gate); HTTP.Response(500)), "127.0.0.1", 0)
        engine = Calculations.Engine(1)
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
