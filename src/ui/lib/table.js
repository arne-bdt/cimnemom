import { formChanges, problemOf, sections, termsOf } from './edit.js'
import { inGraphs, iri, localName } from '@cimnemom/cim'
import { identifier } from './objects.js'

/** Functions for tables with many objects of one type, and for CSV files. */

const TYPE = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type'
export const MAX_ROWS = 5000
export const BLOCK = 200

export const manyFactsQuery = (objects, graphs) => `SELECT ?object ?graph ?property ?value WHERE {
  VALUES ?object { ${objects.map(iri).join(' ')} }
  ${inGraphs(graphs, '?object ?property ?value')}
}`

// [impl->dsn~ui-table~3]
/**
 * One row for each object. A row has the same sections as the form of this object, thus the two pages change the same graphs.
 *
 * @param types the type and its subtypes
 * @param homes the stored graphs whose profile creates objects of this type
 */
export function readRows(rows, { objects, types, homes, models, fields, classes }) {
  const facts = new Map(objects.map((object) => [object, []]))
  for (const row of rows) facts.get(row.object.value)?.push({ graph: row.graph.value, property: row.property.value, value: row.value })
  return objects.flatMap((object) => {
    const own = facts.get(object)
    const place = own.find((fact) => fact.property === TYPE && types.includes(fact.value.value) && homes.includes(fact.graph))
    if (!place) return []
    const [home, type] = [place.graph, place.value.value]
    const list = sections({ type, home, models, facts: own, fields, classes })
    return [{ object, type, facts: own, sections: list, cells: new Map(list.flatMap((section) => section.fields.map((field) => [field.property, { key: `${section.graph} ${field.property}`, field }]))) }]
  })
}

/** All columns: the name first, and then the columns that have the most values. */
export function columnsOf(rows) {
  const columns = new Map()
  for (const row of rows) for (const [property, { field }] of row.cells) {
    if (!columns.has(property)) columns.set(property, { property, name: field.name, kind: field.kind, datatype: field.datatype, range: field.range, count: 0 })
    if (field.before.length) columns.get(property).count++
  }
  const isName = ({ name }) => name === 'IdentifiedObject.name'
  return [...columns.values()].sort((a, b) => isName(b) - isName(a) || (b.count > 0) - (a.count > 0) || a.name.localeCompare(b.name, 'en'))
}

/** The text of a cell. A link is an identifier, and more than one link has spaces between the identifiers. */
export const textOf = (field) => field.kind === 'choice' ? localName(field.before[0]?.value ?? '').replace(/^.*\./, '')
  : field.kind === 'link' ? field.before.map((value) => value.value).join(' ') : field.before.map((value) => value.value).join(' ')

/** The input for the form from the text of a cell, or a text with the problem. */
export function inputOf(text, field, choices = new Map()) {
  if (field.kind === 'fixed') return { problem: 'This page cannot change this property.' }
  if (field.kind === 'link') {
    const items = text.split(/\s+/).filter(Boolean)
    const links = items.map(identifier)
    if (links.includes(null)) return { problem: 'Select an object from the list, or enter its identifier.' }
    return links.length > 1 && !field.isMany ? { problem: 'Only one object is possible.' } : { input: links }
  }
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
    return entered.size ? formChanges(row.object, row.sections, entered, row.facts).filter((change, i, all) => change.property !== TYPE || all.length > 1) : []
  })
  return { changes, problems }
}

// [impl->dsn~ui-csv~2]
/** Read a table from a CSV file or from a spreadsheet. The separator is the one of the characters comma, semicolon and tab that the first line contains. */
export function readTable(text, separator = undefined) {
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
  return rows.filter((row) => row.length > 1 || row[0])
}

const FORMULA = /^[=+@\t\r]|^-(?![\d.,]*(?:e[+-]?\d+)?$)/i
/** A text that a spreadsheet can execute as a formula gets an apostrophe. The import deletes it again. */
export const writeCell = (value) => `"${(FORMULA.test(value) || /^'+[=+@\t\r-]/.test(value) ? `'${value}` : value).replaceAll('"', '""')}"`
const readCell = (value) => /^'+[=+@\t\r-]/.test(value) ? value.slice(1) : value

/** The first cell of a line with the units. The import ignores this line. */
const UNIT = 'Unit'
/** @param unitOf gives the unit of a column. Without this function, the file has no line with units. */
export const writeTable = (rows, columns, unitOf = null) => `\ufeff${[['Identifier', ...columns.map(({ name }) => name)], ...unitOf ? [[UNIT, ...columns.map(unitOf)]] : [],
  ...rows.map((row) => [row.object, ...columns.map(({ property }) => row.cells.has(property) ? textOf(row.cells.get(property).field) : '')])]
  .map((row) => row.map(writeCell).join(',')).join('\r\n')}\r\n`

/** The text of a file. Many spreadsheets write a different encoding, and then names with special characters would become incorrect. */
export function decode(bytes) {
  try {
    return new TextDecoder('utf-8', { fatal: true }).decode(bytes)
  } catch {
    throw new Error('The file does not use the encoding UTF-8. In Excel, select the file type "CSV UTF-8" to save it.')
  }
}

/** The objects and the new texts of a CSV file. The first column has the identifiers, and the first line has the names of the properties. */
export function readCsv(text, columns) {
  const [head = [], ...content] = readTable(text)
  const lines = content[0]?.[0]?.trim() === UNIT ? content.slice(1) : content
  if (head[0]?.trim().toLowerCase() !== 'identifier') return { problems: ['The first column must have the name "Identifier".'], objects: [], texts: new Map() }
  const problems = []
  /** The number of the first line with an object. */
  const first = 2 + content.length - lines.length
  const properties = head.slice(1).map((name) => {
    const found = columns.find((column) => column.name === name.trim() || column.property === name.trim())
    if (!found) problems.push(`The objects of this type have no property "${name}".`)
    return found?.property
  })
  if (new Set(properties).size < properties.length && !problems.length) problems.push('Two columns have the same name.')
  if (lines.length > MAX_ROWS) problems.push(`The file has more than ${MAX_ROWS} lines.`)
  const objects = new Set()
  const texts = new Map()
  for (const [i, line] of lines.entries()) {
    const object = identifier(line[0] ?? '')
    if (!object) problems.push(`Line ${i + first} has no identifier.`)
    else if (objects.has(object)) problems.push(`Line ${i + first} has the same identifier as a line before it.`)
    else {
      objects.add(object)
      // A line that is too short does not delete values.
      properties.forEach((property, column) => { if (line[column + 1] !== undefined) texts.set(`${object} ${property}`, readCell(line[column + 1])) })
    }
  }
  return { problems: problems.length > 20 ? [...problems.slice(0, 20), `and ${problems.length - 20} more problems`] : problems, objects: [...objects], texts }
}

/** The cells that a paste changes. The first cell of the text goes to the selected cell. */
export function pasteCells(text, rows, columns, row, column) {
  const cells = readTable(text.replace(/\r?\n$/, ''), '\t')
  return new Map(cells.flatMap((line, i) => line.flatMap((value, j) => {
    const [target, place] = [rows[row + i], columns[column + j]]
    return target && place && target.cells.get(place.property) && target.cells.get(place.property).field.kind !== 'fixed' ? [[`${target.object} ${place.property}`, readCell(value)]] : []
  })))
}
