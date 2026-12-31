import { formChanges, identityOf, problemOf, sections, termsOf } from './edit.js'
import { inGraphs, iri, localName } from '@cimnemom/cim'
import { adviceFor } from './limits.js'
import { identifier } from './objects.js'
import { propertyIn, shortOf } from './references.js'

/** Functions for tables with many objects of one type. */

const TYPE = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type'
/** The page reads at most this number of objects. The design contains the measurements. */
export const MAX_ROWS = 50000
export const BLOCK = 200

/**
 * Why the table and the export do not contain all objects, or an empty text.
 * @param isCut the search found more objects than the limit of the administrator permits
 */
export function absentText({ shown, all, isSearch, isCut }) {
  if (!isCut && all <= shown) return ''
  const start = `The table and the export contain only ${shown.toLocaleString('en')} of them.`
  if (!isSearch) return `${start} Search for a name to select fewer objects.`
  return `${start} Enter a longer part of the name to find fewer objects.${isCut ? ` ${adviceFor('nmm.ui.max-found')}` : ''}`
}

export const manyFactsQuery = (objects, graphs) => `SELECT ?object ?graph ?property ?value WHERE {
  VALUES ?object { ${objects.map(iri).join(' ')} }
  ${inGraphs(graphs, '?object ?property ?value')}
}`

const rowOf = (object, type, list, facts) => ({ object, type, facts, sections: list, cells: new Map(list.flatMap((section) => section.fields.map((field) => [field.property, { key: `${section.graph} ${field.property}`, field }]))) })

// [impl->dsn~ui-table~6]
/**
 * One row for each object. A row has the same sections as the form of this object, thus the two pages change the same graphs.
 *
 * @param types  the type and its subtypes
 * @param homes  the stored graphs whose profile creates objects of this type
 * @param fields the result of readFields for each type
 */
export function readRows(rows, { objects, types, homes, models, fields, classes, isEditing }) {
  const facts = new Map(objects.map((object) => [object, []]))
  for (const row of rows) facts.get(row.object.value)?.push({ graph: row.graph.value, property: row.property.value, value: row.value })
  return objects.flatMap((object) => {
    const own = facts.get(object)
    const place = own.find((fact) => fact.property === TYPE && types.includes(fact.value.value) && homes.includes(fact.graph))
    if (!place) return []
    const [home, type] = [place.graph, place.value.value]
    return [rowOf(object, type, sections({ type, home, models, facts: own, fields: fields.get(type), classes, isEditing }), own)]
  })
}
/** The row of an object that does not exist yet. The same row is the pattern for all new objects of this type in this graph. */
export const newRow = (type, home, { models, fields, classes, isEditing }) => ({ ...rowOf('', type, sections({ type, home, models, facts: [], fields: fields.get(type), classes, isEditing }), []), isNew: true, home })

/** All columns: the name first, and then the columns that have the most values. */
export function columnsOf(rows) {
  const columns = new Map()
  for (const row of rows) for (const [property, { field }] of row.cells) {
    if (!columns.has(property)) columns.set(property, { property, name: field.name, kind: field.kind, datatype: field.datatype, range: field.range, isRequired: field.isRequired, options: field.options, count: 0 })
    if (field.before.length) columns.get(property).count++
  }
  const isName = ({ name }) => name === 'IdentifiedObject.name'
  return [...columns.values()].sort((a, b) => isName(b) - isName(a) || (b.count > 0) - (a.count > 0) || a.name.localeCompare(b.name, 'en'))
}

/** The text of a cell. A link is an identifier, and more than one link has spaces between the identifiers. */
export const textOf = (field) => field.kind === 'choice' ? localName(field.before[0]?.value ?? '').replace(/^.*\./, '')
  : field.kind === 'property' ? field.before.map((value) => shortOf(field, value.value)).join(' ')
  : field.before.map((value) => value.value).join(' ')

