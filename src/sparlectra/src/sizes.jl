# The limits of the module.
module Sizes

export Capacity

"The limits for the calculations and for their results. Each one is a setting. All times are in seconds."
# [impl->dsn~capability-limits~1]
Base.@kwdef struct Capacity
    "The number of power flows at the same time"
    calculations::Int
    "The number of grids whose equipment stays in memory"
    networks::Int = 2
    "The number of reports at the same time"
    reports::Int = 1
    "The number of threads of one report"
    report_threads::Int = calculations
    "The number of queries at the same time, for all calculations together"
    query_threads::Int = 8
    "The number of results that wait for their storage. They need memory."
    waiting_results::Int = max(8, 2calculations)
    "The number of entries in the reports of all calculations in memory"
    report_entries::Int = 200_000
    "The number of calculations in memory. The service gets a result immediately, thus old results are not necessary."
    kept::Int = 1000
    "A client can wait this time for a new status."
    status_wait::Int = 20
    "The shortest time between two messages about the progress"
    progress_interval::Int = 1
    "The number of violated limits in a result"
    max_violations::Int = 50
    "The number of outages with a problem in a report"
    max_outages::Int = 1000
    "The number of violated limits for each of these outages"
    max_outage_violations::Int = 10
    "The number of power flows that the module needs at most until all generators have their voltage"
    max_passes::Int = 40
    "The number of steps for the tap changers and shunts"
    max_control_steps::Int = 20
end

end
