// @vitest-environment happy-dom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { endpointSetting } from '../../src/book/lib/endpoint-setting.js'
import { errorView } from '../../src/book/lib/error-view.js'
import { bookError, ExampleError } from '../../src/book/lib/example.js'
import { loadData } from '../../src/book/lib/sample-data.js'
import { TEXTS } from '../../src/book/lib/texts/index.js'

const runInWorker = vi.hoisted(() => vi.fn())
vi.mock('../../src/book/lib/runner.js', async (original) => ({ ...await original(), runInWorker }))
const { readableNumber } = await import('../../src/book/lib/component.js')

const ENDPOINT = 'http://localhost:3030/ds'
const DATA = ['grid', 'other'].map((name) => `${location.origin}/data/${name}.trig.txt`)
const urls = []
const text = (value) => ({ type: 'Literal', value })
const button = (example, name) => [...example.querySelectorAll('button')].find((b) => b.textContent === name)
const rows = (example) => [...example.querySelectorAll('tbody tr')].map((tr) => [...tr.children].map((td) => td.textContent))

async function show(src, attributes = {}) {
  const example = document.createElement('cim-example')
  for (const [name, value] of Object.entries({ src, ...attributes })) example.setAttribute(name, value)
  document.body.append(example)
  await vi.waitFor(() => expect(example.runButton.disabled).toBe(false))
  return example
}
async function run(example) {
  button(example, 'Run').click()
  await vi.waitFor(() => expect(button(example, 'Run').disabled).toBe(false))
}

beforeEach(() => {
  runInWorker.mockReset()
  urls.length = 0
  vi.stubGlobal('fetch', async (url) => {
    urls.push(url)
    return { ok: true, text: async () => (url.includes('/examples/') ? '# data: grid other\n# graphs: cgmes:model:EQ\nfirst text' : 'the data') }
  })
})
afterEach(() => { endpointSetting.clear(); document.body.replaceChildren() })

// [utest->dsn~book-component~3]
describe('example component', () => {
  it('runs the changed text, shows a table and resets the text', async () => {
    runInWorker.mockResolvedValue({ columns: ['a', 'b'], rows: [[text('<b>x</b>'), null]], more: true })
    const example = await show('q.rq')
    example.editor.value = 'changed'
    await run(example)
    expect(runInWorker).toHaveBeenCalledWith(expect.objectContaining({ kind: 'sparql', text: 'changed', data: DATA }))
    expect(rows(example)).toEqual([['<b>x</b>', '–']])
    expect(example.output.textContent).toContain('Only the first 1 rows are shown. There are more.')
    button(example, 'Reset').click()
    expect(example.editor.value).toBe('first text')
    expect(example.output.textContent).toBe('')
  })

  it('shows SHACL results, or that there are none', async () => {
    runInWorker.mockResolvedValueOnce({ columns: ['focus node'], rows: [[text('n')]], more: false })
    const example = await show('s.ttl')
    expect(example.graphs.value).toBe('cgmes:model:EQ')
    example.graphs.value += ' cgmes:model:SSH'
    await run(example)
    expect(runInWorker).toHaveBeenCalledWith(expect.objectContaining({ kind: 'shacl', data: DATA, graphs: ['cgmes:model:EQ', 'cgmes:model:SSH'] }))
    expect(example.output.textContent).toContain('1 result')
    runInWorker.mockResolvedValueOnce({ columns: ['focus node'], rows: [], more: false })
    await run(example)
    expect(example.output.textContent).toContain('No results')
  })
})

describe('a problem of an example', () => {
  it('is visible if the file does not load, and the example cannot start', async () => {
    vi.stubGlobal('fetch', async () => ({ ok: false, status: 404 }))
    const example = document.createElement('cim-example')
    example.setAttribute('src', 'absent.rq')
    document.body.append(example)
    await vi.waitFor(() => expect(example.output.textContent).toContain('404'))
    expect([button(example, 'Run').disabled, example.editor.disabled]).toEqual([true, true])
  })
  it('does not stop the next run', async () => {
    runInWorker.mockRejectedValueOnce(new ExampleError('syntax', 'line 1')).mockResolvedValueOnce({ columns: ['a'], rows: [[text('x')]], more: false })
    const example = await show('q.rq')
    await run(example)
    expect(example.output.textContent).toContain('line 1')
    await run(example)
    expect(rows(example)).toEqual([['x']])
  })
})

