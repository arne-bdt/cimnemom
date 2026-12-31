/** The present moment for the pages. */

const STEP = 10_000
let now = $state.raw(Date.now())
export const clock = { get now() { return now } }
/** The clock operates until the caller stops it. */
export function startClock() {
  now = Date.now()
  const timer = setInterval(() => { now = Date.now() }, STEP)
  return () => clearInterval(timer)
}
