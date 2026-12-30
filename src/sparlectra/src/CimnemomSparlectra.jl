"Calculates power flows and outages with Sparlectra. The NMM service sends the requests."
module CimnemomSparlectra

import Dates
import HTTP
import JSON
# Sparlectra uses this library for its matrices if it is available.
import KLU
import Logging
import PrecompileTools
import Sparlectra
import TOML
import UUIDs

include("sizes.jl")
include("jelly.jl")
include("grid.jl")
include("parameters.jl")
include("powerflow.jl")
include("limits.jl")
include("outages.jl")
include("results.jl")
include("client.jl")
include("loading.jl")
include("calculations.jl")
include("example.jl")

using .Calculations
using .Client: Selection, Service, StatusProblem
using .Grid: Problem
using .Parameters: DESCRIPTIONS, examine, options
using .Sizes: Capacity

"The settings of this service. A request cannot select a different address of the NMM service."
struct Settings
    address::String
    "The time limit for one answer of the NMM service in seconds"
    timeout::Int
    port::Int
    capacity::Capacity
end

"A setting comes from the environment variable, for example SPARLECTRA_TIMEOUT, or from the file, for example `timeout = 300`. The variable has priority."
# [impl->dsn~settings~2]
# [impl->dsn~limit-settings~1]
function Settings(variables = ENV; file = joinpath("config", "sparlectra.toml"))
    values = isfile(file) ? TOML.parsefile(file) : Dict{String,Any}()
    variable(name) = "SPARLECTRA_" * replace(uppercase(name), '-' => '_')
    setting(name, default) = string(get(variables, variable(name), get(values, name, default)))
    function number(name, default, range)
        text = setting(name, default)
        value = tryparse(Int, text)
        value !== nothing && value in range ||
            throw(ArgumentError("The setting $(variable(name)) ($name in $file) has the value $text. It must be from $(first(range)) to $(last(range))."))
        return value
    end
    amount = number("calculations", 0, 0:10_000)
    calculations = amount > 0 ? amount : max(2, Threads.nthreads(:default) ÷ 3)
    capacity = Capacity(;
        calculations,
        networks = number("networks", 2, 1:10_000),
        reports = number("reports", 1, 1:10_000),
        report_threads = number("report-threads", calculations, 1:10_000),
        query_threads = number("query-threads", 8, 1:10_000),
        waiting_results = number("waiting-results", max(8, 2calculations), 1:20_000),
        report_entries = number("report-entries", 200_000, 1000:100_000_000),
        kept = number("kept", 1000, 1:1_000_000),
        status_wait = number("status-wait", 20, 1:3600),
        progress_interval = number("progress-interval", 1, 1:3600),
        max_violations = number("max-violations", 50, 1:1_000_000),
        max_outages = number("max-outages", 1000, 1:1_000_000),
        max_outage_violations = number("max-outage-violations", 10, 1:1_000_000),
        max_passes = number("max-passes", 40, 1:10_000),
        max_control_steps = number("max-control-steps", 20, 1:10_000))
    return Settings(rstrip(setting("nmm-url", "http://localhost:8080"), '/'), number("timeout", 300, 1:86_400), number("port", 8083, 0:65_535), capacity)
end

"The limits that a client can notice. The names after the point are the same for each module."
limits_of(capacity::Capacity) = [
    (setting = "sparlectra.max-violations", value = capacity.max_violations),
    (setting = "sparlectra.max-outages", value = capacity.max_outages),
    (setting = "sparlectra.max-outage-violations", value = capacity.max_outage_violations),
    (setting = "sparlectra.calculations", value = capacity.calculations),
    (setting = "sparlectra.reports", value = capacity.reports),
    (setting = "sparlectra.kept", value = capacity.kept),
    (setting = "sparlectra.status-wait", value = capacity.status_wait, unit = "s"),
]

"All limits with the names of their settings, for the log"
text_of(capacity::Capacity) = join((string(replace(string(name), '_' => '-'), " = ", getfield(capacity, name)) for name in fieldnames(Capacity)), ", ")

description(settings::Settings) = (title = "Sparlectra", version = "Sparlectra $(pkgversion(Sparlectra)), Julia $VERSION", functions = ["POWER_FLOW", "OUTAGES"],
    parameters = DESCRIPTIONS, limits = limits_of(settings.capacity))

answer(status::Int, content) = HTTP.Response(status, ["Content-Type" => status < 400 ? "application/json" : "application/problem+json"], JSON.json(content))

function parse_request(engine::Engine, settings::Settings, body)
    content = try
        JSON.parse(String(body))
    catch
        throw(Problem("The body must be a JSON object."))
    end
    content isa AbstractDict || throw(Problem("The body must be a JSON object."))
    member(name) = get(content, name, nothing)
    is_power_flow = member("function") in (nothing, "POWER_FLOW")
    is_power_flow || member("function") == "OUTAGES" || throw(Problem("The module has no function $(member("function"))."))
    names = is_power_flow ? ("dataset", "commit", "key", "branch") : ("dataset", "commit", "key")
    all(name -> member(name) isa String, names) || throw(Problem("The members dataset, commit and key are mandatory, and branch for a power flow."))
    values = examine(something(member("parameters"), Dict{String,Any}()))
    return Request(Service(settings.address, member("dataset"), member("key"), settings.timeout, engine.queries),
        Selection(member("commit"), member("branch"), String[something(member("authorities"), [])...], member("scenarioTime"), member("incomplete") === true),
        member("authority"), something(member("message"), "Power flow"), options(values; passes = engine.capacity.max_passes, control_steps = engine.capacity.max_control_steps), is_power_flow)
