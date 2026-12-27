import { localName } from '@cimnemom/cim'
import { showAuthority } from './model.js'
import { readable } from './names.js'

/** Texts about stored graphs: whose data it is, and which objects a commit changed there. */

const GRAPH = /^cgmes:(model|boundary|common):([^:]+)(?::([^:]*))?/
const INFORMATION = /^cgmes:\w+-info:/

/** What the user must know about a stored graph. A graph that no working data contains only has the parts of its name. */
export function placeOf(graph, entries) {
  const entry = entries.find((item) => item.data.data === graph)
  const [, kind = '', profile = '', owner = ''] = GRAPH.exec(graph) ?? []
  return { graph, kind: kind === 'model' ? 'grid' : kind, profile: entry?.data.profile ?? profile, authority: entry?.data.mas ? showAuthority(entry.data.mas) : owner, time: entry?.data.scenarioTime ?? '', applies: entry?.applies ?? null }
}
/** For example "SSH of North" */
export const dataText = ({ profile, kind, authority }) => `${profile}${kind === 'grid' ? '' : ` (${kind})`}${authority ? ` of ${authority}` : ''}`

const OTHERS = [[/^cgmes:schema:(.+)/, (name) => `Schema of ${name}`], [/^cgmes:(shapes|rule-sets?|inheritance)\b/, () => 'Rules'], [/^cgmes:time-resolutions$/, () => 'Time resolutions'],
  [/^cgmes:scenario$/, () => 'Start of the scenario'], [/^cgmes:names:([^:]+)/, (name) => `External names of ${name}`], [/^cgmes:profile:(.+)/, (name) => `Profile ${name}`]]
/** The names of graphs that do not contain the objects of a model */
export function otherText(graph) {
  for (const [pattern, text] of OTHERS) {
    const match = pattern.exec(graph)
    if (match) return text(match[1])
  }
  return graph
}

/** "Energy consumer" becomes "energy consumers" in a sentence. An abbreviation such as "AC" stays. */
export function nounOf(type, count, mode = 'readable') {
  if (mode === 'cim') return localName(type)
  const name = readable(type)
  const noun = /^[A-Z][a-z]/.test(name) ? name[0].toLowerCase() + name.slice(1) : name
  return count === 1 ? noun : /[^aeiou]y$/.test(noun) ? `${noun.slice(0, -1)}ies` : /(s|x|z|ch|sh)$/.test(noun) ? `${noun}es` : `${noun}s`
}

const range = ([least, most]) => least === most ? most.toLocaleString('en') : `${least.toLocaleString('en')} to ${most.toLocaleString('en')}`
const ACTIONS = [['added', (text, noun) => `${text} new ${noun}`], ['changed', (text, noun) => `${text} ${noun} changed`], ['deleted', (text, noun) => `${text} ${noun} deleted`]]
const MOST_CLASSES = 2

/** The changed objects of the same data. For more than one time, a number is a range, because they are usually the same objects. */
function countsText(graphs, mode) {
  const types = [...new Set(graphs.flatMap((entries) => entries.map((entry) => entry.type ?? '')))]
  const between = (count) => { const all = graphs.map(count).filter(Boolean); return all.length ? [Math.min(...all), Math.max(...all)] : null }
  const texts = (belongs, nounFor) => ACTIONS.flatMap(([action, text]) => {
    const found = between((entries) => entries.filter(belongs).reduce((sum, entry) => sum + entry[action], 0))
    return found ? [text(range(found), nounFor(found[1]))] : []
  })
  if (types.length <= MOST_CLASSES) return types.flatMap((type) => texts((entry) => (entry.type ?? '') === type, (count) => type ? nounOf(type, count, mode) : count === 1 ? 'object' : 'objects')).join(', ')
  const all = texts(() => true, (count) => count === 1 ? 'object' : 'objects')
  return all.length === 1 ? all[0].replace(/ objects?/, (noun) => `${noun} of ${types.length} types`) : `${all.join(', ')}, of ${types.length} types`
}

/**
 * The changed objects in groups: one for each authority and profile, with the largest one first.
 * @param entries { graph, type, added, changed, deleted } for each graph and class
 * @param placeFor gives the place of a graph
 * @returns { text, data, places, count }
 */
export function partsOf(entries, placeFor, mode) {
  const groups = new Map()
  for (const entry of entries) {
    const place = placeFor(entry.graph)
    if (!place.kind) continue
    const key = dataText(place)
    if (!groups.has(key)) groups.set(key, { data: key, places: [], graphs: new Map() })
    const group = groups.get(key)
    if (!group.graphs.has(entry.graph)) { group.graphs.set(entry.graph, []); group.places.push(place) }
    group.graphs.get(entry.graph).push(entry)
  }
  const sizeOf = (list) => list.reduce((sum, { added, changed, deleted }) => sum + added + changed + deleted, 0)
  return [...groups.values()].map(({ data, places, graphs }) => ({ data, places, text: countsText([...graphs.values()], mode), count: Math.max(...[...graphs.values()].map(sizeOf)) }))
    .filter(({ count }) => count).sort((a, b) => b.count - a.count || a.data.localeCompare(b.data))
}

const PARTS = 2
// [impl->dsn~ui-history-summary~1]
/**
 * What a commit changed, in one short text.
 * @param entries the working data of the page
 */
export function summaryOf(commit, entries, mode = 'readable') {
  const parts = partsOf(commit.objects ?? [], (graph) => placeOf(graph, entries), mode)
  const others = [...new Set(commit.graphs.filter((graph) => !INFORMATION.test(graph) && !GRAPH.test(graph)).map(otherText))]
  const texts = [...parts.map(({ text, data, places }) => `${text}, ${data}${places.length > 1 ? ` at ${places.length} times` : ''}`), ...others]
  if (commit.objects && texts.length) return `${texts.slice(0, PARTS).join('; ')}${texts.length > PARTS ? `; and ${texts.length - PARTS} more` : ''}`
  if (commit.objects?.length) return 'Information about the models'
  if (commit.additions === 0 && commit.deletions === 0) return 'No changes of the data'
  const data = [...new Set([...commit.graphs.filter((graph) => GRAPH.test(graph)).map((graph) => dataText(placeOf(graph, entries))), ...others])]
  const names = `${data.slice(0, PARTS).join(', ')}${data.length > PARTS ? ` and ${data.length - PARTS} more` : ''}`
  // The number of the statements would tell something about the hidden data. Thus the service does not send it then.
  if (commit.additions === undefined) return names ? `Changes in ${names}` : ''
  return `${commit.additions.toLocaleString('en')} new and ${commit.deletions.toLocaleString('en')} deleted statements${names ? ` in ${names}` : ''}`
}

/** All changed objects of a commit, one line for each data and type. The page shows this instead of a table that is too large. */
export function linesOfSummary(commit, entries, mode = 'readable') {
  const all = commit?.objects ?? []
  const types = [...new Set(all.map(({ type }) => type))]
  return types.flatMap((type) => partsOf(all.filter((entry) => entry.type === type), (graph) => placeOf(graph, entries), mode))
    .sort((a, b) => a.data.localeCompare(b.data) || b.count - a.count).map(({ data, text, places }) => `${data}: ${text}${places.length > 1 ? ` at ${places.length} times` : ''}`)
}
