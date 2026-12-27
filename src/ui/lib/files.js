import { showTime } from './model.js'
import { counted } from './names.js'

/** Functions for the page with the files and the branches. */

// [impl->dsn~ui-files~1]
export const typeOf = (name) => /\.(zip|cimx)$/i.test(name) ? 'application/zip' : 'application/xml'

export function importPath(base, branch, kind = '') {
  const parameters = new URLSearchParams({ branch })
  if (kind) parameters.set('kind', kind)
  return `${base}/cimxml?${parameters}`
}

/** The exchanges from which a difference can start, from new to old. After this exchange, the receiver of the file had the same data. */
export function startsOf(log) {
  const found = log.filter(({ result, models }) => result === 'DONE' && models.length).slice(0, 20)
  const same = Object.groupBy(found, ({ time }) => showTime(time))
  // Many files can arrive in one second.
  const exact = ({ time }) => same[showTime(time)].length > 1 ? `, exactly ${time.slice(11).replace('Z', '')}` : ''
  return found.map((item) => ({ id: item.id, text: `the ${item.type.toLowerCase()} of ${showTime(item.time)}${exact(item)}${item.receiver ? ` for ${item.receiver}` : ''} (${counted(item.models.length, 'model')})` }))
}

// [impl->dsn~receivers~1]
/** The names of the receivers in the last exchanges. */
export const receiversOf = (log) => [...new Set(log.map(({ receiver }) => receiver).filter(Boolean))].sort((a, b) => a.localeCompare(b))

/**
 * @param times the times of a day or of all data. With an empty list, the export contains the selected time.
 * @param exchange the number of the exchange from which the differences start. Without it, they start from the models that the receiver got before.
 * @param receiver the name of the receiver for the list of exchanges. Without it, the differences start from the last exchanged version.
 */
export function exportPath(base, context, isDifference, times = [], exchange = '', receiver = '') {
  const parameters = new URLSearchParams(context)
  if (times.length) {
    parameters.set('scenarioTime', times[0])
    parameters.set('until', times.at(-1))
    // These selections are for one time only.
    for (const name of ['start', 'version']) parameters.delete(name)
  }
  if (isDifference) parameters.set('difference', 'true')
  if (isDifference && exchange) parameters.set('exchange', exchange)
  if (receiver.trim()) parameters.set('receiver', receiver.trim())
  return `${base}/cimxml?${parameters}`
}

// [impl->dsn~ui-export~3]
export const FORMATS = [['cimxml', 'CIMXML models (.cimxml.zip)'], ['jsonld', 'JSON-LD for other RDF databases (.jsonld.gz)'], ['jelly', 'Jelly for other RDF databases (.jelly.gz)']]

export function viewPath(base, context, format) {
  const parameters = new URLSearchParams(context)
  parameters.set('format', format)
  return `${base}/context/data?${parameters}`
}

export function scenarioPath(dataset, version, isDifference) {
  const parameters = new URLSearchParams(version)
  if (isDifference) parameters.set('difference', 'true')
  return `/${encodeURIComponent(dataset)}/scenario/cimxml?${parameters}`
}

/** Describe a downloaded file for the user. */
export function describeFile({ name, content, leftOut = 0 }) {
  const size = `${name}, ${Math.ceil(content.size / 1024).toLocaleString('en')} kB`
  return leftOut ? `${size}. ${leftOut} ${leftOut === 1 ? 'model is' : 'models are'} not in the file: outside the period, or not in agreement with the other data.` : size
}

// [impl->dsn~ui-load-branches~1]
export const loadPath = (dataset, branch, isLoaded) =>
  `/datasets/${encodeURIComponent(dataset)}/${isLoaded ? 'unload' : 'load'}?${new URLSearchParams({ branch })}`

/**
 * Do one step after the other, and tell each result. A step that fails stops the steps after it,
 * because a file can need the files before it.
 */
export async function runSteps(steps, report) {
  const results = []
  for (const [text, step] of steps) {
    report(text, results)
    try {
      results.push({ isDone: true, text, detail: await step() })
    } catch (error) {
      results.push({ isDone: false, text, detail: error.message })
      for (const [skipped] of steps.slice(results.length)) results.push({ isDone: false, text: skipped, detail: 'This step did not start.' })
      break
    }
  }
  report('', results)
  return results
}

/** Let the browser save a text as a file. */
export function save(name, content, type) {
  const address = URL.createObjectURL(content instanceof Blob ? content : new Blob([content], { type }))
  const anchor = document.createElement('a')
  anchor.href = address
  anchor.download = name
  anchor.click()
  setTimeout(() => URL.revokeObjectURL(address), 60000)
}