end

# [impl->dsn~calculation-module-interface~10]
function handle(engine::Engine, settings::Settings, request::HTTP.Request)
    uri = HTTP.URI(request.target)
    parts = split(uri.path, '/'; keepempty = false)
    method = request.method
    parts == ["health"] && return HTTP.Response(200, "UP")
    parts == ["description"] && method == "GET" && return answer(200, description(settings))
    length(parts) == 2 && parts[1] == "calculations" || throw(StatusProblem(404, "There is no such address."))
    id = tryparse(UUIDs.UUID, parts[2])
    id === nothing && throw(Problem("The identifier of a calculation must be a UUID."))
    id = string(id)
    method == "PUT" && return answer(202, start!(engine, id, parse_request(engine, settings, request.body)))
    method == "GET" && return answer(200, get_state(engine, id, get(HTTP.queryparams(uri), "after", nothing)))
    method == "DELETE" || throw(StatusProblem(405, "This address does not support the method $method."))
    stop!(engine, id)
    return HTTP.Response(204)
end

function handler(engine::Engine, settings::Settings)
    return request -> try
        handle(engine, settings, request)
    catch error
        status = error isa StatusProblem ? error.status : error isa Problem ? 400 : 500
        status == 500 && @error "Error in a request" exception = (error, catch_backtrace())
        answer(status, (status = status, detail = status == 500 ? "The module has an internal error. See its log." : error.message))
    end
end

"Sparlectra writes many notices about the data of a grid, also to the standard output. They are not errors of the service."
struct QuietLogger <: Logging.AbstractLogger
    logger::Logging.ConsoleLogger
end

Logging.min_enabled_level(quiet::QuietLogger) = Logging.min_enabled_level(quiet.logger)
Logging.catch_exceptions(quiet::QuietLogger) = Logging.catch_exceptions(quiet.logger)
Logging.shouldlog(quiet::QuietLogger, level, source, group, id) =
    (level >= Logging.Error || !(string(Base.moduleroot(something(source, Main))) in ("Sparlectra", "SparlectraAdapters"))) && Logging.shouldlog(quiet.logger, level, source, group, id)
Logging.handle_message(quiet::QuietLogger, arguments...; keywords...) = Logging.handle_message(quiet.logger, arguments...; keywords...)

function prepare()
    Logging.global_logger(QuietLogger(Logging.ConsoleLogger(stderr, Logging.Info)))
    redirect_stdout(devnull)
    # Without this, a calculation stops the garbage collection of the complete process. A service with many calculations then needs too much memory.
    Sparlectra._GC_PAUSE_OVERRIDE[] = (false, 0)
end

function serve(settings::Settings = Settings())
    prepare()
    server = HTTP.serve!(handler(Engine(settings.capacity), settings), "0.0.0.0", settings.port)
    @info "The Sparlectra module operates." port = settings.port timeout = settings.timeout threads = Threads.nthreads(:default) limits = text_of(settings.capacity)
    return server
end

function (@main)(_)
    wait(serve())
    return 0
end

"Send a request to a module on this computer."
function call(address::String, method::String, path::String, content = nothing)
    answer = HTTP.request(method, address * path, ["Content-Type" => "application/json"], content === nothing ? "" : JSON.json(content); status_exception = false, retry = false)
    return answer.status, isempty(answer.body) ? nothing : JSON.parse(answer.body)
end

"Start a calculation of the example, and wait for its end."
function calculate_example(address::String, name::String, parameters)
    path = "/calculations/$(UUIDs.uuid4())"
    call(address, "PUT", path, Dict("dataset" => "example", "commit" => "1", "branch" => "result", "key" => "key", "function" => name, "parameters" => parameters))
    state = last(call(address, "GET", path))
    while !(state["status"] in ("DONE", "FAILED"))
        state = last(call(address, "GET", path * "?after=" * state["status"]))
    end
    return state
end

# Julia compiles a function at its first call. These calls occur when the image is built, thus the first calculation of a user is fast.
# [impl->dsn~sparlectra-start~1]
PrecompileTools.@compile_workload begin
    Logging.with_logger(Logging.NullLogger()) do
        # Sparlectra uses different functions for a grid with more than one part.
        for change in (identity, Example.in_two_parts)
            nmm, nmm_address, _ = Example.service(; graphs = Dict("EQ" => Example.document(Example.EQUIPMENT; change), "SSH" => Example.document(Example.STATE; change)))
            capacity = Capacity(; calculations = 1)
            engine = Engine(capacity)
            server = HTTP.serve!(handler(engine, Settings(nmm_address, 600, 0, capacity)), "127.0.0.1", 0)
            address = "http://127.0.0.1:$(HTTP.port(server))"
            try
                call(address, "GET", "/description")
                for (name, parameters) in (("POWER_FLOW", Dict()), ("POWER_FLOW", Dict("distributedSlack" => "false", "tapChangerControlOn" => "true", "shuntCompensatorVoltageControlOn" => "true")), ("OUTAGES", Dict()))
                    answer = calculate_example(address, name, parameters)
                    answer["status"] == "DONE" || error("The example has no result: $(answer["message"])")
                end
            finally
                stop_all!(engine)
                HTTP.forceclose(server)
                HTTP.forceclose(nmm)
            end
        end
    end
end

end
