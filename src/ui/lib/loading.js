/** The number of parts of the page that load data at this time. */
let count = 0
export const isLoading = () => count > 0
/** The result is a function for the end. More than one call has no effect. */
export function startLoading() {
  let isOpen = true
  count++
  return () => { if (isOpen) count--; isOpen = false }
}
