import { untrack } from 'svelte'

/** The input of a page that the user did not save. The application asks before the user leaves this page, and its bar shows a mark. */

// [impl->dsn~ui-unsaved~3]
let checks = $state.raw([])
/**
 * @param hasInput tells if a part of the page has input that is not saved
 * @param isKept   tells if the input stays at a different selection, for example on the next page of a table
 * @returns the function that ends this
 */
export function guard(hasInput, isKept = () => false) {
  const check = { hasInput, isKept }
  untrack(() => { checks = [...checks, check] })
  return () => { checks = checks.filter((other) => other !== check) }
}
/** @param next the selection to which the user goes */
export const isUnsaved = (next) => checks.some(({ hasInput, isKept }) => hasInput() && !(next && isKept(next)))
