import { element } from './element.js'
import { fill } from './texts/index.js'

/** A message in the language of the texts. A message of a library stays as it is. */
export const messageOf = ({ key, values, message }, texts) => (key ? fill(texts.messages[key], values) : message)

/** Explain an error next to the example. */
// [impl->dsn~book-errors~1]
export function errorView(error, texts) {
  const view = element('div', { className: 'error', role: 'alert' },
    element('strong', {}, texts.errors[error.type] ?? texts.errors.internal), element('pre', {}, messageOf(error, texts)))
  if (error.type === 'connection') {
    view.append(element('p', {}, texts.causesTitle), element('ul', {}, ...texts.connectionCauses.map((cause) => element('li', {}, cause))))
  }
  return view
}
