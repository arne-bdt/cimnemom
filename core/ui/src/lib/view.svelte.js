import { get, post } from './api.js'
import { changesAt, countOf, timeOf } from './changes.js'
import { PROPERTIES, layout, readGrid } from './grid.js'
import { session } from './session.svelte.js'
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
  /** The places and lines, and their positions. Null if the grid is too large for a drawing. */
  drawing = $state.raw(null)
  openSwitches = $state.raw(new Set())
  /** What the components tell about single objects: { object, sentence } */
  marks = $state.raw([])
  /** It increases when the data is new. */
  round = $state(0)
  grid = $derived(this.draft?.grid ?? this.study)
  steps = $derived(this.info ? steps(this.info) : [])
  changes = $derived(changesAt(this.preview, this.at))
  count = $derived(countOf(this.preview))
  #last = Promise.resolve()
  #round = 0

  /** One request after the other. After "await", the page thus always has data that is newer than its call. */
  #next(action) {
    const result = this.#last.then(action)
    this.#last = result.catch(() => {})
    return result
  }

  /** Read the study, together with your unsaved change if there is one. */
  open = (study) => this.#next(() => this.#open(study))
  reload = () => this.open(this.study)
  show = (at) => this.#next(async () => {
    Object.assign(this, { at, ...await this.#read(this.grid, at) })
    this.#ask()
  })

  async #open(study) {
    const draft = (await get('/api/drafts')).find(({ of }) => of === study) ?? null
    const grid = draft?.grid ?? study
    const [info, studies, preview] = await Promise.all([get(`/api/grids/${grid}`), get('/api/grids'), draft && get(`/api/drafts/${draft.id}/preview`)])
    // At the start, the page shows the time of the unsaved change.
    const wanted = study === this.study ? this.at : timeOf(preview)
    const at = stepAt(steps(info), wanted).from
    const data = await this.#read(grid, at)
    Object.assign(this, { study, draft, info, preview, isNew: !studies.some(({ ref }) => ref === study), at, ...data })
    this.#ask()
  }

  async #read(grid, at) {
    const path = `/api/grids/${grid}`
    const [types, substations] = await Promise.all([get(`${path}/types`, { at }), get(`${path}/objects`, { at, type: 'Substation' })])
    // The server limits the lists. A grid with more substations needs a different overview.
    const isSmall = substations.total > 0 && substations.total === substations.objects.length
    const values = isSmall ? await get(`${path}/values`, { at, property: PROPERTIES }) : {}
    const drawing = isSmall ? readGrid(substations.objects, values) : null
    const openSwitches = new Set(Object.entries(values['Switch.open'] ?? {}).filter(([, isOpen]) => isOpen === 'true').map(([object]) => object))
    return { types, openSwitches, drawing: drawing && { ...drawing, positions: layout(drawing) }, round: this.round + 1 }
  }

  /** Each component answers when it is ready. The page does not wait for it. */
  #ask() {
    const mine = ++this.#round
    const [grid, at] = [this.grid, this.at]
    const found = new Map()
    if (!session.components.some(({ part }) => part.marks)) this.marks = []
    for (const { name, part, texts } of session.components) {
      if (!part.marks) continue
      Promise.resolve().then(() => part.marks({ grid, at })).catch((error) => { console.error(name, error); return [] }).then((marks) => {
        if (mine !== this.#round) return
        found.set(name, marks.map(({ object, code }) => ({ object, sentence: texts.en[code] })))
        this.marks = [...found.values()].flat()
      })
    }
  }

  async #change(action, body) {
    const draft = this.draft ?? await post('/api/drafts', { grid: this.study })
    await post(`/api/drafts/${draft.id}/${action}`, body)
    return draft
  }

  /** @param part one part of the answer for an object, with its period */
  async edit(part, object, property, values) {
    await this.#change('edits', { part: part.part, from: part.from, until: part.until, object, property, values })
    await this.reload()
    return true
  }

  undo = (change) => this.#change('undo', { change })

  async decide(conflict, mine) {
    await post(`/api/drafts/${this.draft.id}/decisions`, { preview: this.preview.number, conflict, mine })
    await this.reload()
  }
}
