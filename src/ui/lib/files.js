/** Functions for the page with the files and the branches. */

// [impl->dsn~ui-files~1]
export const typeOf = (name) => /\.(zip|cimx)$/i.test(name) ? 'application/zip' : 'application/xml'

export function importPath(base, branch, kind = '') {
  const parameters = new URLSearchParams({ branch })
  if (kind) parameters.set('kind', kind)
  return `${base}/cimxml?${parameters}`
}

export function exportPath(base, context, isDifference) {
  const parameters = new URLSearchParams(context)
  if (isDifference) parameters.set('difference', 'true')
  return `${base}/cimxml?${parameters}`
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
