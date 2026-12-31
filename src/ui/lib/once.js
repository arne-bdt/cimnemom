// [impl->dsn~ui-problems~2]
/** Load some data one time for all parts of a page. After a failure, the next part that needs it asks again. */
export function once(load) {
  let answer
  return () => answer ??= load().catch((error) => { answer = undefined; throw error })
}
