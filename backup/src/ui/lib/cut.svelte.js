import { getSession, may } from './access.js'
import { query } from './api.js'
import { showAuthority, versionParameters } from './model.js'
import { PLACE, SELECT } from './movetexts.js'
import { readObjects } from './objects.js'
import { branchOf, isEdit } from './session.js'
import { openContext } from './view.js'
import { iri } from '@cimnemom/cim'

/** The objects that the user selected, and the objects that are cut. Nothing here changes data. */

const CUT = 'cimnemom.cut'
const session = () => { try { return globalThis.sessionStorage ?? null } catch { return null } }
export function readStored(name, storage = session()) {
  try { return JSON.parse(storage?.getItem(name) ?? 'null') } catch { return null }
}
export function writeStored(name, value, storage = session()) {
  // A full or blocked storage does not stop the user. After a reload, the value is then absent.
  try { if (value === null) storage?.removeItem(name); else storage?.setItem(name, JSON.stringify(value)) } catch { /* The page operates without it. */ }
}

// [impl->dsn~ui-move-cut~2]
export const nameOfPlace = ({ kind, mas }) => (PLACE[kind] ?? PLACE.grid)(showAuthority(mas))
/** A place as one text of the address, for example "grid http://example.org/north" */
export const keyOfPlace = ({ kind, mas }) => `${kind} ${mas}`
export function readPlace(key) {
  const [, kind, mas] = /^(grid|boundary|common) (.+)$/.exec(key) ?? []
  return kind ? { kind, mas } : null
}
export const isSamePlace = (a, b) => Boolean(a && b) && keyOfPlace(a) === keyOfPlace(b)

// [impl->dsn~ui-move-select~1]
/**
 * Objects can move only in master data and only in a branch, and the user must have the right. The server makes the decision for each move.
 * @returns the key of the reason in CUT.reasons, or an empty text if a move is possible
 */
export const reasonAgainst = (selection) => getSession().content === 'STUDY' ? 'study' : !may('EDIT') ? 'role' : !isEdit(selection) && !branchOf(selection) ? 'fixed' : ''
export const mayMove = (selection) => !reasonAgainst(selection)

const BLOCK = 200
/** The grid comes first, because a boundary can also contain the containers of a grid. */
const KINDS = ['grid', 'boundary', 'common']
/**
 * The place of some objects in the present context.
 * @returns { from, objects }
 */
export async function findPlace(data, selection, wanted) {
  const { report, classes } = await openContext(data, selection)
  const kinds = new Map(data.entries.map((entry) => [entry.data.data, entry.kind]))
  const models = report.models.filter((item) => item.mas && !item.result && kinds.has(item.data)).toSorted((a, b) => KINDS.indexOf(kinds.get(a.data)) - KINDS.indexOf(kinds.get(b.data)))
  const places = new Map(models.map((item) => [item.data, { kind: kinds.get(item.data), mas: item.mas }]))
  const rows = []
  for (let start = 0; models.length && start < wanted.length; start += BLOCK) {
    rows.push(...await query(data.base, new URLSearchParams(versionParameters(selection.at)), `SELECT ?graph ?object ?type WHERE { VALUES ?object { ${wanted.slice(start, start + BLOCK).map((item) => iri(item.iri)).join(' ')} }
      VALUES ?graph { ${models.map((item) => iri(item.data)).join(' ')} } GRAPH ?graph { ?object a ?type } }`))
  }
  const order = models.map((item) => item.data)
  const found = readObjects(rows.sort((a, b) => order.indexOf(a.graph.value) - order.indexOf(b.graph.value)), classes)
  const missing = wanted.filter((item) => !found.has(item.iri))
  if (missing.length) throw new Error(SELECT.notHere(missing.map((item) => item.name || item.iri)))
  const all = new Map(wanted.map((item) => places.get(found.get(item.iri).graph)).map((place) => [keyOfPlace(place), place]))
  if (all.size > 1) throw new Error(SELECT.twoPlaces([...all.values()].map(nameOfPlace)))
  return { from: [...all.values()][0], objects: wanted.map((item) => ({ iri: item.iri, name: item.name || item.label || '', type: found.get(item.iri).type })) }
}

class Cut {
  /** The selected rows: from the IRI to the object. They belong to one version of one dataset. */
  chosen = $state.raw(new Map())
  /** { dataset, from, objects }, or null if nothing is cut */
  mark = $state.raw(readStored(CUT))
  /** What Ctrl+X does on the present page, or null */
  action = null
  /** What the bar tells the user, for example after Ctrl+V without a target */
  isWaiting = $state(false)
  #version = ''

  /** @param version a text for the dataset and the version. A different one ends the selection. */
  use(version) {
    if (this.#version !== version && this.chosen.size) this.chosen = new Map()
    this.#version = version
  }
  set(object, isChosen) {
    const next = new Map(this.chosen)
    if (isChosen) next.set(object.iri, { iri: object.iri, name: object.name || object.label || '', type: object.type })
    else next.delete(object.iri)
    this.chosen = next
  }
  clear() { this.chosen = new Map() }
  async start(data, selection, wanted) {
    this.mark = { dataset: data.dataset, ...await findPlace(data, selection, wanted) }
    writeStored(CUT, this.mark)
    this.isWaiting = false
    this.clear()
  }
  cancel() {
    this.mark = null
    this.isWaiting = false
    writeStored(CUT, null)
  }
  isCut(iri, dataset) { return this.mark?.dataset === dataset && this.mark.objects.some((object) => object.iri === iri) }
}
export const cut = new Cut()

/** The keys for text have their usual effect in a field and with selected text. */
export function isTextAction(event, selected = globalThis.getSelection?.()) {
  return Boolean(event.target?.closest?.('input:not([type="checkbox"], [type="radio"]), textarea, select, [contenteditable]') || selected && !selected.isCollapsed && `${selected}`.trim())
}
/** Ctrl on a PC, and Cmd on a Mac */
export const isKey = (event, key) => (event.ctrlKey || event.metaKey) && !event.shiftKey && !event.altKey && event.key.toLowerCase() === key
