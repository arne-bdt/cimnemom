import { parseExample } from './example.js'
import { runInWorker } from './runner.js'

const TITLES = {
  syntax: 'The query has a syntax error',
  rejected: 'The book cannot run this query',
  'time-limit': 'The query needs too much time',
  internal: 'The example cannot run',
}
const NAMESPACES = {
  'http://iec.ch/TC57/CIM100#': 'cim:',
  'http://example.org/grid#': 'ex:',
  'http://www.w3.org/1999/02/22-rdf-syntax-ns#': 'rdf:',
}

function element(name, properties = {}, ...children) {
  const node = Object.assign(document.createElement(name), properties)
  node.append(...children)
  return node
}

function shorten(iri) {
  const namespace = Object.keys(NAMESPACES).find((start) => iri.startsWith(start))
  return namespace ? NAMESPACES[namespace] + iri.slice(namespace.length) : iri
}

function cell(term) {
  if (!term) return element('td', { className: 'empty', title: 'No value' }, '–')
  const text = term.type === 'NamedNode' ? shorten(term.value) : term.value
  return element('td', { title: term.datatype ?? term.value }, text)
}

async function load(url) {
  const response = await fetch(url)
  if (!response.ok) throw new Error(`${url}: ${response.status}`)
  return response.text()
}

/** `<cim-example src="breakers.rq">`: an example that the reader can change and run. */
export class CimExample extends HTMLElement {
  async connectedCallback() {
    if (this.editor) return
    const src = this.getAttribute('src')
    const base = import.meta.env.BASE_URL
    this.editor = element('textarea', { spellcheck: false, ariaLabel: `Example ${src}` })
    this.runButton = element('button', { type: 'button', className: 'run', disabled: true, onclick: () => this.run() }, 'Run')
    this.resetButton = element('button', { type: 'button', disabled: true, onclick: () => this.reset() }, 'Reset')
    this.output = element('div', { className: 'output' })
    this.output.setAttribute('aria-live', 'polite')
    this.append(this.editor,
      element('div', { className: 'bar' }, this.runButton, this.resetButton,
        element('span', { className: 'source' }, 'Sample data')),
      this.output)
    try {
      const example = parseExample(await load(`${base}examples/${src}`))
      this.data = await load(`${base}data/${example.data}`)
      this.initialText = example.text
      this.reset()
      this.runButton.disabled = this.resetButton.disabled = false
    } catch (error) {
      this.showError(error)
    }
  }

  reset() {
    this.editor.value = this.initialText
    this.editor.rows = this.initialText.split('\n').length + 1
    this.output.replaceChildren()
  }

  async run() {
    this.runButton.disabled = this.resetButton.disabled = true
    this.output.replaceChildren(element('p', {}, 'Running …'))
    try {
      this.showResult(await runInWorker({ text: this.editor.value, data: this.data }))
    } catch (error) {
      this.showError(error)
    } finally {
      this.runButton.disabled = this.resetButton.disabled = false
    }
  }

  showResult({ columns, rows, more }) {
    const table = element('table', {},
      element('thead', {}, element('tr', {}, ...columns.map((name) => element('th', { scope: 'col' }, name)))),
      element('tbody', {}, ...rows.map((row) => element('tr', {}, ...row.map(cell)))))
    const count = more
      ? `Only the first ${rows.length} rows are shown. There are more.`
      : `${rows.length} ${rows.length === 1 ? 'row' : 'rows'}`
    this.output.replaceChildren(table, element('p', { className: 'count' }, count))
  }

  showError(error) {
    this.output.replaceChildren(element('div', { className: 'error', role: 'alert' },
      element('strong', {}, TITLES[error.type] ?? TITLES.internal), element('pre', {}, error.message)))
  }
}

if (!customElements.get('cim-example')) customElements.define('cim-example', CimExample)
