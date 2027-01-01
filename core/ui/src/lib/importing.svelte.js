import { Failure, get, post, put, upload } from './api.js'
import { dayOf, timesIn } from './times.js'

/** The way of files into a study. Its result is an unsaved change. */

const HEADER = 65536
const WAIT = 300

/** The proposal for a new study: the day of the files. */
export async function proposedPeriod(files) {
  return dayOf((await Promise.all([...files].map((file) => file.slice(0, HEADER).text()))).flatMap(timesIn))
}

export class Importing {
  /** Null, "send", "read" or "applies". The last one is a question to the person. */
  state = $state(null)
  detail = $state('')
  /** The profiles of the question */
  profiles = $state.raw([])
  #input = null

  /**
   * @param target { grid } or { study }
   * @returns the result of the job, or null if the person must first answer a question
   */
  async start(files, target) {
    const ids = []
    try {
      for (const file of files) {
        Object.assign(this, { state: 'send', detail: file.name })
        ids.push((await upload(file)).id)
      }
      this.#input = { ...target, files: ids, save: false }
      return await this.#run()
    } catch (error) {
      this.state = null
      throw error
    }
  }

  async #run() {
    Object.assign(this, { state: 'read', detail: '' })
    let job = await post('/api/jobs', { kind: 'import', input: this.#input })
    while (job.state === 'running') {
      await new Promise((resolve) => setTimeout(resolve, WAIT))
      job = await get(`/api/jobs/${job.id}`)
    }
    if (job.error?.code === 'profile-not-decided') {
      Object.assign(this, { state: 'applies', profiles: job.error.values.profiles.split(' ') })
      return null
    }
    this.state = null
    if (job.state !== 'done') throw new Failure(job.error?.code ?? 'internal', job.error?.values)
    return job.result
  }

  /** Save how long a file of each profile applies, and continue. */
  async decide(answers) {
    const present = await get('/api/admin/profiles')
    await put('/api/admin/profiles', [...present, ...this.profiles.map((profile) => ({ profile, applies: answers[profile] }))])
    return this.#run()
  }

  cancel() {
    this.state = null
  }
}
