import { may, mayMerge } from './access.js'
import { change, read } from './api.js'
import { counted } from './names.js'

/** Projects: plans for the grid with a target date. Each project is a branch. */

export const STATUSES = { PLANNED: 'planned', AGREED: 'agreed', IN_OPERATION: 'in operation', CANCELLED: 'cancelled' }
/** Each check is a column in the list. */
export const CHECKS = [['PARENT', 'Parent', 'The parent and the project changed the same data.'],
  ['PROJECTS', 'Other projects', 'Two open projects change the same objects.'],
  ['RULES', 'Rules', 'The grid of the target date does not conform to a rule, and the grid before does.'], ['DATES', 'Dates', 'The target date is in the past, or a necessary project is later.']]
/** The calendar day of the user. Shortly after midnight, the day of UTC can be a different one. */
export const TODAY = (now = new Date()) => [now.getFullYear(), now.getMonth() + 1, now.getDate()].map((part) => String(part).padStart(2, '0')).join('-')
export const dayAfter = (day) => new Date(Date.parse(day) + 86_400_000).toISOString().slice(0, 10)
const pathOf = (base, ...parts) => [`${base}/projects`, ...parts.map(encodeURIComponent)].join('/')
const post = (path, body, options) => change(path, { ...options, type: 'application/json', body: JSON.stringify(body) })

// [impl->dsn~ui-projects~6]
export const readProjects = (base, wanted = {}, signal) => read(`${pathOf(base)}${Object.keys(wanted).length ? `?${new URLSearchParams(wanted)}` : ''}`, signal)
export const readProject = (base, id, signal) => read(pathOf(base, id), signal)
export const createProject = (base, step, options) => post(pathOf(base), step, options)
export const changeProject = (base, id, step, options) => post(pathOf(base, id), step, options)
export const deleteProject = (base, id, options) => change(pathOf(base, id), { ...options, method: 'DELETE' })
/** Use the newest data of the parent. */
export const updateProject = (base, id, choices, options) => post(pathOf(base, id, 'update'), { choices }, options)
export const readGrid = (base, request) => post(pathOf(base, 'grid'), request)
// [impl->dsn~ui-later-date~3]
/** The grid at a later date with all open projects up to it. The service supplies the same result again if nothing changed. */
export const readLater = (base, { date, agreed }) => readGrid(base, { date, planned: !agreed })
/**
 * The dates after today at which a project changes the grid, each with the titles of its projects. An open project with a date in the past is late: the
 * grid of today does not contain it. Thus it changes the grid at the next day.
 * @returns late: the number of the late projects of a date
 */
export function datesOf(views, today = TODAY()) {
  const next = dayAfter(today)
  const open = views.map(({ project }) => project).filter(isOpen)
  return Object.entries(Object.groupBy(open, ({ target }) => target > today ? target : next)).sort(([a], [b]) => a < b ? -1 : 1)
    .map(([date, list]) => ({ date, titles: list.map(({ title }) => title).sort((a, b) => a.localeCompare(b, 'en')), late: list.filter(({ target }) => target <= today).length }))
}
export const lateText = (count) => count ? `${count} ${count === 1 ? 'project is' : 'projects are'} late` : ''
/**
 * What a calculated grid contains, with the facts about its projects.
 * @returns projects: in the sequence of the grid. planned: how many of them nobody agreed to. leftOut: with the reason as a text. open: planned projects up to the date that the user left out
 */
export function contentOf(grid, views, date = '') {
  const known = new Map(views.map(({ project }) => [project.id, project]))
  const of = (id) => known.get(id) ?? { id, title: id, target: '', status: '' }
  const projects = grid.projects.map(of)
  const leftOut = grid.leftOut.map(({ project, reason, needs }) => ({ project: of(project), isConflict: reason === 'CONFLICT',
    text: reason === 'NEEDS_OTHER' ? `it needs “${needs ? of(needs).title : 'a project'}”, which is not in the grid` : 'the grid or an earlier project changed the same data' }))
  const all = new Set([...grid.projects, ...grid.leftOut.map(({ project }) => project)])
  return { projects, leftOut, planned: projects.filter(({ status }) => status === 'PLANNED').length, open: views.map(({ project }) => project).filter((project) => isOpen(project) && date && project.target <= date && !all.has(project.id)) }
}

