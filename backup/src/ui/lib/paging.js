import { counted } from './names.js'

// [impl->dsn~ui-paging~1]
/**
 * What the paging of a list shows.
 * @param page the number of the page, and the first one is 0
 * @param size the number of rows on a page
 * @param count the number of all rows
 * @param unit the name of one row, for example "object"
 * @returns null if all rows are on one page
 */
export function pagesOf(page, size, count, unit = 'row') {
  if (count <= size && !page) return null
  const last = Math.max(0, Math.ceil(count / size) - 1)
  const from = page * size + 1
  const text = from > count ? `This page is empty. The list has ${counted(count, unit)}.`
    : `${from.toLocaleString('en')} to ${Math.min(count, (page + 1) * size).toLocaleString('en')} of ${counted(count, unit)}`
  return { text, previous: page > 0 ? Math.min(page - 1, last) : null, next: page < last ? page + 1 : null }
}
