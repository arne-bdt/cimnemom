import { runSteps } from './files.js'

/** The steps of one action, for example one step for each selected file, with their results. */
export class Steps {
  /** The step that operates now, or an empty text */
  text = $state('')
  results = $state.raw([])
  /** The number of the actions. After each action, some lists must load again. */
  count = $state(0)
  #reload
  constructor(reload) { this.#reload = reload }

  /** @param steps pairs of a text and a function */
  run = async (steps) => {
    await runSteps(steps, (text, list) => { this.text = text; this.results = [...list] })
    this.count++
    this.#reload()
  }
}
