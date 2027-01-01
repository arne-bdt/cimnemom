import { readFileSync } from 'node:fs'
import { randomUUID } from 'node:crypto'

/** Uses the program only through HTTP. The browser tests prepare their data with it. */

const RESOURCES = new URL('../../server/src/test/resources/', import.meta.url)
const SCHEMAS = ['schemas/61970-600-2_Equipment-AP-Voc-RDFS2020.rdf', 'schemas/61970-600-2_SteadyStateHypothesis-AP-Voc-RDFS2020.rdf']
const GRID = ['hammarvattnet/EQ.xml', 'hammarvattnet/SSH.xml']
export const FILES = [...SCHEMAS, ...GRID].map((name) => new URL(name, RESOURCES).pathname)
export const NOON = '2031-05-01T12:00:00Z'
const CIM = 'http://iec.ch/TC57/CIM100#'
const PERIOD = { from: '2031-05-01T12:00:00Z', until: '2031-05-01T13:00:00Z' }

export function person(address, name) {
  async function ask(method, path, body) {
    const isFile = Buffer.isBuffer(body)
    const answer = await fetch(address + path, { method, headers: { Cookie: `user=${name}`, 'Content-Type': isFile ? 'application/octet-stream' : 'application/json' }, body: isFile || !body ? body : JSON.stringify(body) })
    const text = await answer.text()
    if (!answer.ok) throw new Error(`${method} ${path}: ${answer.status} ${text}`)
    return text && JSON.parse(text)
  }

  return {
    ask,
    setProfiles: (...profiles) => ask('PUT', '/api/admin/profiles', profiles),
    requireChecks: (...checks) => ask('PUT', '/api/admin/checks', checks),

    /** The result is the address of a new study with the small grid. */
    async study(title, { from = PERIOD.from, until = PERIOD.until } = {}) {
      await this.setProfiles({ profile: 'EQ', applies: 'study' }, { profile: 'SSH', applies: 'hour' })
      const files = []
      for (const file of FILES) files.push((await ask('POST', `/api/files?name=${encodeURIComponent(file.split('/').pop())}`, readFileSync(file))).id)
      let job = await ask('POST', '/api/jobs', { kind: 'import', key: randomUUID(), input: { study: { title, from, until, zone: 'Europe/Stockholm' }, files, save: true, text: 'The data of Svedala' } })
      while (job.state === 'running') {
        await new Promise((resolve) => setTimeout(resolve, 50))
        job = await ask('GET', `/api/jobs/${job.id}`)
      }
      if (job.state !== 'done') throw new Error(JSON.stringify(job))
      return job.result.saved.grid
    },

    /** Set values of SSH and save them. Each change is [name of the object, name of the property, value]. */
    async change(study, text, ...changes) {
      const draft = await ask('POST', '/api/drafts', { grid: study })
      for (const [name, property, value] of changes) {
        const { objects } = await ask('GET', `/api/grids/${study}/objects?at=${NOON}&text=${encodeURIComponent(name)}`)
        const object = objects.find((found) => found.name === name).id
        await ask('POST', `/api/drafts/${draft.id}/edits`, { part: { authority: 'http://svedala.sd/CGMES', profile: 'SSH' }, ...PERIOD, object, property: CIM + property, values: [value] })
      }
      const { number } = await ask('GET', `/api/drafts/${draft.id}/preview`)
      return ask('POST', `/api/drafts/${draft.id}/save`, { text, preview: number })
    },
  }
}
