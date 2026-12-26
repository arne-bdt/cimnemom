/** Tasks that take some time. */

/** Do the tasks with a limit for the number of tasks at the same time. Each result is a value or an error. */
export async function inParallel(tasks, report = () => {}, limit = 3) {
  const results = new Array(tasks.length)
  let next = 0
  let ready = 0
  await Promise.all(Array.from({ length: Math.min(limit, tasks.length) }, async () => {
    while (next < tasks.length) {
      const index = next++
      try {
        results[index] = { value: await tasks[index]() }
      } catch (error) {
        if (error.name === 'AbortError') throw error
        results[index] = { error }
      }
      report(++ready)
    }
  }))
  return results
}