/** The input for the form from the text of a cell, or a text with the problem. */
export function inputOf(text, field, choices = new Map()) {
  if (field.kind === 'fixed') return { problem: 'This page cannot change this property.' }
  if (field.kind === 'link') {
    const items = text.split(/\s+/).filter(Boolean)
    const links = items.map(identifier)
    if (links.includes(null)) return { problem: 'Select an object from the list, or enter its identifier.' }
    return links.length > 1 && !field.isMany ? { problem: 'Only one object is possible.' } : { input: links }
  }
  if (field.kind === 'property') return propertyIn(text, field)
  if (field.kind === 'choice') {
    const wanted = text.trim()
    if (!wanted) return { input: '' }
    const found = (choices.get(field.range) ?? []).find((value) => value === wanted || localName(value) === wanted || localName(value).replace(/^.*\./, '') === wanted)
    return found ? { input: found } : { problem: 'The schema does not contain this value.' }
  }
  const input = field.datatype.endsWith('#boolean') ? text.trim().toLowerCase() : text
  const problem = termsOf(field, input).filter((value) => !field.before.includes(value)).map((value) => problemOf(value.value, field.datatype)).find(Boolean)
  return problem ? { problem } : { input }
}

/**
 * The changes from the texts of the cells.
 *
 * @param texts a map from the object and the property to the new text
 * @return the changes, and the problems for each cell
 */
export function tableChanges(rows, texts, choices) {
  const problems = new Map()
  const changes = rows.flatMap((row) => {
    const entered = new Map()
    for (const [property, { key, field }] of row.cells) {
      const cell = `${row.object} ${property}`
      const text = texts.get(cell)
      if (text === undefined || text === textOf(field)) continue
      const { input, problem } = inputOf(text, field, choices)
      if (problem) problems.set(cell, problem)
      else entered.set(key, input)
    }
    if (row.isNew) return [...formChanges(row.object, row.sections, entered, row.facts), ...identityOf(row.object, row.sections)]
    return entered.size ? formChanges(row.object, row.sections, entered, row.facts).filter((change, i, all) => change.property !== TYPE || all.length > 1) : []
  })
  return { changes, problems }
}

// [impl->dsn~ui-table~6]
/** The inputs that the service did not get: a different cell, or a cell with a newer text. */
export const withoutSent = (texts, sent) => new Map([...texts].filter(([cell, text]) => sent.get(cell) !== text))

// [impl->dsn~ui-csv~6]
/**
 * The lines of a CSV file or of cells from a spreadsheet. The separator is the one of the characters comma, semicolon and tab that the first line contains.
 * A line has the same number as in a spreadsheet, thus an empty line also counts.
 */
export function readLines(text, separator = undefined) {
  const content = text.replace(/^\ufeff/, '')
  const first = content.split(/\r?\n/, 1)[0].replace(/"(?:[^"]|"")*"/g, '')
  const mark = separator ?? ['\t', ';', ','].map((item) => [item, first.split(item).length]).sort((a, b) => b[1] - a[1])[0][0]
  const rows = [[]]
  let cell = ''
  let isQuoted = false
  let isStart = true
  const next = () => { rows.at(-1).push(cell); cell = ''; isStart = true }
  for (let i = 0; i < content.length; i++) {
    const character = content[i]
    if (isQuoted) {
      if (character !== '"') cell += character
      else if (content[i + 1] === '"') { cell += '"'; i++ } else isQuoted = false
    } else if (character === '"' && isStart) { isQuoted = true; isStart = false } else if (character === mark) next()
    else if (character === '\n') { next(); rows.push([]) } else if (character !== '\r' || content[i + 1] !== '\n') { cell += character; isStart = false }
  }
  if (cell || rows.at(-1).length) next()
  return rows.map((cells, i) => ({ line: i + 1, cells })).filter(({ cells }) => cells.length > 1 || cells[0])
}
export const readTable = (text, separator) => readLines(text, separator).map(({ cells }) => cells)

const FORMULA = /^[=+@\t\r]|^-(?![\d.,]*(?:e[+-]?\d+)?$)/i
/** A text that a spreadsheet can execute as a formula gets an apostrophe. The import deletes it again. */
export const writeCell = (value) => `"${(FORMULA.test(value) || /^'+[=+@\t\r-]/.test(value) ? `'${value}` : value).replaceAll('"', '""')}"`
export const readCell = (value) => /^'+[=+@\t\r-]/.test(value) ? value.slice(1) : value

/** The cells that a paste changes. The first cell of the text goes to the selected cell. */
export function pasteCells(text, rows, columns, row, column) {
  const cells = readTable(text.replace(/\r?\n$/, ''), '\t')
  return new Map(cells.flatMap((line, i) => line.flatMap((value, j) => {
    const [target, place] = [rows[row + i], columns[column + j]]
    return target && place && target.cells.get(place.property) && target.cells.get(place.property).field.kind !== 'fixed' ? [[`${target.object} ${place.property}`, readCell(value)]] : []
  })))
}
