import { localName } from '@cimnemom/cim'
import { query } from './api.js'
import * as model from './model.js'
import { readable } from './names.js'
import { allTypes, identifier, membersOf, readSearch, readTypes, searchQuery, typesQuery, withSubtypes } from './objects.js'
import { openContext, readNames } from './view.js'

/** The proposals of the search, and the types with their objects. */

/** The search starts after the user stops to write for this time, and only with a text of this length. */
export const WAIT = 250
export const LEAST = 2
const [MOST_TYPES, MOST_OBJECTS, READ] = [4, 8, 50]

const known = new WeakMap()
/** The context with its types. The pages and the search of one version share one request. */
export function readContext(data, selection) {
  if (!known.has(data)) known.set(data, new Map())
  const [answers, key] = [known.get(data), `${model.contextParameters(model.withTime(selection, data.entries))}`]
  if (!answers.has(key)) {
    const answer = openContext(data, selection).then(async (context) => ({ ...context, key,
      types: context.graphs.length ? withSubtypes(allTypes(readTypes(await context.ask(typesQuery(context.graphs)), context.classes), context.classes), context.classes) : [] }))
    answers.set(key, answer)
    // After a problem, the next request tries it again.
    answer.catch(() => answers.delete(key))
  }
  return answers.get(key)
}

// [impl->dsn~ui-proposals~1]
/** The types with objects whose name contains each word of the text, for example "line" and "AC line segment". The names that start with the text are first. */
export function findTypes(types, text, most = MOST_TYPES) {
  const words = text.toLowerCase().replaceAll('*', ' ').split(/\s+/).filter(Boolean)
  if (!words.length) return []
  const names = (item) => [readable(item.type), localName(item.type)].map((name) => name.toLowerCase())
  /** A complete word, for example "line" in "AC line segment", is better than the start of a word. */
  const rankOf = (item) => names(item).some((name) => name === words.join(' ')) ? 0 : names(item).some((name) => words.every((word) => name.split(' ').includes(word))) ? 1 : 2
  return types.filter((item) => item.total && names(item).some((name) => words.every((word) => name.split(' ').some((part) => part.startsWith(word)))))
    .sort((a, b) => Boolean(a.isGeneral) - Boolean(b.isGeneral) || rankOf(a) - rankOf(b) || b.total - a.total).slice(0, most)
}

/** The first types and objects for a text that the user writes. The service stops the query after a small number of results. */
export async function findProposals(data, selection, text, signal) {
  const context = await readContext(data, selection)
  if (signal.aborted || !context.graphs.length) return []
  const type = context.types.find((item) => item.type === selection.type)
  const ask = (sparql) => query(data.base, context.key, sparql, signal)
  const iri = identifier(text)
  if (iri) return [...(await readNames({ ...context, ask }, [iri])).values()].map((object) => ({ object }))
  const found = readSearch(await ask(searchQuery(text, context.graphs, context.classes, type ? membersOf(type).types : '', READ)), context.classes, READ).objects
  const start = text.trim().toLowerCase()
  const isStart = ({ name }) => name.toLowerCase().startsWith(start)
  return [...selection.type ? [] : findTypes(context.types, text).map((item) => ({ type: item })), ...found.toSorted((a, b) => isStart(b) - isStart(a)).slice(0, MOST_OBJECTS).map((object) => ({ object }))]
}
