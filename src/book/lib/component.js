import { endpointSetting } from './endpoint-setting.js'
import { errorView } from './error-view.js'
import { dataFile, isShacl, parseExample, words } from './example.js'
import { element } from './element.js'
import { highlighted } from './highlight.js'
import { runInWorker } from './runner.js'

const NAMESPACES = {
  'urn:uuid:': 'uuid:',
  'http://iec.ch/TC57/CIM100#': 'cim:',
  'http://iec.ch/TC57/CIM100-European#': 'eu:',
  'http://iec.ch/TC57/61970-552/ModelDescription/1#': 'md:',
  'http://example.org/grid#': 'ex:',
  'http://iec.ch/TC57/1999/rdf-schema-extensions-19990926#': 'cims:',
  'http://purl.org/dc/terms/': 'dcterms:',
  'http://www.w3.org/2001/XMLSchema#': 'xsd:',
  'http://www.w3.org/ns/dcat#': 'dcat:',
  'https://cim4.eu/ns/nc#': 'nc:',
  'http://www.w3.org/1999/02/22-rdf-syntax-ns#': 'rdf:',
  'http://www.w3.org/2000/01/rdf-schema#': 'rdfs:',
  'http://www.w3.org/ns/shacl#': 'sh:',
}

function shorten(iri) {
  const namespace = Object.keys(NAMESPACES).find((start) => iri.startsWith(start))
  return namespace ? NAMESPACES[namespace] + iri.slice(namespace.length) : iri
}

const FLOATS = new Set(['float', 'double'].map((name) => `http://www.w3.org/2001/XMLSchema#${name}`))
/** The engine writes a calculated float as 2.07E2 or 0.30000000000000004. A reader wants 207 and 0.3. */
// [impl->dsn~book-numbers~1]
export function readableNumber({ value, datatype }) {
  if (!FLOATS.has(datatype) || !Number.isFinite(Number(value)) || !(/e/i.test(value) || value.replace(/\D/g, '').length > 12)) return value
  return String(Number(Number(value).toPrecision(12)))
}

function cell(term) {
  if (!term) return element('td', { className: 'empty', title: 'No value' }, '–')
  const text = term.type === 'NamedNode' ? shorten(term.value) : readableNumber(term)
  const title = text === term.value ? term.datatype : `${term.value} (${term.datatype})`
  return element('td', { title: term.datatype ? title : term.value }, text)
}

/** The book is static. All files come from its own address. */
// [impl->dsn~book-local-data~2]
const address = (path) => import.meta.env.BASE_URL + path

async function load(path) {
  const url = address(path)
  const response = await fetch(url)
  if (!response.ok) throw new Error(`${url}: ${response.status}`)
  return response.text()
}

/** `<cim-example src="breakers.rq">`: an example that the reader can change and run. */
// [impl->dsn~book-component~3]
export class CimExample extends HTMLElement {
  async connectedCallback() {
    this.stopListening = endpointSetting.onChange(() => this.showSource())
    if (this.editor) return this.showSource()
    this.build()
    this.showSource()
    try {
      const example = parseExample(await load(`examples/${this.getAttribute('src')}`))
      this.data = example.data
      this.initialText = example.text
      this.initialGraphs = example.graphs.join(' ')
      this.showSource()
      this.reset()
      this.editor.disabled = false
      this.busy = false
    } catch (error) {
      this.output.replaceChildren(errorView(error))
    }
  }

  disconnectedCallback() {
    this.stopListening()
  }

  build() {
    const src = this.getAttribute('src')
    const button = (text, onclick, className = '') => element('button', { type: 'button', className, onclick }, text)
    this.shacl = isShacl(src)
    this.editor = element('textarea', { spellcheck: false, ariaLabel: `Example ${src}`, disabled: true })
    this.colors = highlighted(this.editor)
    this.runButton = button('Run', () => this.run(), 'run')
    this.resetButton = button('Reset', () => this.reset())
    this.graphs = element('input', { type: 'text', spellcheck: false, ariaLabel: 'Graphs to validate' })
    this.graphsRow = element('label', { className: 'graphs', hidden: !this.shacl }, 'Graphs to validate', this.graphs)
    this.source = element('span', { className: 'source' })
    this.changeSource = button('Use my endpoint', () => { this.form.hidden = !this.form.hidden })
    this.sampleSource = button('Use sample data', () => endpointSetting.clear())
    this.address = element('input', { type: 'url', placeholder: 'http://localhost:3030/ds/sparql', ariaLabel: 'Address of the SPARQL endpoint' })
    this.addressError = element('p', { className: 'error' })
    this.form = element('form', { hidden: true, noValidate: true, onsubmit: (event) => this.useAddress(event) },
      element('p', {}, 'All examples then send their queries to this address, and only to this address. '
        + 'The server must permit requests from this page (CORS). Do not enter passwords or tokens.'),
      this.address, element('button', { type: 'submit' }, 'Use'), this.addressError)
    this.output = element('div', { className: 'output' })
    this.output.setAttribute('aria-live', 'polite')
    this.append(this.colors.field, this.graphsRow, element('div', { className: 'bar' }, this.runButton, this.resetButton,
      this.source, this.changeSource, this.sampleSource), this.form, this.output)
    this.busy = true
  }

