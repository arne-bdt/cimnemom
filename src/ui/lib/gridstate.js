import { sourcesOf } from '@cimnemom/cim'
import { borderQuery, changedLimitsQuery, containersQuery, equipmentQuery, evaluate, flowsQuery, nodesQuery, readEquipment, terminalsQuery, voltagesQuery } from '@cimnemom/drawing'
import { canRetry } from './api.js'
import { MAX_TIMES, showTime, withTime } from './model.js'
import { fileOf, openContext, resultModels } from './view.js'

/** The loadings, the voltages and the losses at many times. The page reads them from the present data each time, thus nobody stores a report. */

// [impl->dsn~ui-state~1]
/** The usual choice: all times if there are not too many of them, or the day of the selected time. */
export const usualChoice = (choices, all, selected) => all.length <= MAX_TIMES ? choices.at(-1) : choices.find(({ text, times }) => times.includes(selected) && !text.startsWith('All')) ?? choices[0]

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
    const context = await open(data, withTime(time ? { ...selection, scenarioTime: time } : selection, data.entries), signal)
    const { report, classes, graphs, table, tableOfFiles } = context
    const all = resultModels(context)
    const problem = problemOf(all, report)
    if (problem) return { time, problem }
    const sources = (name) => sourcesOf(classes, graphs, name)
    const versionOf = (wanted) => report.models.filter((item) => wanted.includes(item.graph)).map((item) => `${item.data} ${item.revision}`).sort().join()
    const keep = (wanted, sparql) => once(sparql, versionOf(wanted), () => table(sparql))
    const many = async (list, read) => (await Promise.all(list.map(read))).flat()
    const valid = all.filter((item) => !item.outdated)
    const files = valid.map(fileOf)
    const graphsOf = (name) => [...new Set(sources(name).flatMap((source) => source.graphs))]
    const [owners, states] = [graphsOf('OperationalLimitSet'), new Set(all.map(({ graph }) => graph))]
    const others = graphs.filter((graph) => !owners.includes(graph) && !states.has(graph))
    const boundaries = graphs.filter((graph) => graph.startsWith('cgmes:boundary:'))
    const [terminals, topologies] = [sources('Terminal'), sources('TopologicalNode')]
    const [equipment, flows, voltages, nodes, containers, changed] = await Promise.all([
      once('equipment', versionOf([...owners, ...boundaries]), async () => {
        const [facts, connections, border] = await Promise.all([owners.length ? table(equipmentQuery(classes, owners)) : [], many(terminals, (source) => table(terminalsQuery(source))), boundaries.length ? many(terminals, (source) => table(borderQuery(source, boundaries))) : []])
        return readEquipment({ facts, terminals: connections, border })
      }),
      many(sources('SvPowerFlow'), (source) => tableOfFiles(flowsQuery(source, files))), many(sources('SvVoltage'), (source) => tableOfFiles(voltagesQuery(source, files))),
      many(topologies, (source) => keep(source.graphs, nodesQuery(source))), many(topologies, (source) => keep(source.graphs, containersQuery(source))),
      others.length && owners.length ? keep([...others, ...owners], changedLimitsQuery(classes, others)) : [],
    ])
    return { time, problem: '', isPartial: Boolean(report.limited), sources: valid.map(({ mas }) => mas), leftOut: report.leftOut.filter(({ data: name }) => /^cgmes:model:SV:/.test(name)), ...evaluate(equipment, { flows, voltages, nodes, containers, changed }, files) }
  }
  // A short break of the network must not look like a time without results.
  return (time) => readTime(time).catch((error) => { if (error.name === 'AbortError' || !canRetry(error)) throw error; return readTime(time) })
}

