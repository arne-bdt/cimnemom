/** The input of a page that the user did not save. The application asks before the user leaves this page with a link. */

// [impl->dsn~ui-unsaved~2]
let check = null
let keeps = () => false
/**
 * Only one part of a page can have such input at one time.
 * @param hasInput tells if the page has input that is not saved
 * @param isKept   tells if the input stays at a different selection, for example on the next page of a table
 * @returns the function that ends this
 */
export function guard(hasInput, isKept = () => false) {
  check = hasInput
  keeps = isKept
  return () => { if (check === hasInput) check = null }
}
/** @param next the selection to which the user goes */
export const isUnsaved = (next) => Boolean(check?.()) && !(next && keeps(next))
