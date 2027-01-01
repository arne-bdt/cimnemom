// @vitest-environment happy-dom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushSync } from 'svelte'
import App from '../../../src/ui/App.svelte'
import { guard } from '../../../src/ui/lib/unsaved.svelte.js'
import { enterStep, forgetWay, keep, leaveStep, pushStep, replaceStep, startWay, wayBack } from '../../../src/ui/lib/way.svelte.js'
import { close, gate, json, open, press, rows, serve } from './page.svelte.js'

const session = { login: false, user: null, rights: ['READ', 'EDIT', 'CONFIGURE'], roles: [], grants: [], protectedBranches: [], internalProfiles: [], content: 'STUDY' }
const service = (settings = []) => serve((line) => (
  /GET \/session/.test(line) ? json(session) : /GET \/datasets/.test(line) ? json(['grid']) : /GET \/settings/.test(line) ? json(settings) : /GET \/limits/.test(line) ? json({})
    : /version\/refs/.test(line) ? json([{ type: 'branch', name: 'main' }, { type: 'branch', name: 'work' }]) : /\/models\?/.test(line) ? json([], { headers: { ETag: '"c1"' } })
      : /\/sparql/.test(line) ? rows([]) : undefined))
beforeEach(() => { localStorage.clear(); sessionStorage.clear(); vi.stubGlobal('EventSource', class { addEventListener() {} close() {} }) })
afterEach(() => { close(); vi.unstubAllGlobals() })
/** The browser shows an earlier entry of its history. */
function goBack({ state, address }) {
  history.replaceState(state, '', address)
  window.dispatchEvent(new PopStateEvent('popstate', { state }))
  flushSync()
}
const here = () => ({ state: history.state, address: location.search })
const runs = '?dataset=grid&view=runs'
const field = (label) => [...document.querySelectorAll('label')].find((item) => item.textContent.startsWith(label))?.querySelector('select, input')
const select = (label, value) => { const list = field(label); list.value = value; list.dispatchEvent(new Event('change', { bubbles: true })) }
const link = (text) => [...document.querySelectorAll('a')].find((item) => item.textContent.trim() === text)

// [utest->dsn~ui-way-back~2]
describe('the way back', () => {
  it('shows a choice again that is not in the address', async () => {
    const requests = service()
    open(App, runs)
    await vi.waitFor(() => expect(field('Status')).toBeTruthy())
    select('Status', 'FAILED')
    await vi.waitFor(() => expect(keep('status', '').value).toBe('FAILED'))
    const list = here()
    link('History').click()
    await vi.waitFor(() => expect(location.search).toContain('view=history'))
    // The menu opens the page from its start.
    link('Workflows').click()
    flushSync()
    requests.length = 0
    goBack(list)
    await vi.waitFor(() => expect(requests.map(({ line }) => line).filter((line) => line.includes('status=FAILED'))).toHaveLength(1))
  })
  it('keeps the step if the user stays on a page with unsaved input', async () => {
    service()
    open(App, runs)
    await vi.waitFor(() => expect(field('Status')).toBeTruthy())
    const list = here()
    link('History').click()
    await vi.waitFor(() => expect(location.search).toContain('view=history'))
    const present = location.search
    const end = guard(() => true)
    try {
      goBack(list)
      await vi.waitFor(() => expect(document.querySelector('[role=dialog]')).toBeTruthy())
      expect(location.search).toBe(present)
      const { step } = history.state
      expect(step).not.toBe(list.state.step)
      await press('Stay')
      expect(location.search).toBe(present)
      // The present step is the one of the browser. Thus the next reload and the next way back find it.
      expect(history.state.step).toBe(step)
      const kept = keep('text', '')
      kept.value = 'mine'
      goBack(list)
      await vi.waitFor(() => expect(document.querySelector('[role=dialog]')).toBeTruthy())
      await press('Stay')
      expect([location.search, kept.value]).toEqual([present, 'mine'])
    } finally { end() }
  })
  it('uses the choices of the list for a link in the page, but not for the menu', async () => {
    service()
    open(App, runs)
    await vi.waitFor(() => expect(field('Status')).toBeTruthy())
    const status = keep('status', '')
    select('Status', 'FAILED')
    await vi.waitFor(() => expect(status.value).toBe('FAILED'))
    for (const [where, expected] of [['main', 'FAILED'], ['nav#menu', '']]) {
      link('History').click()
      await vi.waitFor(() => expect(location.search).toContain('view=history'))
      document.querySelector(where).insertAdjacentHTML('beforeend', `<a id="to-list" href="${runs}">List</a>`)
      document.querySelector('#to-list').click()
      flushSync()
      await vi.waitFor(() => expect(location.search).toContain('view=runs'))
      document.querySelector('#to-list').remove()
      expect([where, status.value]).toEqual([where, expected])
    }
  })
})