export const NOT_COMPARED = 'Objects not compared'
/** The violated limits in the form of a module, thus the same parts of a page show them. */
export const violationsOf = ({ loadings, voltages }) => [
  ...loadings.filter(({ percent }) => percent > 100).map(({ object, value, limit, unit, percent }) => ({ object, name: '', kind: 'OVERLOAD', value, limit, unit, percent, permittedSeconds: null })),
  ...voltages.flatMap(({ object, low, high, lowest, highest }) => [[highest > high, 'HIGH_VOLTAGE', highest, high], [lowest < low, 'LOW_VOLTAGE', lowest, low]]
    .filter(([isViolated]) => isViolated).map(([, kind, value, limit]) => ({ object, name: '', kind, value, limit, unit: 'kV', percent: value / limit * 100, permittedSeconds: null }))),
]
/** One time in the form of a run of a calculation. The run tells that no limit is violated only if the results contain a value for each limit. */
export function runOf(state) {
  const run = { id: state.time, scenarioTime: state.time || null }
  if (state.problem) return { ...run, status: 'FAILED', problem: state.problem }
  const violations = violationsOf(state).map((item) => ({ ...item, value: Number(item.value.toFixed(1)), limit: Number(item.limit.toFixed(1)) }))
  const isShort = state.isPartial || state.notCompared > 0
  const isExamined = violations.length > 0 || state.limited > 0 && !isShort
  return { ...run, status: 'DONE', result: { converged: true, isShort, ...isExamined ? { violations } : {}, values: [
    ...isExamined ? [{ name: 'Violated limits', value: String(violations.length) }] : [],
    ...state.loadings.length ? [{ name: 'Highest loading', value: state.loadings.reduce((most, { percent }) => Math.max(most, percent), 0).toFixed(1), unit: '%' }] : [],
    ...state.notCompared ? [{ name: NOT_COMPARED, value: String(state.notCompared) }] : [],
    ...state.losses === null ? [] : [{ name: 'Losses', value: state.losses.toFixed(1), unit: 'MW' }] ] } }
}

/** The worst values of all times. They grow with each time that the page reads, thus the complete values of a time do not stay in the memory. */
export const emptySummary = () => ({ loadings: new Map(), voltages: new Map(), losses: null, withoutFlow: null, withoutFlows: [], leftOut: [], notCompared: null, isPartial: false, sources: new Set() })
export function addTime(summary, { time, problem, loadings, voltages, losses, withoutFlow, hasFlows, leftOut, limited, notCompared, atBorder, isPartial, sources }) {
  if (problem) return
  for (const item of loadings) if (!(item.percent <= summary.loadings.get(item.object)?.percent)) summary.loadings.set(item.object, { ...item, time })
  for (const item of voltages) {
    const known = summary.voltages.get(item.object)
    const [low, high] = [known && known.lowest <= item.lowest, known && known.highest >= item.highest]
    // The limits can be different at each time. The page shows the limit that applies to the value.
    summary.voltages.set(item.object, { object: item.object, nominal: item.nominal, ...low ? { lowest: known.lowest, low: known.low, lowTime: known.lowTime } : { lowest: item.lowest, low: item.low, lowTime: time },
      ...high ? { highest: known.highest, high: known.high, highTime: known.highTime } : { highest: item.highest, high: item.high, highTime: time } })
  }
  if (losses !== null && !(losses <= summary.losses?.value)) summary.losses = { value: losses, time }
  if (!hasFlows) summary.withoutFlows.push(time)
  else if (withoutFlow > (summary.withoutFlow?.count ?? 0)) summary.withoutFlow = { count: withoutFlow, time }
  if (notCompared > (summary.notCompared?.count ?? 0)) summary.notCompared = { count: notCompared, all: limited, atBorder, time }
  summary.isPartial ||= isPartial
  for (const source of sources) summary.sources.add(source)
  if (leftOut.length) summary.leftOut.push(time)
}
export const highestLoadings = ({ loadings }) => [...loadings.values()].sort((a, b) => b.percent - a.percent)
const excess = ({ low, high, lowest, highest }) => Math.max(highest / high - 1 || 0, low / lowest - 1 || 0, 0)
const deviation = ({ nominal, lowest, highest }) => Math.max(Math.abs(highest / nominal - 1), Math.abs(lowest / nominal - 1)) || 0
/** Violated limits first, then the largest difference from the nominal voltage. */
export const worstVoltages = ({ voltages }) => [...voltages.values()].sort((a, b) => excess(b) - excess(a) || deviation(b) - deviation(a))
/** For example "2030-01-01 01:00 and 3 more times" */
export const timesText = (times) => { const list = times.filter(Boolean).toSorted(); return !list.length ? '' : `${showTime(list[0])}${list.length > 1 ? ` and ${list.length - 1} more ${list.length > 2 ? 'times' : 'time'}` : ''}` }