// [utest->dsn~book-local-data~2]
describe('local data', () => {
  it('loads only the example until the reader starts it', async () => {
    await show('q.rq')
    expect(urls).toEqual(['/examples/q.rq'])
  })
  it('loads the files of a run one time, and each file with its own blank nodes', async () => {
    const loaded = []
    const load = async (url) => { loaded.push(url); return `_:b <urn:p> "${url}" .` }
    const store = await loadData(['a', 'b'], load)
    expect(store.getSubjects()).toHaveLength(2)
    expect(await loadData(['a', 'b'], load)).toBe(store)
    expect(loaded).toEqual(['a', 'b'])
    await loadData(['a'], load)
    expect(loaded).toEqual(['a', 'b', 'a'])
  })
})

// [utest->dsn~book-numbers~1]
it.each([
  ['2.07553062E2', 'float', '207.553062'],
  ['0.30000000000000004', 'double', '0.3'],
  ['0.0E0', 'float', '0'],
  ['400.0', 'float', '400.0'],
  ['INF', 'float', 'INF'],
  ['3.333333333333333333', 'decimal', '3.333333333333333333'],
  ['2E3', 'string', '2E3'],
])('shows %s of the type %s as %s', (value, type, text) => {
  expect(readableNumber({ value, datatype: `http://www.w3.org/2001/XMLSchema#${type}` })).toBe(text)
})

// [utest->dsn~book-errors~1]
describe('error messages', () => {
  it.each(Object.keys(TEXTS.en.errors))('explains the error %s', (type) => {
    const view = errorView(new ExampleError(type, 'the cause'), TEXTS.en)
    expect(view.textContent).toContain(TEXTS.en.errors[type])
    expect(view.textContent).toContain('the cause')
  })
  it('gives the address and the possible causes of a connection error', () => {
    const { textContent } = errorView(new ExampleError('connection', `${ENDPOINT}: failed`), TEXTS.en)
    for (const part of [ENDPOINT, 'does not run', 'CORS', 'Safari']) expect(textContent).toContain(part)
  })
})

// [utest->dsn~book-texts~1]
describe('an example on a translated page', () => {
  const german = { lang: 'de', about: 'de/about-the-data.html' }
  const start = async (example) => { example.runButton.click(); await vi.waitFor(() => expect(example.runButton.disabled).toBe(false)) }
  it('has its texts, its link and its numbers in the language of the page', async () => {
    const example = await show('s.ttl', german)
    expect(example.source.textContent).toBe('Beispieldaten: grid, other')
    expect(example.source.querySelector('a').getAttribute('href')).toBe('/de/about-the-data.html')
    runInWorker.mockResolvedValueOnce({ columns: ['focus node', 'message'], rows: [[text('n'), text('A message of the data')]], more: false })
    await start(example)
    expect([...example.querySelectorAll('th')].map((th) => th.textContent)).toEqual(['Fokusknoten', 'Meldung'])
    expect(rows(example)).toEqual([['n', 'A message of the data']])
    expect(example.output.textContent).toContain('1 Befund')
    endpointSetting.set(ENDPOINT)
    runInWorker.mockResolvedValueOnce(120000)
    await start(example)
    expect(example.output.textContent).toContain('120.000 Triples')
    expect(example.output.textContent).toContain('30 Sekunden')
  })
  it('keeps the names of the variables in the result of a query', async () => {
    runInWorker.mockResolvedValueOnce({ columns: ['message'], rows: [], more: true }).mockResolvedValueOnce({ columns: ['message'], rows: [[text('x')]], more: false })
    const example = await show('q.rq', { lang: 'fr' })
    await start(example)
    expect(example.output.textContent).toContain('graphe par défaut')
    await start(example)
    expect(example.querySelector('th').textContent).toBe('message')
    expect(example.output.textContent).toContain('1 ligne')
  })
  it('translates the messages of the book, but not those of a library', async () => {
    const example = await show('q.rq', { lang: 'nl' })
    runInWorker.mockRejectedValueOnce(bookError('time-limit', 'exampleTime', { seconds: 5 })).mockRejectedValueOnce(new ExampleError('syntax', 'Parse error on line 1'))
    await start(example)
    expect(example.output.textContent).toContain('na 5 seconden')
    await start(example)
    expect(example.output.textContent).toBe('Het voorbeeld bevat een syntaxisfoutParse error on line 1')
    example.address.value = 'localhost/ds'
    example.form.dispatchEvent(new Event('submit', { cancelable: true }))
    expect(example.addressError.textContent).toContain('volledig adres')
  })
})

