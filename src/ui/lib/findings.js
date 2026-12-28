import { read, readResults } from './api.js'
import { ALL_RULE_SETS, contextOfGate, readGates } from './gates.js'
import { isDone, severityParameters } from './rules.js'
import { readReport, withOwnSeverities } from './shapes.js'

/** A longer report would delay a page that shows only one object. */
const MOST = 5000
/** A context without a selected authority can have many grids, and each of them has its own reports. */
const MOST_REPORTS = 8

// [impl->dsn~ui-findings~2]
/**
 * The results for one object from the newest report of each rule set. If a report is not available, the result has no findings.
 * @param context the authorities and the time of the page. A report about the same data can belong to an older commit.
 */
export async function readFindings(base, commit, context, object, signal) {
  try {
    const at = `commit=${commit}`
    const [reports, overview] = await Promise.all([read(`${base}/validations?${new URLSearchParams({ commit })}`, signal), readGates(base, at, [ALL_RULE_SETS, ...context.mas.length ? contextOfGate(context) : []], signal).catch((error) => {
      if (signal?.aborted) throw error
      return { gates: [] }
    })])
    const same = overview.gates.flatMap((gate) => gate.scopes.filter((scope) => scope.report && scope.sets !== null).map((scope) => ({ ...scope, id: scope.report, ruleSet: gate.name, isPresent: true })))
    const newest = reports.filter(isDone).toSorted((a, b) => b.created.localeCompare(a.created)).filter((report, i, all) => all.findIndex((other) => other.ruleSet === report.ruleSet) === i)
      .filter((report) => !same.some((other) => other.ruleSet === report.ruleSet))
    const useful = [...same, ...newest].filter(({ violations, warnings, infos }) => { const count = violations + warnings + infos; return count > 0 && count <= MOST }).slice(0, MOST_REPORTS)
    const results = await Promise.all(useful.map(async ({ id, ruleSet, isPresent }) => {
      const path = `${base}/validations/${encodeURIComponent(id)}`
      // An older report gets the severities of this version.
      const [{ rules }, text] = await Promise.all([read(`${path}${isPresent ? severityParameters(ruleSet, at) : ''}`, signal), readResults(`${path}/report`, signal)])
      return findingsOf(withOwnSeverities(readReport(text), rules), object, id)
    }))
    return results.flat()
  } catch (error) {
    if (error.name === 'AbortError') throw error
    return []
  }
}
export const findingsOf = (results, object, report) => results.filter((result) => result.object?.value === object).map((result) => ({ ...result, report }))
/** The results that belong to one property. */
export const ofProperty = (findings, property) => findings.filter(({ path }) => path[0] === property)
