import { get, post } from './api.js'
import { changesAt, countOf, findingsOf, marksAt, timeOf } from './changes.js'
import { stepAt, steps } from './times.js'

/** One grid at one time, as both pages show it. It is the saved study, or your unsaved change of it. */
export class GridView {
  /** The address of the study. It does not exist before the first save. */
  study = $state.raw(null)
  /** Your unsaved change, or null */
  draft = $state.raw(null)
  preview = $state.raw(null)
  /** Nobody saved this study until now. */
  isNew = $state(false)
  info = $state.raw(null)
  at = $state(null)
  types = $state.raw([])
  /** It increases when the data is new. */
  round = $state(0)
  grid = $derived(this.draft?.grid ?? this.study)
  steps = $derived(this.info ? steps(this.info) : [])
  changes = $derived(changesAt(this.preview, this.at))
  count = $derived(countOf(this.preview))
  findings = $derived(findingsOf(this.preview))
  marks = $derived(marksAt(this.preview, this.at))
  #last = Promise.resolve()

  /** One request after the other. After "await", the page thus always has data that is newer than its call. */
  #next(action) {
    const result = this.#last.then(action)
    this.#last = result.catch(() => {})
    return result
  }

  /** Read the study, together with your unsaved change if there is one. */
  open = (study) => this.#next(() => this.#open(study))
  reload = () => this.open(this.study)
  /** Show the step with this time. */
  show = (time) => this.#next(async () => {
    const at = stepAt(this.steps, time).from
    Object.assign(this, { at, types: await this.#types(this.grid, at), round: this.round + 1 })
  })

  async #open(study) {
    const draft = (await get('/api/drafts')).find(({ of }) => of === study) ?? null
    const grid = draft?.grid ?? study
    const [info, studies, preview] = await Promise.all([get(`/api/grids/${grid}`), get('/api/grids'), draft && get(`/api/drafts/${draft.id}/preview`)])
    // At the start, the page shows the time of the unsaved change.
    const wanted = study === this.study ? this.at : timeOf(preview)
    const at = stepAt(steps(info), wanted).from
    const types = await this.#types(grid, at)
    Object.assign(this, { study, draft, info, preview, isNew: !studies.some(({ ref }) => ref === study), at, types, round: this.round + 1 })
  }

  #types = (grid, at) => get(`/api/grids/${grid}/types`, { at })

  async #change(action, body) {
    const draft = this.draft ?? await post('/api/drafts', { grid: this.study })
    await post(`/api/drafts/${draft.id}/${action}`, body)
    return draft
  }

  /**
   * @param part one part of the answer for an object, with its period
   * @param old  the values that the person saw. If they are different now, the preview contains a conflict
   */
  async edit(part, object, property, values, old) {
    await this.#change('edits', { part: part.part, from: part.from, until: part.until, object, property, values, old })
    await this.reload()
    return true
  }

  undo = (change) => this.#change('undo', { change })

  async decide(conflict, mine) {
    await post(`/api/drafts/${this.draft.id}/decisions`, { preview: this.preview.number, conflict, mine })
    await this.reload()
  }
}