export const isOpen = (project) => !project.closed && (project.status === 'PLANNED' || project.status === 'AGREED')
/** The service examines the projects in the background. Until then, a page cannot tell that there are no findings. */
export const isIncomplete = ({ checks }) => Boolean(checks && !checks.problem && (checks.isOld || checks.isWaiting))
/** The rules need more time than the other checks. */
export const isRuling = ({ checks }) => Boolean(checks?.rules && checks.rules.status !== 'OFF' && checks.rules.isOld)
const RULINGS = { OFF: ['quiet', '–', 'off'], WAITING: ['quiet', '…', 'waits'], LEFT_OUT: ['quiet', '–', 'not in the grid'], INCOMPLETE: ['outdated', '▲', 'not complete'] }
/** Do an action again while a result is not complete. */
export const again = (views, action) => () => {
  if (!views.some((view) => isIncomplete(view) || isRuling(view))) return
  const timer = setTimeout(action, 3000)
  return () => clearTimeout(timer)
}
export const isEditable = (project) => !project.closed && project.status !== 'IN_OPERATION'

const KINDS = [['CONFLICT', 'conflict', 'missing', '✖'], ['WARNING', 'warning', 'outdated', '▲'], ['INFO', 'note', 'edited', 'ℹ']]
/** The most important result of a check, for one cell of the list. */
export function cellOf(counts, name, rules) {
  const [key, text, style, sign] = KINDS.find(([severity]) => name ? counts?.[name]?.[severity] : Object.values(counts ?? {}).some((check) => check[severity])) ?? []
  if (!key && name === 'RULES' && RULINGS[rules?.status]) {
    const [ruled, mark, words] = RULINGS[rules.status]
    return { style: ruled, sign: mark, text: words }
  }
  if (!key) return { style: 'good', sign: '✓', text: 'OK' }
  const count = (name ? [counts[name]] : Object.values(counts)).reduce((sum, check) => sum + (check[key] ?? 0), 0)
  return { style, sign, text: counted(count, text) }
}

/** Projects in groups, and in a group by date. Projects without a group come last. */
export function groupsOf(views) {
  const compare = (a, b) => a.project.target.localeCompare(b.project.target) || a.project.title.localeCompare(b.project.title, 'en')
  const groups = Object.groupBy(views, ({ project }) => project.group ?? '')
  return Object.entries(groups).sort(([a], [b]) => (a === '') - (b === '') || a.localeCompare(b, 'en')).map(([name, list]) => ({ name, list: list.toSorted(compare) }))
}

const dayOf = (date) => Date.parse(date) / 86_400_000
/**
 * The positions for the time line. All positions are percentages of the width.
 * @returns rows: headings of groups, and projects. links: from a project that must be ready first to the one that needs it.
 */
export function timeLine(views, today = TODAY()) {
  const dates = [today, ...views.map(({ project }) => project.target)].sort()
  const first = Number(dates[0].slice(0, 4))
  const last = Number(dates.at(-1).slice(0, 4)) + 1
  const [start, end] = [dayOf(`${first}-01-01`), dayOf(`${last}-01-01`)]
  const at = (date) => (dayOf(date) - start) / (end - start) * 100
  const step = Math.ceil((last - first) / 10)
  const ticks = []
  for (let year = first; year < last; year += step) ticks.push({ year, x: at(`${year}-01-01`) })
  const groups = groupsOf(views)
  const rows = groups.flatMap(({ name, list }) => [...groups.length > 1 ? [{ heading: name || 'Without a group' }] : [], ...list.map((view) => ({ ...view, x: at(view.project.target) }))])
  const index = new Map(rows.map((row, i) => [row.project?.id, i]))
  const byBranch = new Map(views.map(({ project }) => [project.branch, project.id]))
  const links = rows.flatMap((row, to) => row.project ? [...new Set([...row.project.needs, byBranch.get(row.project.parent)])].filter((id) => id && index.has(id))
    .map((id) => ({ from: { x: rows[index.get(id)].x, row: index.get(id) }, to: { x: row.x, row: to }, isLate: rows[index.get(id)].x > row.x })) : [])
  return { rows, ticks, links, today: at(today) }
}

