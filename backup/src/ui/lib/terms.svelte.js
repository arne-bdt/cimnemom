import { getContext, setContext } from 'svelte'
import { SvelteMap } from 'svelte/reactivity'
import { query } from './api.js'
import { readTerms, termsQuery } from './objects.js'

/**
 * What the schemas tell about classes, properties and values of enumerations, and the card that shows it.
 * All parts of the page use this object. It asks for all names of a page in one request.
 */
// The tag of the design item is in names.js, because the documentation tools do not know this file type.
/** A file without the units would look complete. */
export const NO_UNITS = 'The units did not load.'
const HOVER = 350
const LEAVE = 250
const BLOCK = 200

export class Terms {
  /** "readable" or "cim". The user selects this in the settings. */
  mode = $state('readable')
  /** The open card: { anchor, iri } for a name of a schema, or { anchor, object, selection } for the preview of an object. */
  card = $state.raw(null)
  /** The data of the page, for the preview of objects. */
  data = null
  #found = new SvelteMap()
  #key = ''
  #place = null
  #wanted = new Set()
  /** The names without an answer after a problem */
  #failed = new Set()
  #request = null
  #timer = 0
  /** The place below the pointer whose card opens soon */
  #next = null

  /** Use the schemas of a version. A name keeps its description if the version stays the same. */
  use(data, parameters) {
    this.data = data
    this.#failed.clear()
    const key = `${data.base}?${parameters}`
    if (key === this.#key) return
    this.#key = key
    this.#place = [data.base, parameters]
    this.#found.clear()
    this.#wanted.clear()
    this.card = null
  }
  /** The schemas changed. */
  forget() { this.#found.clear(); this.#failed.clear() }

  /** The facts about a name. They are null until the service answers, and then the page shows them. */
  get(iri) {
    if (!iri) return null
    const known = this.#found.get(iri)
    // After a problem, a visible name does not ask again and again.
    if (known === undefined && !this.#failed.has(iri)) this.load([iri])
    return known ?? null
  }

  // [impl->dsn~ui-problems~2]
  /**
   * Get the facts about many names, for example for a file. After a problem, it asks again.
   * @returns false if the service did not answer
   */
  async load(iris) {
    for (const iri of iris) if (!this.#found.has(iri)) this.#wanted.add(iri)
    if (!this.#wanted.size) await this.#request
    if (!this.#wanted.size) return this.#hasAll(iris)
    // All parts of the page that become visible now share one request.
    this.#request ??= Promise.resolve().then(() => this.#read()).finally(() => { this.#request = null })
    await this.#request
    if (iris.some((iri) => this.#wanted.has(iri))) return this.load(iris)
    return this.#hasAll(iris)
  }
  #hasAll(iris) { return iris.every((iri) => !this.#failed.has(iri)) }
  async #read() {
    const [key, place] = [this.#key, this.#place]
    const names = [...this.#wanted]
    this.#wanted.clear()
    if (!place) return
    const failed = []
    for (let start = 0; start < names.length; start += BLOCK) {
      const block = names.slice(start, start + BLOCK)
      // The page is also usable without the descriptions.
      const found = await query(place[0], place[1], termsQuery(block)).then(readTerms, () => null)
      if (key !== this.#key) return
      if (!found) {
        failed.push(...block)
        continue
      }
      // The service answers again.
      this.#failed.clear()
      for (const iri of block) this.#found.set(iri, found.get(iri) ?? null)
    }
    for (const iri of failed) this.#failed.add(iri)
  }

  // [impl->dsn~ui-preview~1]
  // The card opens after a short time below the pointer, or immediately if the user selects the name.
  /** Call this for each movement of the pointer. If only the page moves below the pointer, a card must not cover the content. */
  hover(anchor, content) {
    if (this.card?.isPinned || this.#next === anchor) return
    this.stay()
    if (this.card?.anchor === anchor) return
    this.#next = anchor
    this.#timer = setTimeout(() => { this.#next = null; this.card = { anchor, ...content, isPinned: false } }, HOVER)
  }
  toggle(anchor, content) {
    this.stay()
    this.card = this.card?.isPinned && this.card.anchor === anchor ? null : { anchor, ...content, isPinned: true }
  }
  stay() { clearTimeout(this.#timer); this.#next = null }
  leave() {
    this.stay()
    if (this.card && !this.card.isPinned) this.#timer = setTimeout(() => { this.card = null }, LEAVE)
  }
  close() { this.stay(); this.card = null }
}

const KEY = 'terms'
export const makeTerms = () => setContext(KEY, new Terms())
/** @returns {Terms} */
export const useTerms = () => getContext(KEY)
