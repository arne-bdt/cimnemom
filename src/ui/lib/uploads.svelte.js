import { canRetry, change, sendFile } from './api.js'
import { pathOf } from './deliveries.js'
import { typeOf } from './files.js'

const isOpen = ({ state }) => state === 'WAITING' || state === 'SENDING'
/** The browser asks before it closes a window that sends files. */
const ask = (event) => event.preventDefault()

// [impl->dsn~ui-uploads~1]
/**
 * One import into an archive of deliveries. It stays while the user looks at other pages of the application.
 *   state   SENDING, STOPPED after a problem with a file, ENDING while the service makes the deliveries, NOT_ENDED after a problem there, or DONE
 *   files   each file with the members id, file, state (WAITING, SENDING, SENT or FAILED), part (from 0 to 1), results and error
 *   run     the identifier of the import in the service
 *   details the answer of the service at the end
 */
export class Upload {
  state = $state('SENDING')
  files = $state.raw([])
  run = $state('')
  details = $state.raw(null)
  error = $state.raw(null)
  #author
  #parallel
  #changed

  /**
   * @param archive  the name of the archive
   * @param files    the files of the user
   * @param author   the name of the user, for a service without a login
   * @param parallel the number of files at the same time
   * @param changed  the function that loads the lists again
   */
  constructor(archive, files, { author, parallel = 1, changed = () => {} }) {
    this.archive = archive
    this.files = files.map((file, id) => ({ id, file, state: 'WAITING', part: 0, results: [], error: null }))
    this.#author = author
    this.#parallel = parallel
    this.#changed = changed
  }

  get isBusy() { return this.state === 'SENDING' || this.state === 'ENDING' }
  get path() { return `${pathOf(this.archive)}/runs/${this.run}` }
  /** The results of all files. A ZIP archive contains many of them. */
  get results() { return this.files.flatMap(({ results }) => results) }
  /** If the reason is the file, a second try gives the same problem. */
  get canRepeat() { return this.error ? canRetry(this.error) : this.files.some(({ state, error }) => state === 'FAILED' && canRetry(error)) }
  /** Some files arrived. The user can end the import without the others. */
  get canEnd() { return this.state === 'STOPPED' && this.results.some(({ model }) => model) }
  #set(id, values) { this.files = this.files.map((file) => file.id === id ? { ...file, ...values } : file) }

  /** Send all files that the service does not have, and then end the import. */
  async send() {
    this.state = 'SENDING'
    this.error = null
    this.files = this.files.map((file) => file.state === 'FAILED' ? { ...file, state: 'WAITING', part: 0, error: null } : file)
    globalThis.addEventListener?.('beforeunload', ask)
    try {
      if (!this.run) {
        this.run = (await change(`${pathOf(this.archive)}/runs`, { author: this.#author })).id
        this.#changed()
      }
      const next = this.files.filter(isOpen).values()
      const sendNext = async () => { for (const item of next) await this.#sendOne(item) }
      await Promise.all(Array.from({ length: this.#parallel }, sendNext))
      this.state = 'STOPPED'
      if (this.files.some(({ state }) => state === 'FAILED')) this.#changed()
      else await this.end()
    } catch (error) {
      this.state = 'STOPPED'
      this.error = error
    } finally {
      globalThis.removeEventListener?.('beforeunload', ask)
    }
  }

  async #sendOne({ id, file }) {
    this.#set(id, { state: 'SENDING' })
    const type = typeOf(file.name)
    try {
      // The names of the files in a ZIP archive are in the archive.
      const name = type === 'application/zip' ? '' : `?name=${encodeURIComponent(file.name)}`
      this.#set(id, { results: await sendFile(`${this.path}/files${name}`, file, type, (part) => this.#set(id, { part })), state: 'SENT', part: 1 })
    } catch (error) {
      this.#set(id, { state: 'FAILED', error })
    }
  }

  /** The service makes the deliveries. It can do this only one time, thus a second request has no effect. */
  async end() {
    this.state = 'ENDING'
    this.error = null
    try {
      const count = this.results.filter(({ model }) => model).length
      this.details = await change(`${this.path}/end?files=${count}`)
      this.state = 'DONE'
    } catch (error) {
      this.state = 'NOT_ENDED'
      this.error = error
    }
    this.#changed()
  }
}

/** The uploads of this window, for all archives. */
class Uploads {
  list = $state.raw([])
  /** It changes after each start, stop and end of an import. The lists of the page then load again. */
  count = $state(0)
  of(archive) { return this.list.find((upload) => upload.archive === archive) ?? null }
  start(archive, files, options) {
    const upload = new Upload(archive, files, { ...options, changed: () => { this.count++ } })
    this.list = [upload, ...this.list.filter((other) => other.archive !== archive)]
    return upload.send()
  }
  close(archive) { this.list = this.list.filter((upload) => upload.archive !== archive) }
}
export const uploads = new Uploads()
