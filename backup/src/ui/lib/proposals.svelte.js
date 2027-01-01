import { LEAST, WAIT } from './find.js'

// [impl->dsn~ui-proposals~1]
/** The state of a field that shows proposals while the user writes. */
export class Proposals {
  items = $state.raw([])
  /** The proposal that the arrow keys selected, or -1 */
  active = $state(-1)
  isOpen = $state(false)
  #find
  #timer
  #request

  /** @param find gets the text and a signal, and returns a list */
  constructor(find) { this.#find = find }

  enter(text) {
    this.#stop()
    if (text.trim().length < LEAST) return this.close()
    this.#request = new AbortController()
    const { signal } = this.#request
    this.#timer = setTimeout(async () => {
      // Without proposals, the user can still start the search.
      const items = await this.#find(text, signal).catch(() => [])
      if (signal.aborted) return
      this.items = items
      this.active = -1
      this.isOpen = items.length > 0
    }, WAIT)
  }
  #stop() {
    clearTimeout(this.#timer)
    this.#request?.abort()
  }
  close() {
    this.#stop()
    this.isOpen = false
    this.active = -1
  }
  /** The arrow keys move through the list, "Enter" selects, and "Escape" closes it. */
  key(event, select) {
    if (!this.isOpen) return
    const step = { ArrowDown: 1, ArrowUp: -1 }[event.key]
    if (step) this.active = (this.active + step + this.items.length + (this.active < 0 && step < 0 ? 1 : 0)) % this.items.length
    else if (event.key === 'Enter' && this.active >= 0) {
      select(this.items[this.active])
      this.close()
    } else if (event.key === 'Escape') this.close()
    else return
    event.preventDefault()
    event.stopPropagation()
  }
}
