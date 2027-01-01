import { canRetry } from './api.js'

/** One action of the user at a time, with its message while it operates, and its problem. */
export class Task {
  text = $state('')
  problem = $state.raw(null)
  #reload
  #changed
  /** @param changed the message if a different window or user changed the data. The page then loads again. */
  constructor(reload, changed) {
    this.#reload = reload
    this.#changed = changed
  }
  async run(text, action) {
    this.text = text
    this.problem = null
    try {
      await action()
    } catch (error) {
      const isOld = error.code === 'precondition_failed'
      this.problem = isOld ? new Error(this.#changed) : error
      this.problem.action = text
      if (!isOld && canRetry(error)) this.problem.retry = () => this.run(text, action)
      if (isOld) this.#reload()
    }
    this.text = ''
  }
}
