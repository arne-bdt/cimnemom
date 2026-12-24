import { read } from './api.js'
import * as model from './model.js'

/** Make an element. Each text from the service becomes text and never HTML. */
export function h(name, attributes, ...children) {
  const element = document.createElement(name)
  for (const [key, value] of Object.entries(attributes ?? {})) {
    if (key.startsWith('on')) element.addEventListener(key.slice(2), value)
    else if (key in element && typeof value === 'boolean') element[key] = value
    else if (value !== undefined && value !== null && value !== false) element.setAttribute(key, value)
  }
  element.append(...children.flat(Infinity).filter((child) => child !== null && child !== undefined && child !== false))
  return element
}

const link = (selection, change, ...content) => h('a', { href: model.writeSelection({ ...selection, ...change }) }, ...content)

const MARKS = { edited: '✎', outdated: '⚠', missing: '✖' }
const mark = ({ type, text }) => h('span', { class: `mark ${type}`, title: text }, `${MARKS[type]} ${type}`)
const legend = () => h('ul', { class: 'legend' },
  h('li', null, mark({ type: 'edited' }), ' The data changed after its last import or export.'),
  h('li', null, mark({ type: 'outdated' }), ' The data was made for an older version of other data.'),
  h('li', null, mark({ type: 'missing' }), ' The data needs a model that nobody imported.'))

const select = (label, value, options, onchange) => h('label', null, `${label} `, h('select', { onchange: (event) => onchange(event.target.value) },
  options.map(([key, text]) => h('option', { value: key, selected: key === value }, text))))

function cell(entry, selection, outdated) {
  return [link(selection, { view: 'history', graph: entry.data.data }, model.versionLabel(entry)), ' ', model.marks(entry, outdated).map((item) => [mark(item), ' '])]
}

export function overviewPage(entries, selection, navigate) {
  if (!entries.length) return [h('h1', null, 'Overview'), h('p', null, 'This dataset contains no models. Import CIMXML files first.')]
  const outdated = model.findOutdated(entries.map((entry) => entry.data))
  const { times, days, day, rows, periods } = model.overview(entries, selection.day)
  return [
    h('h1', null, 'Overview'),
    h('p', null, 'Each cell shows the version of the last exchange. Select a version to see its history, or a time to see the context.'),
    days.length ? select('Day', day, days.map((value) => [value, value]), (value) => navigate({ day: value })) : null,
    rows.length ? h('div', { class: 'scroll', tabindex: '0', role: 'region', 'aria-label': 'Data by scenario time' }, h('table', null,
      h('thead', null, h('tr', null, h('th', { scope: 'col' }, 'Authority'), h('th', { scope: 'col' }, 'Profile'), times.map((time) => h('th', { scope: 'col' },
        time ? link(selection, { view: 'context', scenarioTime: time, mas: [], start: '', version: '' }, model.showTime(time)) : 'No time')))),
      h('tbody', null, rows.map((row, index) => {
        const isFirst = index === 0 || rows[index - 1].authority !== row.authority || rows[index - 1].kind !== row.kind
        const name = row.kind === 'grid'
          ? link(selection, { view: 'context', mas: [row.authority], scenarioTime: [...row.cells.keys()].sort().at(-1), start: '', version: '' }, model.showAuthority(row.authority))
          : `${model.showAuthority(row.authority)} (${row.kind})`
        return h('tr', { class: isFirst ? 'first' : null }, h('th', { scope: 'row' }, isFirst ? name : h('span', { class: 'hidden' }, model.showAuthority(row.authority))),
          h('td', null, row.profile), times.map((time) => h('td', null, row.cells.has(time) ? cell(row.cells.get(time), selection, outdated) : '–')))
      })))) : null,
    periods.length ? [h('h2', null, 'Data that is valid for a period'),
      h('div', { class: 'scroll', tabindex: '0', role: 'region', 'aria-label': 'Data with a period' }, h('table', null,
        h('thead', null, h('tr', null, ['Profile', 'Authority', 'From', 'To', 'Version'].map((text) => h('th', { scope: 'col' }, text)))),
        h('tbody', null, periods.map((entry) => h('tr', null, h('td', null, entry.data.profile, entry.kind === 'grid' ? '' : ` (${entry.kind})`),
          h('th', { scope: 'row' }, model.showAuthority(entry.data.mas)), h('td', null, model.showTime(entry.data.scenarioTime)),
          h('td', null, entry.end ? model.showTime(entry.end) : 'no end'), h('td', null, cell(entry, selection, outdated)))))))] : null,
    legend(),
  ]
}

const commitText = (id) => h('code', { title: id }, id.slice(-8))