// [utest->dsn~ui-way-back~2]
describe('the steps', () => {
  const list = '?view=objects&type=urn%3Aline&sort=-name&page=2'
  const start = (address) => { history.replaceState(null, '', address); return startWay(() => false) }
  afterEach(() => { forgetWay(); document.body.replaceChildren() })
  const page = (html) => { document.body.innerHTML = `<main>${html}</main>` }

  it('give a link to the list the sequence, the page and the filter of this list', () => {
    const end = start(list)
    pushStep('?view=object&object=urn%3A1')
    expect(new URLSearchParams(wayBack('?view=objects&type=urn%3Aline&mas=north').address).toString()).toBe('view=objects&type=urn%3Aline&page=2&sort=-name&mas=north')
    // A chain of objects still leads to the list.
    pushStep('?view=object&object=urn%3A2')
    expect(wayBack('?view=objects&type=urn%3Aline').address).toContain('sort=-name')
    expect(wayBack('?view=objects&type=urn%3Abreaker')).toBeNull()
    // The link decides if it has its own sequence.
    expect(wayBack('?view=objects&type=urn%3Aline&sort=name')).toBeNull()
    end()
  })
  it('lead to the same list in a different version, because the first change makes a new one', () => {
    const end = start(list)
    pushStep('?view=object&object=urn%3A1')
    pushStep('?view=edit&object=urn%3A1&at=branch%3Dtemporary-1&into=main')
    pushStep('?view=object&object=urn%3A1&at=branch%3Dtemporary-1&into=main')
    const found = new URLSearchParams(wayBack('?view=objects&type=urn%3Aline&at=branch%3Dtemporary-1&into=main').address)
    expect(Object.fromEntries(found)).toEqual({ view: 'objects', type: 'urn:line', page: '2', sort: '-name', at: 'branch=temporary-1', into: 'main' })
    end()
  })
  it('do not lead to a list of a different task', () => {
    const end = start(list)
    pushStep('?view=validation')
    pushStep('?view=object&object=urn%3A1')
    expect(wayBack('?view=objects&type=urn%3Aline')).toBeNull()
    end()
  })
  it('keep the choices while the page stays the same, and not on a different page', () => {
    const end = start('?view=objects')
    const filter = keep('filter', '')
    filter.value = 'line'
    replaceStep('?view=objects&profile=EQ')
    expect(filter.value).toBe('line')
    pushStep('?view=objects&type=urn%3Aline')
    expect(filter.value).toBe('line')
    pushStep('?view=rules')
    expect(filter.value).toBe('')
    end()
  })
  it('give the focus and a mark to the line that the user left, and open the same parts', async () => {
    const content = '<details><summary>4 more</summary></details><table><tbody><tr><td><a href="?view=object&object=urn%3A1">T1</a></td></tr><tr><td><a href="?view=object&object=urn%3A2">T2</a></td></tr></tbody></table>'
    page(content)
    const end = start(list)
    document.querySelector('summary').dispatchEvent(new MouseEvent('click', { bubbles: true }))
    document.querySelector('details').open = true
    const first = here()
    pushStep('?view=object&object=urn%3A2', document.querySelectorAll('a')[1])
    page('<h1>T2</h1>')
    history.replaceState(first.state, '', first.address)
    const show = enterStep(() => false)
    page(content)
    show()
    await vi.waitFor(() => expect(document.activeElement.textContent).toBe('T2'))
    expect(document.querySelector('[data-last]').textContent).toBe('T2')
    expect(document.querySelector('details').open).toBe(true)
    window.dispatchEvent(new KeyboardEvent('keydown', { key: 'a' }))
    expect(document.querySelector('[data-last]')).toBeNull()
    end()
  })
  it('find the line also with a different scenario time and a different version', async () => {
    const lines = (more) => ['1', '2', '3'].map((digit) => `<p><a href="?view=object&object=urn%3A${digit}${more}">T${digit}</a></p>`).join('')
    page(lines('&scenarioTime=2030-01-01T00%3A00%3A00Z'))
    const end = start(list)
    const first = here()
    pushStep('?view=object&object=urn%3A2', document.querySelectorAll('a')[1])
    history.replaceState(first.state, '', first.address)
    const show = enterStep(() => false)
    page(lines('&at=branch%3Dtemporary-1&into=main&scenarioTime=2030-01-01T01%3A00%3A00Z'))
    show()
    await vi.waitFor(() => expect(document.activeElement.textContent).toBe('T2'))
    end()
  })
  it('find a field again by its label, because its identifier is new after a reload', async () => {
    const fields = (number) => ['Start', '', 'Attempts'].map((label, i) => `<p><input id="ccs-${number}${i}" name="${label}">${label && `<label for="ccs-${number}${i}">${label}</label>`}</p>`).join('')
    for (const [name, isFound] of [['Attempts', true], ['', false]]) {
      page(fields('a'))
      const end = start(list)
      const first = here()
      document.querySelector(`input[name="${name}"]`).focus()
      pushStep('?view=rules')
      history.replaceState(first.state, '', first.address)
      const show = enterStep(() => false)
      page(fields('b'))
      show()
      await new Promise((next) => { setTimeout(next, 120) })
      // Without a name, no field is better than a wrong one.
      expect(document.activeElement.name ?? 'none').toBe(isFound ? name : 'none')
      end()
      forgetWay()
    }
  })
  it('leave the focus at an element that got it during the load', async () => {
    const content = '<p><a href="?view=object&object=urn%3A1">T1</a></p><p><button type="button">Other</button></p>'
    page(content)
    const end = start(list)
    const first = here()
    pushStep('?view=object&object=urn%3A1', document.querySelector('a'))
    history.replaceState(first.state, '', first.address)
    let isBusy = true
    const show = enterStep(() => isBusy)
    page(content)
    show()
    document.querySelector('button').focus()
    isBusy = false
    await new Promise((next) => { setTimeout(next, 120) })
    expect(document.activeElement.textContent).toBe('Other')
    end()
  })
  it('go to the position, also if the user leaves the page again before its data is there', async () => {
    const moved = vi.spyOn(window, 'scrollTo').mockImplementation(() => {})
    const height = vi.spyOn(window, 'scrollY', 'get').mockReturnValue(700)
    page('<p>Long</p>')
    const end = start(list)
    const first = here()
    pushStep('?view=rules')
    height.mockReturnValue(0)
    history.replaceState(first.state, '', first.address)
    let isBusy = true
    enterStep(() => isBusy)()
    // The page is not at its place yet. This must not become the new place.
    leaveStep()
    isBusy = false
    moved.mockClear()
    await vi.waitFor(() => expect(moved).toHaveBeenCalledWith(0, 700))
    await new Promise((next) => { setTimeout(next, 80) })
    moved.mockClear()
    const second = here()
    height.mockReturnValue(700)
    pushStep('?view=rules')
    height.mockReturnValue(0)
    history.replaceState(second.state, '', second.address)
    enterStep(() => true)()
    pushStep('?view=history')
    history.replaceState(second.state, '', second.address)
    enterStep(() => false)()
    await vi.waitFor(() => expect(moved).toHaveBeenCalledWith(0, 700))
    end()
    vi.restoreAllMocks()
  })
  it('do not move the page any more after an input of the user', async () => {
    page('<a href="?x">X</a>')
    const end = start(list)
    const first = here()
    pushStep('?view=rules', document.querySelector('a'))
    history.replaceState(first.state, '', first.address)
    let isBusy = true
    enterStep(() => isBusy)()
    await new Promise((next) => { setTimeout(next, 50) })
    window.dispatchEvent(new Event('wheel'))
    isBusy = false
    await new Promise((next) => { setTimeout(next, 50) })
    expect(document.activeElement).toBe(document.body)
    end()
  })
  it('survive a reload of the window', () => {
    let end = start('?view=objects')
    keep('filter', '').value = 'line'
    window.dispatchEvent(new Event('pagehide'))
    end()
    const { state } = here()
    forgetWay()
    history.replaceState(state, '', '?view=objects')
    end = startWay(() => false)
    expect(keep('filter', '').value).toBe('line')
    end()
  })
})

