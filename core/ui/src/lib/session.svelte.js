import { Failure, get, post } from './api.js'
import { errorText, textOf } from './texts.js'

/**
 * What all pages share: the person, the address in the browser, the installed components, and one message.
 * "isConnected" is null until the first answer about the events.
 */

export const session = $state({ me: null, components: [], message: null, saved: null, isConnected: null, route: readRoute() })

/** The addresses "#/study:ID/OBJECT" and "#/change/study:ID". Without them, the page shows all studies. */
function readRoute() {
  const [page, rest] = location.hash.replace(/^#\/?/, '').split('/').map(decodeURIComponent)
  return page === 'change' ? { page, ref: rest } : page ? { page: 'study', ref: page, object: rest ?? null } : { page: 'home' }
}
export const studyLink = (ref, object) => `#/${ref}${object ? `/${encodeURIComponent(object)}` : ''}`
export const changeLink = (ref) => `#/change/${ref}`
export const go = (link) => { location.hash = link }

export function tell(message, kind = 'success') {
  session.message = { text: message, kind }
}
/** Do something and tell an error. The result is undefined after an error. */
export async function attempt(action) {
  try {
    return await action()
  } catch (error) {
    if (error.code === 'not-logged-in' && session.me) session.me = { ...session.me, name: null }
    else tell(errorText(error instanceof Failure ? error : { code: 'internal' }), 'error')
    if (!(error instanceof Failure)) console.error(error)
  }
}

/** The pages of a component are one file with the function "start". An error in it has no effect on the other pages. */
async function startComponent(component) {
  try {
    const module = component.pages && await import(/* @vite-ignore */ `/api/components/${component.name}/ui.js`)
    return { ...component, part: module ? module.start({ get: (path, parameters) => get(`/api/components/${component.name}/${path}`, parameters), text: textOf(component) }) : {} }
  } catch (error) {
    console.error(component.name, error)
    return { ...component, part: {} }
  }
}

export async function login(name) {
  session.me = name ? await post('/api/login', { name }) : await get('/api/me')
  if (session.me.name) session.components = await Promise.all((await get('/api/components')).map(startComponent))
}

const listeners = new Set()
/** Call the function after each save of each person, and after the connection was lost. */
export function onSaved(listener) {
  listeners.add(listener)
  return () => listeners.delete(listener)
}
export function listen() {
  const events = new EventSource('/api/events')
  events.addEventListener('ready', () => {
    // Events can get lost without a connection, so the page reads its data again.
    if (session.isConnected === false) listeners.forEach((listener) => listener(null))
    session.isConnected = true
  })
  events.addEventListener('saved', ({ data }) => {
    const saved = JSON.parse(data)
    // Saves in other studies must not replace the notice of this study.
    if (saved.grid === session.route.ref && saved.change?.who !== session.me.name) session.saved = saved
    listeners.forEach((listener) => listener(saved))
  })
  events.onerror = () => { session.isConnected = false }
  return () => events.close()
}

addEventListener('hashchange', () => {
  session.route = readRoute()
  if (session.message?.kind === 'error') session.message = null
})
