# Executes the calculations, and keeps their status in memory.
# [impl->dsn~calculation-module-interface~10]
module Calculations

using ..Client
using ..Grid
using ..Limits
using ..Loading
using ..Outages
using ..Parameters
using ..PowerFlow
using ..Results
using ..Sizes
import Sparlectra
import UUIDs

export Engine, Request, get_state, start!, stop!, stop_all!

struct Request
    service::Service
    selection::Selection
    authority::Union{Nothing,String}
    message::String
    options::Options
    is_power_flow::Bool
end

struct Value
    name::String
    value::String
    unit::Union{Nothing,String}
end

struct Result
    converged::Bool
    values::Vector{Value}
    violations::Union{Nothing,Vector{Violation}}
    outages::Union{Nothing,Vector{Outage}}
    capacities::Nothing
    milliseconds::Dict{String,Int}
end

struct Status
    id::String
    status::String
    "The reason for a failure, or the progress"
    message::Union{Nothing,String}
    result::Union{Nothing,Result}
end

mutable struct Calculation
    state::Status
    const request::Request
    const changed::Threads.Condition
    "Sparlectra examines this mark in each iteration."
    const is_stopped::Threads.Atomic{Bool}
end

"A result that the service must store"
struct Waiting
    calculation::Calculation
    document::Vector{UInt8}
end

struct Engine
    capacity::Capacity
    cache::Cache
    lock::ReentrantLock
    calculations::Dict{String,Calculation}
    "The calculations that ended, the oldest one first"
    ended::Vector{String}
    flows::Channel{Calculation}
    reports::Channel{Calculation}
    "The results that wait, for each branch. A branch without an entry has no upload."
    uploads::Dict{Tuple{String,String},Vector{Waiting}}
    "The results that wait for their storage need memory. Thus their number has a limit."
    places::Base.Semaphore
    "All calculations together must not send too many queries at the same time."
    queries::Base.Semaphore
end

const VIOLATED = "Violated limits"
const HIGHEST = "Highest loading"

"A report uses many threads. Thus only some reports operate at the same time, and the next ones have the status WAITING."
function Engine(capacity::Capacity)
    engine = Engine(capacity, Cache(capacity.networks), ReentrantLock(), Dict(), [], Channel{Calculation}(Inf), Channel{Calculation}(Inf), Dict(), Base.Semaphore(capacity.waiting_results), Base.Semaphore(capacity.query_threads))
    for queue in [fill(engine.flows, capacity.calculations); fill(engine.reports, capacity.reports)]
        errormonitor(Threads.@spawn :default foreach(calculation -> execute(engine, calculation), queue))
    end
    return engine
end

"End the tasks of the engine after their current calculation."
stop_all!(engine::Engine) = (close(engine.flows); close(engine.reports))

is_done(status::String) = status in ("DONE", "FAILED")

function start!(engine::Engine, id::String, request::Request)
    calculation = Calculation(Status(id, "WAITING", nothing, nothing), request, Threads.Condition(), Threads.Atomic{Bool}(false))
    lock(engine.lock) do
        haskey(engine.calculations, id) && throw(StatusProblem(409, "There is already a calculation $id."))
        engine.calculations[id] = calculation
    end
    put!(request.is_power_flow ? engine.flows : engine.reports, calculation)
    return calculation.state
end

function find(engine::Engine, id::String)
    calculation = lock(() -> get(engine.calculations, id, nothing), engine.lock)
    calculation === nothing && throw(StatusProblem(404, "There is no calculation $id."))
    return calculation
end

"Wait until the calculation has a different status, but not longer than some seconds."
function get_state(engine::Engine, id::String, after::Union{Nothing,String})
    calculation = find(engine, id)
    end_time = time() + engine.capacity.status_wait
    first_state = calculation.state
    # Without this timer, a client would wait until the next change.
    timer = Timer(_ -> lock(() -> notify(calculation.changed), calculation.changed), engine.capacity.status_wait)
    try
        return lock(calculation.changed) do
            while calculation.state.status == after && calculation.state === first_state && time() < end_time
                wait(calculation.changed)
            end
            return calculation.state
        end
    finally
        close(timer)
    end
end

function stop!(engine::Engine, id::String)
    calculation = lock(() -> get(engine.calculations, id, nothing), engine.lock)
    calculation === nothing && return
    calculation.is_stopped[] = true
    set!(engine, calculation, "FAILED", "The calculation was stopped.")
