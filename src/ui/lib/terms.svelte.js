import { getContext, setContext } from 'svelte'
import { SvelteMap } from 'svelte/reactivity'
import { query } from './api.js'
import { readTerms, termsQuery } from './objects.js'

/**
 * What the schemas tell about classes, properties and values of enumerations, and the card that shows it.
 * All parts of the page use this object. It asks for all names of a page in one request.
 */
// The tag of the design item is in names.js, because the documentation tools do not know this file type.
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
  #request = null
  #timer = 0
  /** The place below the pointer whose card opens soon */
  #next = null

  /** Use the schemas of a version. A name keeps its description if the version stays the same. */
  use(data, parameters) {
    this.data = data
    const key = `${data.base}?${parameters}`
    if (key === this.#key) return
    this.#key = key
    this.#place = [data.base, parameters]
    this.#found.clear()
    this.#wanted.clear()
    this.card = null
  }
  /** The schemas changed. */
  forget() { this.#found.clear() }

  /** The facts about a name. They are null until the service answers, and then the page shows them. */
  get(iri) {
    if (!iri) return null
    const known = this.#found.get(iri)
    if (known === undefined) this.load([iri])
    return known ?? null
  }

  /** Get the facts about many names, for example for a file. */
  async load(iris) {
    for (const iri of iris) if (!this.#found.has(iri)) this.#wanted.add(iri)
    if (!this.#wanted.size) return this.#request
    // All parts of the page that become visible now share one request.
    this.#request ??= Promise.resolve().then(() => this.#read()).finally(() => { this.#request = null })
    await this.#request
    if (iris.some((iri) => this.#wanted.has(iri))) await this.load(iris)
    return undefined
  }
  async #read() {
    const [key, place] = [this.#key, this.#place]
    const names = [...this.#wanted]
    this.#wanted.clear()
    if (!place) return
    for (let start = 0; start < names.length; start += BLOCK) {
      const block = names.slice(start, start + BLOCK)
      // The page is also usable without the descriptions.
      const found = await query(place[0], place[1], termsQuery(block)).then(readTerms, () => new Map())
      if (key !== this.#key) return
      for (const iri of block) this.#found.set(iri, found.get(iri) ?? null)
    }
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
