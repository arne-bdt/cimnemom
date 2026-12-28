/** The input of a page that the user did not save. The application asks before the user leaves this page with a link. */

// [impl->dsn~ui-unsaved~1]
let check = null
/**
 * Only one part of a page can have such input at one time.
 * @param hasInput tells if the page has input that is not saved
 * @returns the function that ends this
 */
export function guard(hasInput) {
  check = hasInput
  return () => { if (check === hasInput) check = null }
}
export const isUnsaved = () => Boolean(check?.())