  set busy(value) {
    this.runButton.disabled = this.resetButton.disabled = value
  }

  useAddress(event) {
    event.preventDefault()
    try {
      endpointSetting.set(this.address.value)
      this.addressError.textContent = ''
      this.form.hidden = true
    } catch (error) {
      this.addressError.textContent = error.message
    }
  }

  showSource() {
    const endpoint = endpointSetting.get()
    const sample = element('a', { href: address('about-the-data.html') }, `Sample data: ${(this.data ?? []).join(', ')}`)
    this.source.replaceChildren(endpoint ?? sample)
    this.source.classList.toggle('endpoint', Boolean(endpoint))
    this.changeSource.hidden = Boolean(endpoint)
    this.sampleSource.hidden = !endpoint
    // An old result can come from a different source.
    this.output.replaceChildren()
  }

  reset() {
    this.editor.value = this.initialText
    this.colors.show()
    this.graphs.value = this.initialGraphs
    this.editor.rows = this.initialText.split('\n').length + 1
    this.output.replaceChildren()
  }

  async run() {
    const endpoint = endpointSetting.get()
    const job = { kind: this.shacl ? 'shacl' : 'sparql', text: this.editor.value, graphs: words(this.graphs.value), endpoint }
    if (!endpoint) return this.start({ ...job, data: this.data.map((name) => new URL(address(dataFile(name)), location.href).href) })
    if (!this.shacl) return this.start(job)
    return this.start({ ...job, kind: 'count' }, (count) => this.showWarning(count, job))
  }

  async start(job, show = (result) => this.showResult(result)) {
    this.busy = true
    this.output.replaceChildren(element('p', {}, job.endpoint ? 'Running …' : 'Running … The first run also loads the sample data.'))
    const isCurrent = () => (job.endpoint ?? null) === endpointSetting.get()
    try {
      const result = await runInWorker(job)
      if (isCurrent()) show(result)
    } catch (error) {
      if (isCurrent()) this.output.replaceChildren(errorView(error))
    } finally {
      this.busy = false
    }
  }

  /** SHACL needs all data in the browser. The reader decides if this is a good idea. */
  // [impl->dsn~book-endpoint-shacl~2]
  showWarning(count, job) {
    this.output.replaceChildren(element('div', { className: 'warning', role: 'alert' },
      element('strong', {}, `The selected graphs have ${count.toLocaleString('en')} triples`),
      element('p', {}, 'The browser must get all of them to validate them. Use only small data sets here. '
        + 'A large data set can stop this page. The book stops the validation after 30 seconds.'),
      element('button', { type: 'button', onclick: () => this.start(job) }, 'Get the data and validate'),
      element('button', { type: 'button', onclick: () => this.output.replaceChildren() }, 'Cancel')))
  }

  showResult({ columns, rows, more }) {
    if (this.shacl && rows.length === 0) {
      return this.output.replaceChildren(element('p', { className: 'conforms' }, 'No results. The data conforms to the shapes, or no shape found something to check.'))
    }
    const table = element('table', {},
      element('thead', {}, element('tr', {}, ...columns.map((name) => element('th', { scope: 'col' }, name)))),
      element('tbody', {}, ...rows.map((row) => element('tr', {}, ...row.map(cell)))))
    if (!this.shacl && rows.length === 0 && !/\b(GRAPH|FROM)\b/i.test(this.editor.value)) {
      return this.output.replaceChildren(element('p', { className: 'count' },
        '0 rows. The query names no graph, and the default graph is empty. Use GRAPH or FROM.'))
    }
    const [one, many] = this.shacl ? ['result', 'results'] : ['row', 'rows']
    const count = more
      ? `Only the first ${rows.length} ${many} are shown. There are more.`
      : `${rows.length} ${rows.length === 1 ? one : many}`
    this.output.replaceChildren(table, element('p', { className: 'count' }, count))
  }
}

if (!customElements.get('cim-example')) customElements.define('cim-example', CimExample)