/** The steps that the user can do now. The server examines each step again. */
export function stepsOf({ project, isChangedAfterAgreement }) {
  if (!may('EDIT') || !isEditable(project)) return []
  if (project.status === 'CANCELLED') return [{ status: 'PLANNED', text: 'Plan it again' }]
  return [...mayMerge(project.parent) && (project.status === 'PLANNED' || isChangedAfterAgreement) ? [{ status: 'AGREED', text: project.status === 'PLANNED' ? 'Agree' : 'Agree to the new version' }] : [],
    ...project.status === 'AGREED' ? [{ status: 'PLANNED', text: 'Back to planned' }] : [], { status: 'CANCELLED', text: 'Cancel project' }]
}

const TEXTS = {
  VALUE: 'The parent and the project changed this value.',
  DELETED_IN_PARENT: 'The parent deleted this object, and the project changes it.',
  DELETED_IN_PROJECT: 'The project deletes this object, and the parent changed it.',
  GRAPH: 'The parent and the project changed this complete model.',
  MISSING_OBJECT: 'The project refers to an object that the parent deleted.',
  STILL_USED: 'The project deletes this object, and the parent refers to it.',
  MISSING_NOT_EXAMINED: 'The service did not examine if the parent deleted objects that this project uses, because the project uses too many objects. An administrator can increase the setting nmm.project-references.',
  USED_NOT_EXAMINED: 'The service did not examine if the parent uses objects that this project deletes, because the project deletes too many objects. An administrator can increase the setting nmm.project-references.',
  OTHER_VALUE: 'The two projects give this property different values.',
  OTHER_DELETES: 'The other project deletes an object that this project uses.',
  OTHER_USES: 'This project deletes an object that the other project uses.',
  OTHER_GRAPH: 'The two projects change this complete model.',
  SAME_OBJECT: 'The two projects change different properties of this object.',
  DUE: 'The target date is in the past. Merge the project, or select a new date.',
  NEEDS_LATER: 'This project needs a project with a later target date.',
  NEEDS_CANCELLED: 'This project needs a project that is cancelled.',
}
export const textOf = (finding) => finding.kind === 'RULE' ? `${finding.message ?? 'The data does not conform to a rule.'} (${finding.rules})` : TEXTS[finding.kind] ?? finding.kind
/** Why there are no findings of the rule sets, or for which grid they are. */
export function rulesText(rules) {
  if (!rules || rules.status === 'OFF') return 'No rule set applies to open projects. A user with the right "Rules" can change this on the page "Rules".'
  if (rules.status === 'WAITING') return 'The service did not yet apply the rules to the grid with this project.'
  if (rules.status === 'LEFT_OUT') return 'The future grid does not contain this project, because it has a conflict or because a necessary project is not in the grid.'
  return [`This applies to the grid of ${rules.date}, with all open projects up to this date.`, rules.status === 'INCOMPLETE' && 'Some rules gave no result.',
    rules.isOld && 'There is newer data, and the service examines it now.'].filter(Boolean).join(' ')
}

export const keyOf = ({ graph, subject, predicate }) => [graph, subject ?? '', predicate ?? ''].join(' ')
/** The conflicts with the parent. The user decides about each of them. */
export const decisionsOf = (findings) => findings.filter((finding) => finding.check === 'PARENT' && finding.severity === 'CONFLICT')
/** @param answers PROJECT or PARENT for each key */
export const choicesOf = (decisions, answers) => decisions.map((finding) => ({ graph: finding.graph, subject: finding.subject, predicate: finding.predicate, use: answers[keyOf(finding)] }))

