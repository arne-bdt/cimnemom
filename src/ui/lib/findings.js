import { read, readResults } from './api.js'
import { isDone } from './rules.js'
import { readReport } from './shapes.js'

/** A longer report would delay a page that shows only one object. */
const MOST = 5000

// [impl->dsn~ui-findings~1]
/** The results for one object from the newest report of each rule set. If a report is not available, the result has no findings. */
export async function readFindings(base, commit, object, signal) {
  try {
    const reports = (await read(`${base}/validations?${new URLSearchParams({ commit })}`, signal)).filter(isDone)
    const newest = reports.toSorted((a, b) => b.created.localeCompare(a.created)).filter((report, i, all) => all.findIndex((other) => other.ruleSet === report.ruleSet) === i)
    const useful = newest.filter(({ violations, warnings, infos }) => { const count = violations + warnings + infos; return count > 0 && count <= MOST })
    const results = await Promise.all(useful.map(async ({ id }) => findingsOf(readReport(await readResults(`${base}/validations/${encodeURIComponent(id)}/report`, signal)), object, id)))
    return results.flat()
  } catch (error) {
    if (error.name === 'AbortError') throw error
    return []
  }
}
export const findingsOf = (results, object, report) => results.filter((result) => result.object?.value === object).map((result) => ({ ...result, report }))
/** The results that belong to one property. */
export const ofProperty = (findings, property) => findings.filter(({ path }) => path[0] === property)
