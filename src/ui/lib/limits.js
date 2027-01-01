import { read } from './api.js'

/** The limits that the administrator set for the pages. They protect the memory of the browser. */

/** These values apply until the service answers, and also for a service without this answer. */
const USUAL = { maxFound: 10000, maxFindings: 5000, maxReports: 20, maxRuns: 500, maxImports: 1000, maxTimes: 3000, parallelUploads: 1, parallelTimes: 6, maxColumns: 100, maxValues: 5_000_000, maxSubstations: 1000, nearDays: 7, gridCheckSeconds: 60 }
let values = USUAL
let request = null

// [impl->dsn~page-limits~5]
/** An incorrect value would stop a page. Thus the usual value replaces it. */
export const setLimits = (found) => { values = Object.fromEntries(Object.entries(USUAL).map(([name, usual]) => [name, Number.isInteger(found?.[name]) && found[name] > 0 ? found[name] : usual])) }
export const limits = () => values
/** Read the limits one time. No page waits for the answer. After a problem, the next load of the data tries it again. */
export const readLimits = () => request ??= read('/limits').then(setLimits).catch(() => { request = null })
/** What the administrator can do. */
export const adviceFor = (setting) => `An administrator can increase the setting ${setting}.`