/** The findings of one check, with all findings about the same object together. */
export function objectsOf(findings) {
  const objects = new Map()
  for (const finding of findings) {
    const key = [finding.with ?? '', finding.graph ?? '', finding.subject ?? '', finding.subject ? '' : finding.kind].join(' ')
    if (!objects.has(key)) objects.set(key, { key, iri: finding.subject, graph: finding.graph, with: finding.with, findings: [] })
    objects.get(key).findings.push(finding)
  }
  return [...objects.values()]
}

/** The person who must decide about a project. */
export const ownerOf = (project) => project?.responsible || project?.author || ''
/**
 * What the users can do about the conflicts with a different project.
 * @returns first: the project with the earlier date. The future grid contains it, and it leaves out the other one. isPossible: this project can use the other one as its parent.
 */
export function solutionOf(project, other) {
  if (!other) return null
  const [first] = [project, other].toSorted((a, b) => (b.status === 'AGREED') - (a.status === 'AGREED') || a.target.localeCompare(b.target))
  return { owners: [...new Set([project, other].map(ownerOf).filter(Boolean))], first, isPossible: isOpen(other) && other.target <= project.target && !other.needs?.includes(project.id) && other.parent !== project.branch }
}

const NAMES = { title: 'title', description: 'description', target: 'target date', responsible: 'responsible person', type: 'type', group: 'group', parent: 'parent', needs: 'necessary projects' }
export function entryText(entry, i) {
  const values = Object.entries(entry.values ?? {}).map(([name, value]) => name === 'needs' || name === 'description' ? `changed the ${NAMES[name]}` : value ? `set the ${NAMES[name]} to "${value}"` : `cleared the ${NAMES[name]}`)
  const status = entry.status && (i ? `set the status "${STATUSES[entry.status]}"` : 'made the project')
  return [status, ...values].filter(Boolean).join(', ') || (entry.comment ? 'wrote a comment' : 'moved the agreement to the newest version')
}

const FIELDS = ['title', 'description', 'target', 'responsible', 'type', 'group', 'parent']
export const formOf = (project = {}) => ({ ...Object.fromEntries(FIELDS.map((name) => [name, project[name] ?? ''])), parent: project.parent ?? 'main', branch: project.branch ?? '', needs: project.needs ?? [] })
export const problemOf = (form) => !form.title.trim() ? 'Enter a title.' : !/^\d{4}-\d{2}-\d{2}$/.test(form.target) ? 'Select a target date.' : ''
/** Only the changed members. A member that is not in the request keeps its value. */
export function stepFrom(form, project = null) {
  const old = project ? formOf(project) : { ...formOf(), parent: '' }
  // A project never gets a different branch.
  const own = !project && form.branch ? { branch: form.branch } : {}
  const step = { ...own, ...Object.fromEntries(FIELDS.map((name) => [name, form[name].trim()]).filter(([name, value]) => value !== old[name])) }
  return form.needs.toSorted().join() === old.needs.toSorted().join() ? step : { ...step, needs: form.needs }
}

// [impl->dsn~ui-projects~6]
const GRIDS = 'cimnemom.grids'
/** The names of the calculated grids and results. The server only knows the names of their branches. */
export function gridName(branch, storage = sessionStorage) {
  try { return JSON.parse(storage.getItem(GRIDS))?.[branch] ?? null } catch { return null }
}
/** @param view the page that made the result */
export function rememberGrid(branch, name, view = 'projects', storage = sessionStorage) {
  let grids = {}
  try { grids = JSON.parse(storage.getItem(GRIDS)) ?? {} } catch { /* The page starts with an empty list. */ }
  storage.setItem(GRIDS, JSON.stringify({ ...grids, [branch]: { name, view } }))
}