end

"The end of a calculation is final."
function set!(engine::Engine, calculation::Calculation, status::String, message = nothing, result = calculation.state.result)
    changed = lock(calculation.changed) do
        is_done(calculation.state.status) && return false
        calculation.state = Status(calculation.state.id, status, message, result)
        notify(calculation.changed)
        return true
    end
    changed && is_done(status) && forget!(engine, calculation.state.id)
    return changed
end

entries(result::Nothing) = 0
entries(result::Result) = length(something(result.violations, ())) + sum(item -> 1 + length(item.violations), something(result.outages, Outage[]); init = 0)

function forget!(engine::Engine, id::String)
    lock(engine.lock) do
        push!(engine.ended, id)
        total = sum(entries(engine.calculations[known].state.result) for known in engine.ended)
        while length(engine.ended) > engine.capacity.kept || total > engine.capacity.report_entries && length(engine.ended) > 1
            old = popfirst!(engine.ended)
            total -= entries(engine.calculations[old].state.result)
            delete!(engine.calculations, old)
        end
    end
end

struct Stopped <: Exception end

"Between two steps, the calculation can stop."
next!(engine, calculation, status, result = nothing) = set!(engine, calculation, status, nothing, result) || throw(Stopped())

function execute(engine::Engine, calculation::Calculation)
    task_local_storage(:sparlectra_abort_token, calculation.is_stopped) do
        try
            calculate(engine, calculation)
        catch error
            fail!(engine, calculation, error, catch_backtrace())
        end
    end
end

"The values stay visible, but the user must see that there is no stored result."
function fail!(engine::Engine, calculation::Calculation, error, trace)
    (calculation.is_stopped[] || error isa Stopped) && return
    if error isa Union{Problem,StatusProblem}
        set!(engine, calculation, "FAILED", error.message)
    else
        @error "Error in the calculation $(calculation.state.id)" exception = (error, trace)
        set!(engine, calculation, "FAILED", "The module has an internal error. See its log.")
    end
end

milliseconds(start) = round(Int, (time_ns() - start) / 1_000_000)

function calculate(engine::Engine, calculation::Calculation)
    request = calculation.request
    times = Dict{String,Int}()
    next!(engine, calculation, "LOADING")
    start = time_ns()
    loaded = load(engine.cache, request.service, request.selection)
    header = request.is_power_flow ? Header(owner(loaded, request.authority), loaded.time, loaded.used) : nothing
    network = import_network(loaded.store, loaded.nodes, request.options)
    times["load"] = milliseconds(start)

    next!(engine, calculation, "CALCULATING")
    start = time_ns()
    net = network.imported.net
    iterations = solve!(network.case, request.options)
    if iterations === nothing
        times["calculate"] = milliseconds(start)
        set!(engine, calculation, "FAILED", "The power flow has no solution. The service stored no result.", Result(false, [Value("Status", "No solution", nothing)], nothing, nothing, nothing, times))
        return
    end
    Sparlectra.distributeBusResults!(net)
    solution = state(net)
    checks = checks_of(network)
    loading = loadings(checks, solution)
    violations = violations_of(checks, solution, loading)
    highest = largest_loading(checks, loading)
    limits = [Value(VIOLATED, string(length(violations)), nothing)]
    highest === nothing || push!(limits, Value(HIGHEST, string(round(highest; digits = 1)), "%"))
    times["calculate"] = milliseconds(start)
    shown = violations[1:min(end, engine.capacity.max_violations)]
    result = Result(true, [limits; balance(network, iterations, request.options)], shown, nothing, nothing, times)
    if request.is_power_flow
        # The user sees the values of the result while the service stores it.
        next!(engine, calculation, "STORING", result)
        store!(engine, Waiting(calculation, document(network, solution, header)))
        return
    end
    next!(engine, calculation, "CALCULATING", result)
    start = time_ns()
    outages, values = examine_outages(network, checks, request.options, solution, progress(engine, calculation), engine.capacity.report_threads;
        engine.capacity.max_outages, engine.capacity.max_outage_violations)
    without = [Value(item.name * " without an outage", item.value, item.unit) for item in limits]
    set!(engine, calculation, "DONE", nothing, Result(true, [[Value(value...) for value in values]; without], shown, outages, nothing, merge(times, Dict("outages" => milliseconds(start)))))
