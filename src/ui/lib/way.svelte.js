import { tick, untrack } from 'svelte'
import { isLoading } from './loading.js'
import { readSelection, writeSelection } from './model.js'
import { areaOf, keyOf } from './views.js'

/**
 * The way of the user through the pages. Each entry in the history of the browser is one step. For each step, the browser window
 * remembers the position, the line with the focus, the open parts and the choices that are not in the address. Thus the button
 * "Back", and a link to the list from which the user came, show the page as the user left it.
 */
// [impl->dsn~ui-way-back~2]

const KEY = 'cimnemom.way'
/** The step before this one, its address, its place on the page, and its choices */
const EMPTY = { from: '', address: '', place: null, kept: {} }
// eslint-disable-next-line svelte/prefer-svelte-reactivity -- only the present step changes the page
const steps = new Map()
let id = ''
let current = $state.raw(EMPTY)
/** The steps of an earlier load of this window. A browser can prohibit the storage. Then only a reload loses the position. */
function readSteps() {
  try { return Object.entries(JSON.parse(sessionStorage.getItem(KEY)) ?? {}) } catch { return [] }
}
function writeSteps() {
  leaveStep()
  try { sessionStorage.setItem(KEY, JSON.stringify(Object.fromEntries(steps))) } catch { /* The page also operates without the storage. */ }
}
const set = (change) => { current = { ...current, ...change }; if (id) steps.set(id, current) }
function use(next, step) {
  id = next
  current = step
  steps.set(id, current)
}

const root = () => document.querySelector('main')
/** The areas that move inside of the page */
const AREAS = '.scroll, nav, .projects-line, .workflow-diagram, .over-time'
const digits = /[\d.,\s]+/g
/** The version and the context of a link. The user can change them before the way back. */
const CONTEXT = ['at', 'into', 'scenarioTime', 'mas', 'start', 'version']
function withoutContext(name) {
  const [start, search] = name.split('?')
  if (search === undefined) return name
  // eslint-disable-next-line svelte/prefer-svelte-reactivity -- only this function reads it
  const parameters = new URLSearchParams(search)
  for (const part of CONTEXT) parameters.delete(part)
  return `${start}?${parameters}`
}
/** An element has the same name after the page shows it again: its identifier, its address, its label or its text. Without them, the name is empty. */
function nameOf(element) {
  if (element.id && !/^ccs-/.test(element.id)) return `#${element.id}`
  // Carbon gives a new identifier to a field at each load. The label stays the same.
  const text = element.getAttribute('href') ?? element.getAttribute('aria-label') ?? (element.labels?.[0] ?? element).textContent.trim()
  return text && `${element.localName} ${element.localName === 'summary' ? text.replace(digits, ' ').trim() : text}`
}
const allOf = (tag, name, main, change = (text) => text) => [...main.querySelectorAll(tag)].filter((element) => change(nameOf(element)) === name)
/** The name of an element, and its number between the elements with the same name: first the complete name, then the name without the context */
function signOf(element, main) {
  const [tag, name] = [element.localName, nameOf(element)]
  const short = withoutContext(name)
  return { tag, name, number: allOf(tag, name, main).indexOf(element), short, shortNumber: short === name ? 0 : allOf(tag, short, main, withoutContext).indexOf(element) }
}
function find({ tag, name, number, short, shortNumber }, main) {
  const same = allOf(tag, name, main)
  if (same.length || short === name) return same[number] ?? same[0]
  const similar = allOf(tag, short, main, withoutContext)
  return similar[shortNumber] ?? similar[0]
}
/** The parts that the user opened or closed. The page itself decides about all others. */
let touched = new WeakSet()
const touch = (event) => { const summary = event.target.closest?.('summary'); if (summary) touched.add(summary) }

/** Remember the place of the present step. The element is the link that the user selected, or the one with the focus. */
export function leaveStep(element = document.activeElement) {
  const main = root()
  // While the page goes back to a place, this place is still the correct one.
  if (!id || !main || stop) return
  const line = element && element !== main && main.contains(element) && nameOf(element) ? { ...signOf(element, main), top: element.getBoundingClientRect().top } : null
  set({ place: { y: scrollY, line, open: [...main.querySelectorAll('details > summary')].filter((summary) => touched.has(summary)).map((summary) => ({ ...signOf(summary, main), isOpen: summary.parentElement.open })),
    areas: [...main.querySelectorAll(AREAS)].flatMap((area, number) => area.scrollLeft || area.scrollTop ? [[number, area.scrollLeft, area.scrollTop]] : []) } })
}

let stop = null
const INPUT = ['wheel', 'touchstart', 'pointerdown', 'keydown']
/**
 * Go to the place of the present step. The data of the page can need some time. Thus this function tries again until all data is there, or until the user does something.
 * @param isBusy tells if the application still loads
 */
