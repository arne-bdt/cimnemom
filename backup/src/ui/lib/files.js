import { showTime } from './model.js'
import { counted } from './names.js'

/** Functions for the page with the files and the branches. */

// [impl->dsn~ui-files~4]
export const typeOf = (name) => /\.(zip|cimx)$/i.test(name) ? 'application/zip' : 'application/xml'

/**
 * @param isBackground the answer comes when the data is readable, and the server saves it later
 * @param newest the models that the user selected as the newest version of master data
 * @param omitsOthers the server leaves out the files whose profiles are not in the master data
 * @param rejectsLater the server must not import a file for a later date into master data
 */
export function importPath(base, branch, kind = '', isBackground = false, { newest = [], rejectsLater = false, omitsOthers = false } = {}) {
  const parameters = new URLSearchParams({ branch })
  if (kind) parameters.set('kind', kind)
  if (isBackground) parameters.set('save', 'background')
  for (const model of newest) parameters.append('newest', model)
  if (rejectsLater) parameters.set('later', 'reject')
  if (omitsOthers) parameters.set('omit', 'only-in-studies')
  return `${base}/cimxml?${parameters}`
}

// [impl->dsn~ui-parallel-imports~1]
/** The address of an import that must come after a different one. Both are UUIDs, and `after` is undefined for the first import. */
export const inSequence = (path, { request, after }) => `${path}&${new URLSearchParams({ request, ...after ? { after } : {} })}`

/** The exchanges from which a difference can start, from new to old. After this exchange, the receiver of the file had the same data. */
export function startsOf(log) {
  // Many files can arrive in one second. The number makes each text different.
  return log.filter(({ result, models }) => result === 'DONE' && models.length).slice(0, 20).map((item) => ({ id: item.id, text: `the ${item.type.toLowerCase()} ${item.id} of ${showTime(item.time)}${item.receiver ? ` for ${item.receiver}` : ''} (${counted(item.models.length, 'model')})` }))
}

// [impl->dsn~receivers~1]
/** The names of the receivers in the last exchanges. */
export const receiversOf = (log) => [...new Set(log.map(({ receiver }) => receiver).filter(Boolean))].sort((a, b) => a.localeCompare(b))

/**
 * @param times the times of a day or of all data. With an empty list, the export contains the selected time.
 * @param exchange the number of the exchange from which the differences start. Without it, they start from the models that the receiver got before.
 * @param receiver the name of the receiver for the list of exchanges. Without it, the differences start from the last exchanged version.
 * @param internal the internal profiles that the user selected
 * @param scenarioTime the time for the headers of an export from master data. Without it, the server uses the time of the last change.
 */
export function exportPath(base, context, isDifference, times = [], exchange = '', receiver = '', internal = [], scenarioTime = '') {
  const parameters = new URLSearchParams(context)
  if (times.length) {
    parameters.set('scenarioTime', times[0])
    parameters.set('until', times.at(-1))
    // These selections are for one time only.
    for (const name of ['start', 'version']) parameters.delete(name)
  }
  if (scenarioTime) parameters.set('scenarioTime', scenarioTime)
  if (isDifference) parameters.set('difference', 'true')
  if (isDifference && exchange) parameters.set('exchange', exchange)
  if (receiver.trim()) parameters.set('receiver', receiver.trim())
  for (const name of internal) parameters.append('internal', name)
  return `${base}/cimxml?${parameters}`
}

// [impl->dsn~ui-export~7]
export const FORMATS = [['cimxml', 'CIMXML models (.cimxml.zip)'], ['jsonld', 'JSON-LD for other RDF databases (.jsonld.gz)'], ['jelly', 'Jelly for other RDF databases (.jelly.gz)']]

export function viewPath(base, context, format, internal = []) {
  const parameters = new URLSearchParams(context)
  parameters.set('format', format)
  for (const name of internal) parameters.append('internal', name)
  return `${base}/context/data?${parameters}`
}

/** The forms of the archive of a study: the key, the name, and what the user must know for the choice. */
export const STUDY_FORMS = [
  ['full', 'Only full models', 'The largest file. If an hour gets lost, all other hours are still complete.'],
  ['first', 'Differences from the first time', 'A small file. All later hours need the first time of the same authority. If a different hour gets lost, the others still operate.'],
  ['previous', 'Differences from the time before', 'Usually the smallest file. If an hour gets lost, the receiver cannot use the hours after it.']]

/** @param form a key of STUDY_FORMS */
export function studyPath(dataset, version, form, internal = []) {
  const parameters = new URLSearchParams(version)
  if (form !== 'full') parameters.set('difference', 'true')
  if (form === 'first') parameters.set('from', 'first')
  for (const name of internal) parameters.append('internal', name)
  return `/${encodeURIComponent(dataset)}/study/cimxml?${parameters}`
}

/** Describe a downloaded file for the user. */
export function describeFile({ name, content, leftOut = 0, internal = [] }) {
  const notes = [leftOut ? `${leftOut} ${leftOut === 1 ? 'model is' : 'models are'} not in the file: outside the period, or not in agreement with the other data.` : '',
    internal.length ? `The file does not contain the internal ${internal.length === 1 ? 'profile' : 'profiles'} ${internal.join(', ')}.` : ''].filter(Boolean)
  return [`${name}, ${Math.ceil(content.size / 1024).toLocaleString('en')} kB${notes.length ? '.' : ''}`, ...notes].join(' ')
}

// [impl->dsn~ui-load-branches~2]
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

/** The result of an import */
export const describeImport = (commit) => commit ? `Commit ${commit.id.slice(-8)}: ${commit.message}` : 'There was nothing to change.'

/** Let the browser save a text as a file. */
export function save(name, content, type) {
  const address = URL.createObjectURL(content instanceof Blob ? content : new Blob([content], { type }))
  const anchor = document.createElement('a')
  anchor.href = address
  anchor.download = name
  anchor.click()
  setTimeout(() => URL.revokeObjectURL(address), 60000)
}
