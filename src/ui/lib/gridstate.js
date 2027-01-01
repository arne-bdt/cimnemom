import { sourcesOf } from '@cimnemom/cim'
import { borderQuery, changedLimitsQuery, containersQuery, doubleNodesQuery, equipmentQuery, evaluate, flowsQuery, neededTerminals, nodesQuery, readEquipment, terminalsQuery, usedNodesQuery, voltagesQuery } from '@cimnemom/drawing'
import { canRetry } from './api.js'
import { showTime } from './model.js'
import { fileOf, openContext, resultModels } from './view.js'

/** Read the loadings, the voltages and the losses at many times. The page reads them from the present data each time, thus nobody stores a report. */

// [impl->dsn~ui-state~2]
/**
 * Why a time has no usable results, or an empty text. No rows do not mean that no limit is violated.
 * @param models the results in the context
 */
export function problemOf(models, { leftOut, limited }) {
  if (models.some((item) => !item.outdated)) return ''
  if (limited) return 'There are no results of a power flow (SV) that you can read and that are up to date.'
  const reason = leftOut.find(({ data }) => /^cgmes:model:SV:/.test(data))?.reason
  return reason ? `The results of the power flow (SV) are not in this context: ${reason}` : models.length ? 'The results of the power flow (SV) are not up to date.' : 'There are no results of a power flow (SV).'
}

/** The calculation of a large grid needs some time. Between two times, the browser can show the page and answer the user. */
const pause = () => globalThis.scheduler?.yield?.() ?? new Promise((next) => { setTimeout(next) })

/**
 * Make a function that reads one time. All queries of one time go to the service at the same moment. The newest table of each query stays in the memory
 * while its models are the same, for example the limits of the equipment. Each profile has times of its own, thus only the versions of the models decide.
 */
export function makeReader(data, selection, signal, open = openContext) {
  const known = new Map()
  const once = (name, key, make) => {
    if (known.get(name)?.key !== key) {
      const value = Promise.resolve(make())
      known.set(name, { key, value })
      // The next time must try again after an error.
      value.catch(() => { if (known.get(name)?.value === value) known.delete(name) })
    }
    return known.get(name).value
  }
  const readTime = async (time) => {
    const context = await open(data, time ? { ...selection, scenarioTime: time } : selection, signal)
    const { report, classes, graphs, table, tableOfFiles } = context
    const all = resultModels(context)
    const problem = problemOf(all, report)
    if (problem) return { time, problem }
    const sources = (name) => sourcesOf(classes, graphs, name)
    const versionOf = (wanted) => report.models.filter((item) => wanted.includes(item.graph)).map((item) => `${item.data} ${item.revision}`).sort().join()
    const keep = (wanted, sparql) => once(sparql, versionOf(wanted), () => table(sparql))
    const many = async (list, read) => (await Promise.all(list.map(read))).flat()
    const valid = all.filter((item) => !item.outdated)
    const graphsOf = (name) => [...new Set(sources(name).flatMap((source) => source.graphs))]
    const [owners, states] = [graphsOf('OperationalLimitSet'), new Set(all.map(({ graph }) => graph))]
    const others = graphs.filter((graph) => !owners.includes(graph) && !states.has(graph))
    const boundaries = graphs.filter((graph) => graph.startsWith('cgmes:boundary:'))
    const [terminals, topologies] = [sources('Terminal'), sources('TopologicalNode')]
    /** Only these terminals are necessary. A large grid has 20 times more of them. */
    const needed = ({ namespace }, options, change = (names) => names) => !owners.length ? '' : terminals.filter((source) => source.namespace === namespace).map((source) => neededTerminals({ namespace, graphs: change(source.graphs) }, change(owners), options)).join(' ')
    // Two results can contain the same terminal. Only the view of the files tells them apart.
    const isSingle = all.length === 1
    const [results, askResults] = isSingle ? [[all[0].graph], table] : [valid.map(fileOf), tableOfFiles]
    const filesOf = (names) => isSingle ? names : report.models.filter((item) => names.includes(item.graph)).map(fileOf)
    const readNodes = async (source) => {
      // With an old topology next to a newer one, the calculation needs all terminals.
      const hasDouble = report.models.filter(({ graph }) => source.graphs.includes(graph)).length > 1 && (await keep(source.graphs, doubleNodesQuery(source))).length > 0
      return hasDouble ? [await keep(source.graphs, nodesQuery(source)), []]
        : Promise.all([keep([...source.graphs, ...owners, ...boundaries], nodesQuery(source, needed(source, { boundaries }))), keep(source.graphs, usedNodesQuery(source))])
    }
    const [equipment, flows, voltages, nodes, containers, changed] = await Promise.all([
      once('equipment', versionOf([...owners, ...boundaries]), async () => {
        const [facts, connections, border] = await Promise.all([owners.length ? table(equipmentQuery(classes, owners)) : [], many(terminals, (source) => table(terminalsQuery(source, needed(source, { withLosses: true })))), boundaries.length ? many(terminals, (source) => table(borderQuery(source, boundaries))) : []])
        return readEquipment({ facts, terminals: connections, border })
      }),
      many(sources('SvPowerFlow'), (source) => askResults(flowsQuery(source, results, needed(source, { withLosses: true }, filesOf)))), many(sources('SvVoltage'), (source) => askResults(voltagesQuery(source, results))),
      Promise.all(topologies.map(readNodes)), many(topologies, (source) => keep(source.graphs, containersQuery(source))),
      others.length && owners.length ? keep([...others, ...owners], changedLimitsQuery(classes, others)) : [],
    ])
    await pause()
    signal?.throwIfAborted()
    // Without the equipment, nobody knows a limit. The flows can be there, thus a calculation does not help.
    return { time, problem: '', hasEquipment: owners.length > 0, missing: (report.missing ?? []).map(({ model }) => model), isPartial: Boolean(report.limited), sources: valid.map(({ mas }) => mas), leftOut: report.leftOut.filter(({ data: name }) => /^cgmes:model:SV:/.test(name)), ...evaluate(equipment, { flows, voltages, nodes: nodes.flatMap(([own]) => own), usedNodes: nodes.flatMap(([, used]) => used), containers, changed }, results) }
  }
  // A short break of the network must not look like a time without results.
  return (time) => readTime(time).catch((error) => { if (error.name === 'AbortError' || !canRetry(error)) throw error; return readTime(time) })
}

/** For example "2030-01-01 01:00 and 3 more times" */
export const timesText = (times) => { const list = times.filter(Boolean).toSorted(); return !list.length ? '' : `${showTime(list[0])}${list.length > 1 ? ` and ${list.length - 1} more ${list.length > 2 ? 'times' : 'time'}` : ''}` }