// [utest->dsn~book-endpoint-setting~1]
describe('endpoint setting', () => {
  it('applies to all examples and goes back to the sample data', async () => {
    const [first, second] = [await show('a.rq'), await show('b.rq')]
    expect(first.source.textContent).toBe('Sample data: grid, other')
    button(first, 'Use my endpoint').click()
    first.address.value = ENDPOINT
    first.form.dispatchEvent(new Event('submit', { cancelable: true }))
    expect([first.source.textContent, second.source.textContent]).toEqual([ENDPOINT, ENDPOINT])
    runInWorker.mockResolvedValue({ columns: [], rows: [], more: false })
    await run(second)
    expect(runInWorker).toHaveBeenLastCalledWith(expect.objectContaining({ endpoint: ENDPOINT }))
    button(second, 'Use sample data').click()
    expect(first.source.textContent).toBe('Sample data: grid, other')
    await run(first)
    expect(runInWorker).toHaveBeenLastCalledWith(expect.objectContaining({ endpoint: null }))
  })
  it.each(['http://me:secret@localhost/ds', 'http://me@localhost/ds', 'localhost/ds', 'file:///ds', ''])(
    'rejects the address "%s"', (address) => {
      expect(() => endpointSetting.set(address)).toThrow()
      expect(endpointSetting.get()).toBeNull()
    })
  it('does not show a result that comes from the previous source', async () => {
    let finish
    runInWorker.mockReturnValue(new Promise((resolve) => { finish = resolve }))
    const example = await show('a.rq')
    button(example, 'Run').click()
    endpointSetting.set(ENDPOINT)
    finish({ columns: ['a'], rows: [[text('old')]], more: false })
    await vi.waitFor(() => expect(button(example, 'Run').disabled).toBe(false))
    expect(example.output.textContent).toBe('')
  })
})

// [utest->dsn~book-endpoint-shacl~2]
describe('SHACL with endpoint data', () => {
  it('warns with the number of triples before it gets the data', async () => {
    endpointSetting.set(ENDPOINT)
    const example = await show('s.ttl')
    runInWorker.mockResolvedValueOnce(120000)
    await run(example)
    expect(runInWorker.mock.calls.map(([job]) => job.kind)).toEqual(['count'])
    expect(example.output.textContent).toContain('120,000 triples')
    expect(example.output.textContent).toContain('small data sets')
    button(example, 'Cancel').click()
    expect(runInWorker).toHaveBeenCalledTimes(1)
    runInWorker.mockResolvedValueOnce(3).mockResolvedValueOnce({ columns: ['focus node'], rows: [[text('n')]], more: false })
    await run(example)
    button(example, 'Get the data and validate').click()
    await vi.waitFor(() => expect(rows(example)).toEqual([['n']]))
    expect(runInWorker.mock.calls.at(-1)[0]).toMatchObject({ kind: 'shacl', endpoint: ENDPOINT, graphs: ['cgmes:model:EQ'] })
  })
})
