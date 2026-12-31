import { flushSync, mount, unmount } from 'svelte'
import { vi } from 'vitest'
import { readSelection } from '../../../src/ui/lib/model.js'
import { forgetWay } from '../../../src/ui/lib/way.svelte.js'
import { NO_TITLES } from '../../../src/ui/lib/versions.js'
import Host from './Host.svelte'

/** Show a page without a server. The test supplies the answers, and can delay each of them. */

/** An answer that waits until the test calls "open". */
export function gate() {
  let open
  const wait = new Promise((resolve) => { open = resolve })
  return { wait, open }
}

export const json = (value, { status = 200, headers = {} } = {}) => new Response(JSON.stringify(value), { status, headers })
export const rows = (bindings) => json({ results: { bindings } })

/**
 * @param answer gets the method with the address, the body and the headers of a request. It returns a response, a promise or an error.
 * @returns the texts of all requests, for example "POST /grid/version/merge"
 */
export function serve(answer) {
  const requests = []
  vi.stubGlobal('fetch', vi.fn(async (path, { method = 'GET', body, headers = {}, signal } = {}) => {
    requests.push({ line: `${method} ${path}`, body, headers })
    const response = await answer(`${method} ${path}`, body, headers)
    if (signal?.aborted) throw new DOMException('The page stopped the request.', 'AbortError')
    if (response instanceof Error) throw response
    return response ?? json([])
  }))
  return requests
}

let shown = null
/** @returns { terms, props, change } "terms" has the open card, and "change" gives the page a new selection or new data */
export function show(Page, { search, data, ...others }) {
  close()
  let props = $state.raw({ selection: readSelection(search), data, navigate: vi.fn(), reload: vi.fn(), settings: { list: null }, titles: NO_TITLES, ...others })
  let terms
  shown = mount(Host, { target: document.body, props: { Page, get props() { return props }, onterms: (found) => { terms = found } } })
  flushSync()
  return { terms, get props() { return props }, change({ search: next, ...more }) { props = { ...props, ...more, ...next === undefined ? {} : { selection: readSelection(next) } }; flushSync() } }
}
/** Show the complete application at an address. */
export function open(App, search) {
  close()
  history.replaceState(null, '', search)
  shown = mount(App, { target: document.body, props: { appearance: 'light', setAppearance: () => {} } })
  flushSync()
}
export function close() {
  if (shown) unmount(shown)
  shown = null
  forgetWay()
  document.body.replaceChildren()
}

export const button = (name) => [...document.querySelectorAll('button')].find((item) => item.textContent.trim() === name)
export async function press(name) {
  await vi.waitFor(() => { if (!button(name) || button(name).disabled) throw new Error(`There is no active button "${name}" in: ${document.body.textContent}`) })
  button(name).click()
  flushSync()
}
/** Enter a text into a field, as a user does. */
export function enter(field, text) {
  field.value = text
  field.dispatchEvent(new Event('input', { bubbles: true }))
  flushSync()
}