end

"The authority of the result. It must be one of the authorities of the grid."
function owner(loaded::Loaded, authority::Union{Nothing,String})
    authority === nothing && length(loaded.authorities) > 1 && throw(Problem("The network contains more than one authority. Give the authority of the result."))
    result = something(authority, first(loaded.authorities))
    result in loaded.authorities || throw(Problem("The grid contains no model of $result. Give a different authority for the result."))
    # A new TP model would replace the topology that is an input.
    result in loaded.inputs && !isempty(loaded.nodes) && throw(Problem("The topology of $result is an input, and the module calculated the topology of a different authority. Give that authority for the result."))
    return result
end

"What a person must know about the balance of the grid"
function balance(network::Network, iterations::Int, options::Options)
    net = network.imported.net
    power(value) = string(round(value; digits = 3) + 0.0)
    values = [Value("Status", "Converged", nothing), Value("Iterations", string(iterations), nothing)]
    wrong = wrong_voltages(network.case)
    wrong == 0 || push!(values, Value("Generators that do not reach their voltage", string(wrong), nothing))
    wrong = wrong_taps(net)
    wrong == 0 || push!(values, Value("Voltages that the tap changers do not reach", string(wrong), nothing))
    status = Sparlectra.rectangular_pf_status(net)
    if options.is_distributed && status.distributed_slack_active
        push!(values, Value("Distributed active power", power(status.distributed_slack_lambda_p_mw), "MW"))
        outside = status.distributed_slack_p_limit_violations
        outside == 0 || push!(values, Value("Generators outside their active power limits", string(outside), nothing))
    end
    for unit in net.prosumpsVec
        !options.is_distributed && Sparlectra.isSlack(unit) && unit.pRes !== nothing || continue
        push!(values, Value("Imbalance at the slack node " * net.nodeVec[unit.comp.cFrom_bus].comp.cName, power(unit.pRes - something(unit.pVal, 0.0)), "MW"))
    end
    return values
end

"Tells the user how many outages are complete. Each new message wakes the clients that wait, thus not each outage has one."
function progress(engine::Engine, calculation::Calculation)
    last = Threads.Atomic{UInt64}(time_ns())
    return (done, all) -> begin
        calculation.is_stopped[] && throw(Stopped())
        now = time_ns()
        before = last[]
        now - before > 1_000_000_000 * engine.capacity.progress_interval && Threads.atomic_cas!(last, before, now) === before && set!(engine, calculation, "CALCULATING", "$done of $all outages")
    end
end

"Two uploads into one branch at the same time disturb each other. Thus the next results wait, and then go together into one commit."
function store!(engine::Engine, item::Waiting)
    request = item.calculation.request
    place = (request.service.dataset, request.selection.branch)
    Base.acquire(engine.places)
    lock(engine.lock) do
        if haskey(engine.uploads, place)
            push!(engine.uploads[place], item)
        else
            engine.uploads[place] = [item]
            errormonitor(Threads.@spawn :default store_all(engine, place))
        end
    end
end

function store_all(engine::Engine, place)
    while true
        items = lock(engine.lock) do
            isempty(engine.uploads[place]) && return delete!(engine.uploads, place)
            found = engine.uploads[place]
            engine.uploads[place] = Waiting[]
            return found
        end
        items isa Dict && return
        try
            store_together(engine, filter(item -> !item.calculation.is_stopped[], items))
        finally
            foreach(_ -> Base.release(engine.places), items)
        end
    end
end

function store_together(engine::Engine, items::Vector{Waiting})
    isempty(items) && return
    start = time_ns()
    request = first(items).calculation.request
    try
        # Two Jelly documents, one after the other, are again one document.
        send(request.service, request.selection.branch, reduce(vcat, (item.document for item in items)), request.message)
    catch error
        trace = catch_backtrace()
        if length(items) > 1 && error isa StatusProblem && 400 <= error.status < 500
            # The problem of one result must not have an effect on the others.
            foreach(item -> store_together(engine, [item]), items)
        else
            foreach(item -> fail!(engine, item.calculation, error, trace), items)
        end
        return
    end
    for item in items
        old = item.calculation.state.result
        old === nothing && continue
        set!(engine, item.calculation, "DONE", nothing, Result(true, old.values, old.violations, nothing, nothing, merge(old.milliseconds, Dict("store" => milliseconds(start)))))
    end
end

end