async function showPlace(isBusy) {
  stop?.()
  const { place } = current
  const before = document.activeElement
  if (!place) { scrollTo(0, 0); return }
  let isActive = true
  // eslint-disable-next-line svelte/prefer-svelte-reactivity -- no part of the page reads it
  const opened = new Set()
  const end = () => { isActive = false; stop = null; for (const type of INPUT) removeEventListener(type, end, true) }
  stop = end
  for (const type of INPUT) addEventListener(type, end, { capture: true, passive: true })
  const show = () => {
    const main = root()
    if (!main) return
    for (const [number, sign] of place.open.entries()) {
      const summary = opened.has(number) ? null : find(sign, main)
      if (!summary) continue
      opened.add(number)
      touched.add(summary)
      summary.parentElement.open = sign.isOpen
    }
    const areas = main.querySelectorAll(AREAS)
    for (const [number, left, top] of place.areas) if (areas[number]) Object.assign(areas[number], { scrollLeft: left, scrollTop: top })
    const line = place.line && find(place.line, main)
    // The line has the same height in the window as before, also if there is more or less above it now.
    if (line) scrollBy(0, line.getBoundingClientRect().top - place.line.top)
    else scrollTo(0, place.y)
    return line
  }
  await tick()
  // The last try is after the page drew all of its data.
  for (let calm = 0; isActive && calm < 2;) {
    show()
    calm = isBusy() || isLoading() ? 0 : calm + 1
    await new Promise((next) => { requestAnimationFrame(next) })
  }
  if (!isActive) return
  const line = show()
  end()
  if (!line) return
  // The user or the page possibly selected a different element during the load. Its focus stays there.
  const active = document.activeElement
  if (active !== before && active !== line && root().contains(active)) return
  line.focus({ preventScroll: true })
  mark(line)
}
/** The line from which the user came has a mark until the next action. */
function mark(element) {
  const line = element.closest('tr, li') ?? element
  line.dataset.last = ''
  const clear = () => { delete line.dataset.last; for (const type of INPUT) removeEventListener(type, clear, true) }
  for (const type of INPUT) addEventListener(type, clear, { capture: true, passive: true })
}

const newId = () => crypto.randomUUID?.() ?? `${Date.now()}-${Math.random()}`
/** @returns the function that ends the work */
export function startWay(isBusy) {
  history.scrollRestoration = 'manual'
  steps.clear()
  for (const [key, step] of readSteps()) steps.set(key, step)
  const known = history.state?.step
  use(known && steps.has(known) ? known : newId(), steps.get(known) ?? { ...EMPTY, address: location.search })
  history.replaceState({ step: id }, '')
  if (current.place) showPlace(isBusy)
  addEventListener('pagehide', writeSteps)
  addEventListener('click', touch, true)
  return () => { stop?.(); removeEventListener('pagehide', writeSteps); removeEventListener('click', touch, true) }
}
/** Change the address of the present step. */
export function replaceStep(address) {
  // A browser permits only some changes in a short time. The choice then stays in the memory of the page.
  try { history.replaceState({ step: id }, '', address) } catch { return }
  set({ address })
}
/** The choices stay while the page only shows a different part of the same content. */
const keptFor = (address) => keyOf(readSelection(address)) === keyOf(readSelection(current.address)) ? current.kept : {}
/** Go to a new address. */
export function pushStep(address, element) {
  leaveStep(element)
  const next = { ...EMPTY, from: id, address, kept: keptFor(address) }
  use(newId(), next)
  history.pushState({ step: id }, '', address)
}
/** The browser went to a different address, but the user stays at the present step. */
export function repeatStep() {
  leaveStep()
  use(newId(), current)
  history.pushState({ step: id }, '', current.address || location.pathname)
}
/**
 * The browser shows a different entry of its history. The document still contains the page of the step before.
 * @returns the function that goes to the place after the page has its new address
 */
export function enterStep(isBusy) {
  leaveStep()
  stop?.()
  const next = history.state?.step
  // Only a part of the same page, for example "Skip to main content"
  if (!next && location.search === current.address) { history.replaceState({ step: id }, ''); return () => {} }
  use(next ?? newId(), steps.get(next) ?? { ...EMPTY, address: location.search })
  if (!next) history.replaceState({ step: id }, '')
  return () => showPlace(isBusy)
}

/** These parameters only change which part of a list is visible, and in which sequence. */
const VIEW_OF_LIST = ['page', 'sort', 'profile', 'property', 'state', 'day', 'days']
/** The same list in a different version is still the same list, because the first change of an object makes a copy of the branch. */
const listOf = (selection) => writeSelection({ ...selection, ...Object.fromEntries(VIEW_OF_LIST.map((name) => [name, ''])), at: '', into: '', scenarioTime: '', mas: [], start: '', version: '' })
/**
 * A link in a page can lead to the list from which the user came, for example from an object to all objects of its type.
 * @returns the address with the filter, the sequence and the page of the list, and its step. It is null for all other links.
 */
export function wayBack(address) {
  const wanted = readSelection(address)
  if (VIEW_OF_LIST.some((name) => wanted[name]) || listOf(wanted) === listOf(readSelection(current.address))) return null
  for (let step = steps.get(current.from); step; step = steps.get(step.from)) {
    const selection = readSelection(step.address)
    if (listOf(selection) === listOf(wanted)) return { step, address: writeSelection({ ...wanted, ...Object.fromEntries(VIEW_OF_LIST.map((name) => [name, selection[name]])) }) }
    // A list of a different task is not the way back.
    if (areaOf(selection.view) !== areaOf(wanted.view)) return null
  }
  return null
}
/** Go to a list again, as the user left it. */
export function returnTo({ step, address }, element, isBusy) {
  pushStep(address, element)
  set({ place: step.place, kept: step.kept, from: step.from })
  return () => showPlace(isBusy)
}

// [impl->dsn~ui-way-back~2]
/** A choice on a page that is not in the address, for example the text of a filter. It is there again if the user comes back to this step. */
export const keep = (name, initial) => ({
  get value() { return Object.hasOwn(current.kept, name) ? current.kept[name] : initial },
  // An effect that stores a choice must not run again because of the other choices.
  set value(value) { untrack(() => set({ kept: { ...current.kept, [name]: value } })) },
})
/** Only for tests: the page starts without a way. */
export function forgetWay() {
  stop?.()
  steps.clear()
  id = ''
  current = EMPTY
  touched = new WeakSet()
}
