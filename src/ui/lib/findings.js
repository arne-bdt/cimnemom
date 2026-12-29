import { read, readResults } from './api.js'
import { ALL_RULE_SETS, contextOfGate, readGates } from './gates.js'
import { adviceFor, limits } from './limits.js'
import { counted } from './names.js'
import { isDone, nameOfRule, severityParameters } from './rules.js'
import { readReport, withOwnSeverities } from './shapes.js'
import { inParallel } from './tasks.js'

/** The requests at the same time. A browser permits only some of them to one service, and the page has more requests. */
const AT_ONCE = 4

// [impl->dsn~ui-findings~3]
/**
 * The results for one object from the newest report of each rule set, and the reports whose results are absent.
 * A long report would delay a page that shows only one object. A context without a selected authority can have many grids, and each of them has its own reports.
 * @param context the authorities and the time of the page. A report about the same data can belong to an older commit.
 * @returns { findings, absent }, and "absent" has { report, title, reason, count, most } for each absent report
 */
export async function readFindings(base, commit, context, object, signal) {
  const { maxFindings, maxReports } = limits()
  try {
    const at = `commit=${commit}`
    const [reports, overview] = await Promise.all([read(`${base}/validations?${new URLSearchParams({ commit })}`, signal), readGates(base, at, [ALL_RULE_SETS, ...context.mas.length ? contextOfGate(context) : []], signal).catch((error) => {
      if (signal?.aborted) throw error
      return { gates: [] }
    })])
    const same = overview.gates.flatMap((gate) => gate.scopes.filter((scope) => scope.report && scope.sets !== null).map((scope) => ({ ...scope, id: scope.report, ruleSet: gate.name, isPresent: true })))
    const newest = reports.filter(isDone).toSorted((a, b) => b.created.localeCompare(a.created)).filter((report, i, all) => all.findIndex((other) => other.ruleSet === report.ruleSet) === i)
      .filter((report) => !same.some((other) => other.ruleSet === report.ruleSet))
    const titles = new Map(overview.gates.map((gate) => [gate.name, nameOfRule(gate)]))
    const absent = []
    const leaveOut = ({ id, ruleSet, count }, reason) => { absent.push({ report: id, title: titles.get(ruleSet) || ruleSet, reason, count, most: reason === 'MANY' ? maxReports : maxFindings }) }
    const useful = [...same, ...newest].map((report) => ({ ...report, count: report.violations + report.warnings + report.infos })).filter(({ count }) => count > 0)
    const short = useful.filter(({ count }) => count <= maxFindings)
    useful.filter(({ count }) => count > maxFindings).forEach((report) => leaveOut(report, 'LONG'))
    short.slice(maxReports).forEach((report) => leaveOut(report, 'MANY'))
    const results = await inParallel(short.slice(0, maxReports).map(({ id, ruleSet, isPresent }) => async () => {
      const path = `${base}/validations/${encodeURIComponent(id)}`
      // An older report gets the severities of this version.
      const [{ rules }, text] = await Promise.all([read(`${path}${isPresent ? severityParameters(ruleSet, at) : ''}`, signal), readResults(`${path}/report`, signal)])
      return findingsOf(withOwnSeverities(readReport(text), rules), object, id)
    }), undefined, AT_ONCE)
    // One report with a problem does not hide the others.
    results.forEach(({ error }, i) => { if (error) leaveOut(short[i], error.code === 'too_large' ? 'LARGE' : 'FAILED') })
    return { findings: results.flatMap(({ value }) => value ?? []), absent }
  } catch (error) {
    if (error.name === 'AbortError') throw error
    return { findings: [], absent: [{ report: '', title: '', reason: 'LIST', count: 0 }] }
  }
}
/** @param most the limit at the time of the reading */
export function absentText({ reason, count, most }) {
  if (reason === 'LONG') return `This report has ${counted(count, 'result')}, and this page reads a report only if it has ${most.toLocaleString('en')} at most. Open the report. ${adviceFor('nmm.ui.max-findings')}`
  if (reason === 'MANY') return `This page reads only ${counted(most, 'report')}. Open this report, or select an authority and a time above. ${adviceFor('nmm.ui.max-reports')}`
  if (reason === 'LARGE') return 'This report is too large for this page. Open the report.'
  return reason === 'FAILED' ? 'The page could not read this report. Load the page again, or open the report.' : 'The page could not read the list of the reports. Load the page again.'
}
export const findingsOf = (results, object, report) => results.filter((result) => result.object?.value === object).map((result) => ({ ...result, report }))
/** The results that belong to one property. */
export const ofProperty = (findings, property) => findings.filter(({ path }) => path[0] === property)
