import { canRetry } from './api.js'
import { isSending, nextSaving, pause } from './saving.js'

const AGAIN = 5000

// [impl->dsn~ui-import-saving~1]
/**
 * The files that this window sends, and the state of each one. It stays while the user looks at other pages.
 * A file has the members id, base, branch, name, state, and possibly commit, problem and error.
 */
export class Imports {
  files = $state.raw([])
  /** It changes after the server has all files, and after the end of the saves. Some lists must then load again. */
  count = $state(0)
  /** The number of imports that the server lost. The data of the page is then not correct. */
  lost = $state(0)
  #number = 0
  /** The branches for which this object asks the server. */
  #followed = new Set()

  get isSending() { return this.files.some(isSending) }
  of(base, branch) { return this.files.filter((file) => file.base === base && file.branch === branch) }
  #set(id, change) { this.files = this.files.map((file) => file.id === id ? { ...file, ...change } : file) }

  /**
   * Send one file after the other. The next one starts when the data of the last one is readable, because it can need this data.
   * After a problem, the other files do not start.
   * @param list pairs of a name and a function that sends the file. Its result is { commit, isSaved }.
   */
  async run(base, branch, list) {
    const names = new Set(list.map(([name]) => name))
    const isHere = (file) => file.base === base && file.branch === branch
    // An open save and a lost file stay visible until the user sends the file again.
    const kept = this.files.filter((file) => file.state === 'READABLE' || file.state === 'FAILED' && !(isHere(file) && names.has(file.name)))
    const items = list.map(([name, send]) => ({ file: { id: ++this.#number, base, branch, name, state: 'WAITING' }, send }))
    this.files = [...kept, ...items.map(({ file }) => file)]
    const before = new Set(kept.filter(({ state }) => state === 'FAILED').map(({ id }) => id))
    // The save of an earlier file can fail while a later one is on its way.
    const mustStop = () => this.files.some((file) => isHere(file) && (file.state === 'ERROR' || file.state === 'FAILED' && !before.has(file.id)))
    for (const { file: { id }, send } of items) {
      if (mustStop()) { this.#set(id, { state: 'SKIPPED' }); continue }
      this.#set(id, { state: 'READING' })
      try {
        const { commit, isSaved } = await send()
        this.#set(id, commit ? { commit, state: isSaved ? 'SAVED' : 'READABLE' } : { state: 'UNCHANGED' })
        if (commit && !isSaved) this.#follow(base, branch)
      } catch (error) {
        this.#set(id, { state: 'ERROR', error })
      }
    }
    this.count++
  }

  /** Ask for the oldest open save of a branch. The server saves the commits of a branch in their sequence. */
  async #follow(base, branch) {
    const key = JSON.stringify([base, branch])
    if (this.#followed.has(key)) return
    this.#followed.add(key)
    const next = () => this.of(base, branch).find(({ state }) => state === 'READABLE')
    for (let file = next(); file; file = next()) {
      try {
        const { state, problem } = await nextSaving(base, file.commit.id)
        this.#set(file.id, { problem, ...state === 'SAVING' ? {} : { state } })
        if (state === 'FAILED') this.lost++
      } catch (error) {
        if (canRetry(error)) {
          this.#set(file.id, { problem: error.message })
          await pause(AGAIN)
        } else this.#set(file.id, { state: 'UNKNOWN', error })
      }
    }
    this.#followed.delete(key)
    this.count++
  }
}

/** One object for the window, because the sending continues on all pages. */
export const imports = new Imports()
