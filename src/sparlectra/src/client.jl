# The requests to the NMM service. The key of a calculation permits only these ones.
# [impl->dsn~sparlectra-data~3]
module Client

using ..Grid: Problem
import HTTP
import JSON

export Model, Selection, Service, StatusProblem, context, graph, link, send

"The service rejected a request."
struct StatusProblem <: Exception
    status::Int
    message::String
end

Base.showerror(io::IO, problem::StatusProblem) = print(io, problem.message)

struct Service
    address::String
    dataset::String
    key::String
    "The time limit for one answer in seconds"
    timeout::Int
    "The places for queries. All calculations use the same ones."
    queries::Base.Semaphore
end

Service(address, dataset, key, timeout) = Service(address, dataset, key, timeout, Base.Semaphore(8))

"The data for a calculation. The branch gets the result."
struct Selection
    commit::String
    branch::Union{Nothing,String}
    authorities::Vector{String}
    time::Union{Nothing,String}
    is_incomplete::Bool
end

"One model from the report of the service"
struct Model
    data::String
    profile::String
    authority::String
    time::Union{Nothing,String}
    revision::String
end

is_grid(model::Model) = startswith(model.data, "cgmes:model:")

"The exact content that the calculation used"
link(model::Model) = string(model.data, '#', model.revision)

"The name of the graph with the objects of a model"
function file(model::Model)
    prefix, kind, rest = split(model.data, ':'; limit = 3)
    return kind == "model" ? "$prefix:file:$rest" : "$prefix:$kind-file:$rest"
end

function request(service::Service, method::String, path::String, headers::Vector{Pair{String,String}}, body = UInt8[])
    answer = try
        HTTP.request(method, string(service.address, '/', HTTP.escapeuri(service.dataset), path), ["Cimnemom-Calculation" => service.key; headers], body;
            status_exception = false, request_timeout = service.timeout, retry = false)
    catch error
        error isa InterruptException && rethrow()
        throw(Problem("The NMM service does not answer: " * sprint(showerror, error)))
    end
    answer.status < 300 || throw(StatusProblem(answer.status, reason(answer)))
    return answer.body
end

function reason(answer)
    text = "The NMM service returned the status $(answer.status)"
    try
        return string(text, ": ", JSON.parse(answer.body)["detail"])
    catch
        return text * "."
    end
end

function parameters(selection::Selection)
    pairs = ["commit" => selection.commit; ["mas" => authority for authority in selection.authorities]]
    selection.time === nothing || push!(pairs, "scenarioTime" => selection.time)
    return join((string(name, '=', HTTP.escapeuri(value)) for (name, value) in pairs), '&')
end

"The models that the calculation needs. A network without some of its data can give a result that looks correct."
function context(service::Service, selection::Selection)
    report = JSON.parse(request(service, "GET", "/context?" * parameters(selection), ["Accept" => "application/json"]))
    models = [Model(item["data"], item["profile"], item["mas"], get(item, "scenarioTime", nothing), item["revision"]) for item in report["models"]]
    missing_models = report["missing"]
    if !selection.is_incomplete && !isempty(missing_models)
        throw(Problem("The model $(missing_models[1]["model"]) is missing. $(missing_models[1]["neededBy"]) needs it."))
    end
    # An older NMM service does not send this list.
    missing_objects = get(report, "missingObjects", [])
    if !selection.is_incomplete && !isempty(missing_objects)
        throw(Problem("The boundary that is valid at the scenario time does not contain the object $(missing_objects[1]["object"]). $(missing_objects[1]["neededBy"]) uses it."))
    end
    for profile in ("EQ", "SSH")
        any(model -> is_grid(model) && model.profile == profile, models) || throw(Problem("The selected data contains no $profile model."))
    end
    return models
end

"All statements of a model in the binary format Jelly"
function graph(service::Service, selection::Selection, model::Model)
    query = "CONSTRUCT { ?s ?p ?o } WHERE { GRAPH <$(file(model))> { ?s ?p ?o } }"
    return Base.acquire(service.queries) do
        request(service, "POST", "/sparql?view=files&" * parameters(selection), ["Accept" => "application/x-jelly-rdf", "Content-Type" => "application/sparql-query"], query)
    end
end

"Send new models to the branch of the calculation. All models of the document are one commit."
function send(service::Service, branch::String, document::Vector{UInt8}, message::String)
    request(service, "POST", "/cimxml?branch=" * HTTP.escapeuri(branch), ["Content-Type" => "application/x-jelly-rdf", "SPARQL-VC-Message" => HTTP.escapeuri(message)], document)
    return nothing
end

end