function itemText(item, selection) {
  return [h('strong', null, item.profile), model.kindOf(item) === 'grid' ? ' ' : ` (${model.kindOf(item)}) `, model.showAuthority(item.mas), ' ', h('span', { class: 'time' }, model.showTime(item.scenarioTime)), ' ',
    link(selection, { view: 'history', graph: item.data }, item.version ? `version ${item.version}` : 'no version yet'), ' ',
    item.edited ? mark({ type: 'edited', text: 'changed after the last exchange' }) : null, ' ',
    item.uses.some((use) => use.outdated) ? mark({ type: 'outdated', text: 'made for an older version of the data below' }) : null]
}

function tree(nodes, selection) {
  return h('ul', { class: 'tree' }, nodes.map(({ item, repeated, children }) => h('li', null,
    itemText(item, selection),
    repeated ? h('span', { class: 'reason' }, ' (its dependencies are shown before)') : item.reason.startsWith('used by ') ? null : h('span', { class: 'reason' }, ` ${item.reason}`),
    children.length ? tree(children, selection) : null)))
}

/** The form that selects the context. It stays visible if the service cannot resolve the context. */
export function contextForm(entries, selection, navigate) {
  const grids = entries.filter((entry) => entry.kind === 'grid')
  const authorities = [...new Set([...grids.map((entry) => entry.data.mas).filter(Boolean), ...selection.mas])].sort()
  const times = [...new Set([...grids.filter((entry) => !entry.period).map((entry) => entry.data.scenarioTime).filter(Boolean), selection.scenarioTime].filter(Boolean))].sort()
  const profiles = [...new Set([...grids.map((entry) => entry.data.profile), selection.start].filter(Boolean))].sort()
  const toggle = (authority, isSelected) => navigate({ mas: isSelected ? [...selection.mas, authority] : selection.mas.filter((other) => other !== authority) })
  return h('form', { onsubmit: (event) => event.preventDefault() },
    h('fieldset', null, h('legend', null, 'Authorities (none selected means all)'), h('div', { class: 'choices' }, authorities.map((authority) => h('label', null,
      h('input', { type: 'checkbox', checked: selection.mas.includes(authority), onchange: (event) => toggle(authority, event.target.checked) }), ` ${model.showAuthority(authority)}`)))),
    select('Scenario time', selection.scenarioTime, [['', 'automatic'], ...times.map((time) => [time, model.showTime(time)])], (scenarioTime) => navigate({ scenarioTime })),
    select('Start', selection.start, [['', 'newest inputs'], ...profiles.map((profile) => [profile, `newest ${profile} and its inputs`])], (start) => navigate({ start, version: '' })),
    h('label', null, 'Exchanged version ', h('input', { type: 'text', size: '6', value: selection.version, onchange: (event) => navigate({ version: event.target.value.trim(), start: '' }) })))
}

export function contextResult(report, selection, origin = '') {
  const parameters = model.contextParameters(selection)
  const path = (name) => `${origin}/${encodeURIComponent(selection.dataset)}/${name}${parameters.size ? `?${parameters}` : ''}`
  return [
    h('p', { role: 'status' }, `The context contains ${report.models.length} models. ${report.leftOut.length} were left out, and ${report.missing.length} are missing.`),
    report.missing.length ? h('section', { class: 'problem' }, h('h2', null, 'Missing models'), h('ul', null,
      report.missing.map((item) => h('li', null, h('code', null, item.model), ' is necessary for ', h('code', null, item.neededBy))))) : null,
    report.leftOut.length ? h('section', { class: 'problem' }, h('h2', null, 'Left out'), h('ul', null, report.leftOut.map((item) => h('li', null, itemText(item, selection),
      h('div', { class: 'reason' }, item.reason), selection.start === item.profile ? null
        : link(selection, { start: item.profile, version: '' }, `Start from the newest ${item.profile}`))))) : null,
    h('h2', null, 'Selected data and its dependencies'), tree(model.dependencyTrees(report.models), selection),
    h('h2', null, 'Use this context'),
    h('dl', null, h('dt', null, 'Address for SPARQL queries'), h('dd', null, h('code', null, path('sparql'))),
      h('dt', null, 'Address for a CIMXML archive'), h('dd', null, h('code', null, path('cimxml')), ' Changed data gets a new model identifier during the export.')),
    legend(),
  ]
}

