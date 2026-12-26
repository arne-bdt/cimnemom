/** Functions for the page with the files and the branches. */

// [impl->dsn~ui-files~1]
export const typeOf = (name) => /\.(zip|cimx)$/i.test(name) ? 'application/zip' : 'application/xml'

export function importPath(base, branch, kind = '') {
  const parameters = new URLSearchParams({ branch })
  if (kind) parameters.set('kind', kind)
  return `${base}/cimxml?${parameters}`
}

/** @param times the times of a day or of all data. With an empty list, the export contains the selected time. */
export function exportPath(base, context, isDifference, times = []) {
  const parameters = new URLSearchParams(context)
  if (times.length) {
    parameters.set('scenarioTime', times[0])
    parameters.set('until', times.at(-1))
    // These selections are for one time only.
    for (const name of ['start', 'version']) parameters.delete(name)
  }
  if (isDifference) parameters.set('difference', 'true')
  return `${base}/cimxml?${parameters}`
}

// [impl->dsn~ui-export~1]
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
