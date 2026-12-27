# Reads the grid of a calculation. The equipment stays in memory, because most calculations change only the SSH model.
# [impl->dsn~sparlectra-data~1]
module Loading

using ..Client
using ..Client: is_grid
using ..Grid
using SparlectraAdapters.CGMESImporter: CGMESStore

export Loaded, Cache, load

"The equipment of a grid, and the authorities whose topology is an input"
struct Equipment
    store::CGMESStore
    inputs::Set{String}
end

"The last used equipment. The key contains the exact versions of all models, thus an entry is always correct."
struct Cache
    size::Int
    lock::ReentrantLock
    entries::Vector{Pair{Vector{String},Equipment}}
end

Cache(size::Int) = Cache(size, ReentrantLock(), [])

struct Loaded
    store::CGMESStore
    "The topological nodes that the module calculated"
    nodes::Set{String}
    inputs::Set{String}
    authorities::Vector{String}
    time::Union{Nothing,String}
    "The links to the data. The result contains them."
    used::Vector{String}
end

"These models contain results, drawings or dynamic data."
const OTHERS = ("SV", "DL", "GL", "DY")

function load(cache::Cache, service::Service, selection::Selection)
    models = context(service, selection)
    fixed = filter(model -> !(model.profile in OTHERS) && !(is_grid(model) && model.profile in ("SSH", "TP")), models)
    equipment = equipment!(cache, service, selection, fixed)
    changing = filter(model -> is_grid(model) && (model.profile == "SSH" || model.profile == "TP" && model.authority in equipment.inputs), models)
    for authority in equipment.inputs
        any(model -> model.profile == "TP" && model.authority == authority, changing) ||
            throw(Problem("The equipment of $authority has terminals without a connection, and the selected data contains no TP model of it."))
    end
    store = add_all(overlay(equipment.store), service, selection, sort(changing; by = model -> model.profile, rev = true))
    nodes = calculate_topology!(store)
    grids = filter(is_grid, models)
    used = [link(model) for model in grids if model.profile in ("EQ", "SSH") || model in changing]
    times = [model.time for model in grids if model.profile == "SSH" && model.time !== nothing]
    return Loaded(store, nodes, equipment.inputs, unique(model.authority for model in grids), isempty(times) ? nothing : maximum(times), used)
end

"If many calculations start at the same time, only the first one reads the equipment."
function equipment!(cache::Cache, service::Service, selection::Selection, models::Vector{Model})
    key = sort!([service.dataset; link.(models)])
    return lock(cache.lock) do
        place = findfirst(entry -> first(entry) == key, cache.entries)
        if place !== nothing
            entry = popat!(cache.entries, place)
        else
            # A common model or a boundary comes before the grids that use it.
            graphs = read_all(service, selection, sort(models; by = is_grid))
            store = store_of()
            for (model, objects) in graphs
                store = add!(store, objects, model.data, is_grid(model) ? Symbol(model.profile) : Symbol(model.profile, "_BD"), model.authority)
            end
            inputs = Set(model.authority for (model, objects) in graphs if is_grid(model) && model.profile == "EQ" && is_input(objects))
            entry = key => Equipment(store, inputs)
            length(cache.entries) >= cache.size && popfirst!(cache.entries)
        end
        push!(cache.entries, entry)
        return last(entry)
    end
end

read_all(service, selection, models) = asyncmap(model -> model => read_objects(graph(service, selection, model), model.data), models; ntasks = 4)

function add_all(store::CGMESStore, service, selection, models)
    for (model, objects) in read_all(service, selection, models)
        store = add!(store, objects, model.data, Symbol(model.profile), model.authority)
    end
    return store
end

end