export function historyPage(entry, commits, selection) {
  const events = model.timeline(entry, commits)
  const rows = events.map((event) => {
    if (event.type === 'commit') {
      const { commit } = event
      return h('li', { class: 'commit' }, h('time', { datetime: event.time }, model.showTime(event.time)), h('strong', null, 'Commit '), commitText(commit.id), ` by ${commit.author}`,
        h('div', null, commit.message), h('div', { class: 'reason' }, `The commit adds ${commit.additions} and deletes ${commit.deletions} statements in ${commit.graphs.length} graphs.`))
    }
    return h('li', { class: event.type }, h('time', { datetime: event.time }, model.showTime(event.time)),
      h('strong', null, event.type === 'import' ? 'Import ' : 'Export '), `version ${event.model.version ?? 'unknown'} `, h('code', null, event.model.model),
      h('div', { class: 'reason' }, 'Content of the commit ', commitText(event.model.revision), event.beside ? '. This commit is not in the history of the selected branch.' : '.'))
  })
  const { data } = entry
  const kind = model.kindOf(data) === 'grid' ? '' : ` (${model.kindOf(data)})`
  return [
    h('h1', null, `${data.profile}${kind} of ${model.showAuthority(data.mas)}`),
    h('p', null, model.showTime(data.scenarioTime), ' ', model.marks(entry).map((item) => [mark(item), ` ${item.text}. `])),
    h('p', null, 'Stored graph: ', h('code', null, data.data)),
    data.uses.length ? [h('h2', null, 'Uses'), h('ul', null, data.uses.map((use) => h('li', null, link(selection, { graph: use.data }, use.data), ' at the commit ', commitText(use.revision),
      use.outdated ? [' ', mark({ type: 'outdated', text: 'There is newer data.' })] : null)))] : null,
    h('h2', null, 'History'), h('ol', { class: 'timeline' }, rows),
  ]
}

function topBar(selection, datasets, refs, navigate) {
  const versions = refs.map((ref) => [`${ref.type}=${ref.name}`, `${ref.type} ${ref.name}`])
  const at = selection.at || 'branch=main'
  if (!versions.some(([key]) => key === at)) versions.push([at, at.replace('=', ' ')])
  return [
    h('span', { class: 'brand' }, 'cimnemom'),
    select('Dataset', selection.dataset, datasets.map((name) => [name, name]), (dataset) => navigate({ dataset, at: '', mas: [], scenarioTime: '', start: '', version: '', graph: '', day: '', view: 'overview' })),
    select('Version', at, versions, (value) => navigate({ at: value })),
    h('nav', null, [['overview', 'Overview'], ['context', 'Context']].map(([view, text]) => h('a',
      { href: model.writeSelection({ ...selection, view }), 'aria-current': selection.view === view ? 'page' : null }, text))),
  ]
}

let request = new AbortController()

/** Show the page for the address. A new selection stops the requests of the old one. */
export async function show() {
  request.abort()
  request = new AbortController()
  const { signal } = request
  const main = document.getElementById('main')
  const selection = model.readSelection(location.search)
  const navigate = (change) => {
    history.pushState(null, '', model.writeSelection({ ...selection, ...change }))
    return show()
  }
  const problem = (error) => h('p', { role: 'alert', class: 'problem' }, error.message)
  main.setAttribute('aria-busy', 'true')
  try {
    const datasets = await read('/datasets', signal)
    if (!datasets.length) {
      main.replaceChildren(h('p', null, 'There is no dataset. Make one with ', h('code', null, 'PUT /datasets/{name}'), '.'))
      return
    }
    selection.dataset ||= datasets[0]
    const base = `/${encodeURIComponent(selection.dataset)}`
    const version = new URLSearchParams(model.versionParameters(selection.at))
    const [refs, entries] = await Promise.all([read(`${base}/version/refs`, signal), read(`${base}/models?${version}`, signal)])
    document.getElementById('top').replaceChildren(...topBar(selection, datasets, refs, navigate))
    let content
    if (selection.view === 'context') {
      const result = await read(`${base}/context?${model.contextParameters(selection)}`, signal)
        .then((report) => contextResult(report, selection, location.origin), (error) => {
          if (error.name === 'AbortError') throw error
          return problem(error)
        })
      content = [h('h1', null, 'Context'), contextForm(entries, selection, navigate), result]
    } else if (selection.view === 'history') {
      const entry = entries.find((item) => item.data.data === selection.graph)
      version.set('graph', selection.graph)
      content = entry ? historyPage(entry, await read(`${base}/version/history?${version}`, signal), selection)
        : [problem(new Error(`This version contains no data with the name ${selection.graph}.`))]
    } else {
      content = overviewPage(entries, selection, navigate)
    }
    main.replaceChildren(...content.flat(Infinity).filter(Boolean))
    document.title = `${main.querySelector('h1')?.textContent ?? 'History'} – ${selection.dataset} – cimnemom`
  } catch (error) {
    if (error.name !== 'AbortError') main.replaceChildren(problem(error))
  } finally {
    if (!signal.aborted) main.removeAttribute('aria-busy')
  }
}

/** Links inside the application do not load the page again. */
export function start() {
  addEventListener('popstate', show)
  document.addEventListener('click', (event) => {
    const anchor = event.target.closest?.('a[href^="?"]')
    if (!anchor || event.button || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return
    event.preventDefault()
    history.pushState(null, '', anchor.getAttribute('href'))
    show().then(() => scrollTo(0, 0))
  })
  return show()
}

if (document.getElementById('main')) start()
