import { element } from './element.js'

export const ERRORS = {
  syntax: { title: 'The example has a syntax error' },
  rejected: { title: 'The book cannot run this query' },
  'time-limit': { title: 'The example needs too much time' },
  response: { title: 'The endpoint reports a problem' },
  internal: { title: 'The example cannot run' },
  connection: {
    title: 'The book cannot connect to the endpoint',
    causes: [
      'The server does not run, or the address is not correct.',
      'The server does not permit requests from this page. It must send CORS headers.',
      'The browser asked for permission to connect to a local address, and the answer was no.',
      'Safari does not permit a connection from this page to http://localhost. Use Chrome, Edge or Firefox.',
    ],
  },
}

/** Explain an error next to the example. */
// [impl->dsn~book-errors~1]
export function errorView({ type, message }) {
  const { title, causes } = ERRORS[type] ?? ERRORS.internal
  const view = element('div', { className: 'error', role: 'alert' }, element('strong', {}, title), element('pre', {}, message))
  if (causes) {
    view.append(element('p', {}, 'Possible causes:'), element('ul', {}, ...causes.map((cause) => element('li', {}, cause))))
  }
  return view
}
