import { profileOf } from '@cimnemom/cim'
import { contextParameters, versionParameters } from './model.js'
import { branchOf } from './session.js'
import { VIEWS } from './views.js'

/** The messages of the service about changes, and the pages that load again automatically. */

// [impl->dsn~ui-refresh~4]
/** The address of the messages for a page. It is null if the page cannot change, or if a reload is not useful. */
export function eventsAddress(selection, data) {
  const { reload, isAll } = VIEWS[selection.view]
  if (!reload || !branchOf(selection)) return null
  const parameters = isAll ? new URLSearchParams(versionParameters(selection.at)) : contextParameters(selection, data)
  return `${data.base}/${isAll ? 'models' : 'context'}/events?${parameters}`
}

const MOST = 6
/** The profiles of the changed graphs, for example "EQ (boundary), SSH". */
export function changedProfiles(graphs) {
  const names = [...new Set(graphs.map((graph) => {
    const kind = graph.split(':')[1]
    return `${profileOf(graph)}${['model', 'header'].includes(kind) ? '' : ` (${kind})`}`
  }))].sort()
  return names.length > MOST ? `${names.slice(0, MOST).join(', ')} and ${names.length - MOST} more` : names.join(', ')
}

const AGAIN = 30_000
const PATIENCE = 10_000
/**
 * Get the messages about changes until the caller stops it. The browser connects again after an interruption, but not after an
 * answer with an error status, for example while the service starts. Then this function does it.
 * @param onchange  gets the commit and the names of the changed graphs
 * @param onend     gets the reason why there are no more messages
 * @param onstate   gets false if the connection is interrupted for some time, and true when it operates again
 */
export function subscribe(address, { onchange, onend, onstate }, Source = globalThis.EventSource) {
  let source = null
  let again = 0
  let late = 0
  const stop = () => { source?.close(); clearTimeout(again); clearTimeout(late); late = 0 }
  function open() {
    source = new Source(address)
    source.addEventListener('open', () => { clearTimeout(late); late = 0; onstate(true) })
    source.addEventListener('change', (event) => { const { commit, graphs } = JSON.parse(event.data); onchange(commit, graphs) })
    source.addEventListener('end', (event) => { stop(); onend(JSON.parse(event.data).reason) })
    source.addEventListener('error', () => {
      late ||= setTimeout(() => onstate(false), PATIENCE)
      if (source.readyState === 2) { clearTimeout(again); again = setTimeout(open, AGAIN) }
    })
  }
  open()
  return stop
}