const menuGroup = () => [...document.querySelectorAll('nav#menu button')].find((item) => item.textContent.includes('Manage'))
const isShown = () => !document.getElementById('pages-Manage').hidden
// [utest->dsn~ui-menu~7]
describe('the group "Manage" of the menu', () => {
  it('is closed until the user opens it, and stays open', async () => {
    service([{ name: 'menu', value: [], defaultValue: [], canChange: true, isOwn: false }])
    open(App, '?dataset=grid&view=history')
    await vi.waitFor(() => expect(field('Version')).toBeTruthy())
    expect([isShown(), menuGroup().getAttribute('aria-expanded')]).toEqual([false, 'false'])
    menuGroup().click()
    flushSync()
    expect([isShown(), menuGroup().getAttribute('aria-expanded')]).toEqual([true, 'true'])
    await vi.waitFor(() => expect(localStorage.getItem('cimnemom.settings')).toContain('Manage'))
  })
  it('stays open if the settings load after the click of the user', async () => {
    const slow = gate()
    serve(async (line) => {
      if (/GET \/settings/.test(line)) { await slow.wait; return json([{ name: 'menu', value: [], defaultValue: [], canChange: true, isOwn: false }]) }
      return /GET \/session/.test(line) ? json(session) : /GET \/datasets/.test(line) ? json(['grid']) : /GET \/limits/.test(line) ? json({}) : /version\/refs/.test(line) ? json([{ type: 'branch', name: 'main' }])
        : /\/models\?/.test(line) ? json([], { headers: { ETag: '"c1"' } }) : /\/sparql/.test(line) ? rows([]) : undefined
    })
    open(App, '?dataset=grid&view=history')
    await vi.waitFor(() => expect(menuGroup()).toBeTruthy())
    menuGroup().click()
    flushSync()
    expect(isShown()).toBe(true)
    slow.open()
    await vi.waitFor(() => expect(localStorage.getItem('cimnemom.settings')).toContain('Manage'))
    flushSync()
    expect(isShown()).toBe(true)
    menuGroup().click()
    flushSync()
    expect(isShown()).toBe(false)
  })
  it('is open on its own pages, and a click there has no effect on the setting', async () => {
    service([{ name: 'menu', value: [], defaultValue: [], canChange: true, isOwn: false }])
    open(App, '?dataset=grid&view=settings')
    await vi.waitFor(() => expect(field('Version')).toBeTruthy())
    expect(isShown()).toBe(true)
    menuGroup().click()
    flushSync()
    expect(isShown()).toBe(false)
    expect(localStorage.getItem('cimnemom.settings')).toBeNull()
    link('History').click()
    flushSync()
    expect(isShown()).toBe(false)
  })
})

// [utest->dsn~ui-context-bar~4]
// [utest->dsn~ui-local-time~3]
describe('the bar', () => {
  it('names each field for a screen reader, and tells the type of the data and the version', async () => {
    service()
    open(App, '?dataset=grid&view=history&at=branch%3Dwork')
    await vi.waitFor(() => expect(field('Version')).toBeTruthy())
    expect(field('Dataset').value).toBe('grid')
    expect(document.querySelector('.bar .content.study').textContent).toBe('Study')
    expect(document.querySelector('.bar .versions').classList.contains('other')).toBe(true)
    expect(document.querySelector('.bar .zone').textContent).toMatch(/^Time zone: /)
    const help = document.querySelector('.bar .help')
    expect(help.getAttribute('aria-label')).toBe('Help')
    help.click()
    flushSync()
    expect(document.querySelector('#help').textContent).toContain('All commits, imports and exports')
  })
})
