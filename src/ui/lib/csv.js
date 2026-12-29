import { localName, withSubclasses } from '@cimnemom/cim'
import { counted, readable } from './names.js'
import { identifier } from './objects.js'
import { readCell, readLines, tableChanges, textOf, writeCell } from './table.js'

/** CSV files with the objects of one type: the export, and the import with new, changed and deleted objects. */

// [impl->dsn~ui-csv~5]
const [IDENTIFIER, ACTION, TYPE, DELETE] = ['Identifier', 'Action', 'Type', 'delete']
/** The first cell of a line with the units. The import ignores this line. */
const UNIT = 'Unit'
/** The start of the name of a column that only helps the reader. The import ignores the column. */
const NAME_OF = 'Name of '
const MOST_PROBLEMS = 20
/** Spreadsheets translate these values. */
const BOOLEANS = new Map([['wahr', 'true'], ['falsch', 'false']])

const isReal = (datatype) => /#(float|double|decimal)$/.test(datatype)
const same = (a, b) => a.trim().toLowerCase() === b.trim().toLowerCase()

/**
 * The text of a file.
 * @param rows     without rows, the file only has the first line and the units
 * @param unitOf   gives the unit of a column. Without this function, the file has no line with units.
 * @param nameOf   gives the name of an object. With this function, each column with links has a second one with the names.
 * @param hasTypes the file has a column with the type of each object
 * @param hasComma numbers have a decimal comma, and the separator is a semicolon
 */
export function writeCsv(rows, columns, { unitOf = null, nameOf = null, hasTypes = false, hasComma = false } = {}) {
  const numberOf = (text, datatype) => hasComma && isReal(datatype) ? text.replace('.', ',') : text
  const cellsOf = (row) => columns.flatMap(({ property, kind }) => {
    const field = row.cells.get(property)?.field
    const text = field ? numberOf(textOf(field), field.datatype) : ''
    return kind === 'link' && nameOf ? [text, field?.before.map(({ value }) => nameOf(value)).join(', ') ?? ''] : [text]
  })
  const line = (first, type, cells) => [first, '', ...hasTypes ? [type] : [], ...cells]
  const lines = [[IDENTIFIER, ACTION, ...hasTypes ? [TYPE] : [], ...columns.flatMap(({ name, kind }) => kind === 'link' && nameOf ? [name, `${NAME_OF}${name}`] : [name])],
    ...unitOf ? [line(UNIT, '', columns.flatMap((column) => column.kind === 'link' && nameOf ? ['', ''] : [unitOf(column)]))] : [],
    ...rows.map((row) => line(row.object, localName(row.type), cellsOf(row)))]
  return `\ufeff${lines.map((cells) => cells.map(writeCell).join(hasComma ? ';' : ',')).join('\r\n')}\r\n`
}

/** The columns of a file for the first objects: the name, the necessary properties, and then all others. */
export const emptyColumns = (columns) => {
  const placeOf = ({ name, isRequired }) => name === 'IdentifiedObject.name' ? 0 : isRequired ? 1 : 2
  return columns.filter(({ kind }) => kind !== 'fixed').sort((a, b) => placeOf(a) - placeOf(b))
}
/** The usual columns of an export. The mRID is almost always the same as the identifier, and then it is not necessary. */
export const usedColumns = (rows, columns) => columns.filter(({ count, name, property }) => count && !(name === 'IdentifiedObject.mRID'
  && rows.every(({ object, cells }) => { const text = cells.has(property) ? textOf(cells.get(property).field) : ''; return !text || `urn:uuid:${text}` === object })))

/** The text of a file. Many spreadsheets write a different encoding, and then names with special characters would become incorrect. */
export function decode(bytes) {
  try {
    return new TextDecoder('utf-8', { fatal: true }).decode(bytes)
  } catch {
    throw new Error('The file does not use the encoding UTF-8. In Excel, select the file type "CSV UTF-8" to save it.')
  }
}

/** Errors with their line and their column, in the sequence of the file */
export function describe(problems) {
  const texts = problems.toSorted((a, b) => a.line - b.line).map(({ line, column, text }) => `Line ${line}${column ? `, column "${column}"` : ''}: ${text}`)
  return texts.length > MOST_PROBLEMS ? [...texts.slice(0, MOST_PROBLEMS), `and ${counted(texts.length - MOST_PROBLEMS, 'more problem')}`] : texts
}

/**
 * The first step of the import: the lines with their objects. The object of a new line is an empty text.
 * @returns { head, lines, problems }
 */
export function readFile(text, most = Infinity) {
  const [head, ...content] = readLines(text)
  if (!head || !same(head.cells[0], IDENTIFIER)) return { head: [], lines: [], problems: [{ line: 1, column: '', text: `The first column must have the name "${IDENTIFIER}".` }] }
  const filled = (same(content[0]?.cells[0] ?? '', UNIT) ? content.slice(1) : content).filter(({ cells }) => cells.some((cell) => cell.trim()))
  if (filled.length > most) return { head: [], lines: [], problems: [{ line: filled[most].line, column: '', text: `A file can contain at most ${counted(most, 'object')}. Use more than one file, or import CIMXML.` }] }
  const problems = []
  const seen = new Set()
  const lines = filled.flatMap(({ line, cells }) => {
    const entered = cells[0].trim()
    const object = entered && identifier(entered)
    if (object === null) problems.push({ line, column: IDENTIFIER, text: `"${entered}" is not an identifier. Leave the cell empty to make a new object.` })
    else if (object && seen.has(object)) problems.push({ line, column: IDENTIFIER, text: 'A line before this one has the same identifier.' })
    else {
      seen.add(object)
      return [{ line, object, cells }]
    }
    return []
  })
  return { head: head.cells, lines, problems }
}

/** What each column of the file means. The import ignores a column without a name if it is empty. */
function columnsIn(file, columns, problems) {
  const found = file.head.map((entered, index) => {
    const name = entered.trim()
    if (!index || name.startsWith(NAME_OF)) return null
    if (same(name, ACTION)) return { index, name: ACTION }
    if (same(name, TYPE)) return { index, name: TYPE }
    const column = columns.find((item) => item.name === name || item.property === name)
    if (column) return { index, name: column.name, property: column.property }
    if (name) problems.push({ line: 1, column: name, text: 'The objects of this type have no such property.' })
    else if (file.lines.some(({ cells }) => cells[index]?.trim())) problems.push({ line: 1, column: '', text: `The column ${index + 1} has values, but no name.` })
    return null
  }).filter(Boolean)
  const names = new Set()
  for (const { name } of found) {
    if (names.has(name)) problems.push({ line: 1, column: name, text: 'Two columns have this name.' })
    names.add(name)
  }
  return found
}

/**
 * The second step: what the file wants for each object.
 * @param rows       the rows of the objects that exist
 * @param patterns   a map from each type that a user can make to its row without values
 * @param type       the type of the table. It is the type of a new object if its cell is empty.
 * @param columns    the columns of the rows and the patterns
 * @param newIdentifier gives a new identifier
 * @returns { entries, problems } with { line, row, isDeleted, cells: { property, name, text } } for each entry
 */
export function readEntries(file, { rows, patterns, type, columns, newIdentifier }) {
  const problems = [...file.problems]
  if (!file.head.length) return { entries: [], problems }
  const places = columnsIn(file, columns, problems)
  const [action, kind] = [ACTION, TYPE].map((name) => places.find((place) => place.name === name && !place.property))
  const known = new Map(rows.map((row) => [row.object, row]))
  const types = [...patterns.keys()]
  const typeIn = (text) => types.find((item) => [item, localName(item), readable(item)].some((name) => same(name, text)))
  const choice = types.length > 5 ? 'Enter the name of a type that this table can contain.' : `Enter one of these types: ${types.map(localName).join(', ')}.`
  const entries = file.lines.flatMap(({ line, object, cells }) => {
    const textAt = (place) => place && cells[place.index] !== undefined ? readCell(cells[place.index]) : ''
    const add = (column, text) => { problems.push({ line, column, text }); return [] }
    const wanted = textAt(action).trim()
    if (wanted && !same(wanted, DELETE)) return add(ACTION, `Only the word "${DELETE}" is possible.`)
    if (wanted && !object) return add(IDENTIFIER, 'To delete an object, enter its identifier.')
    const row = object ? known.get(object) : null
    if (object && !row) return add(IDENTIFIER, `This context has no ${localName(type)} with the identifier ${object}.`)
    if (wanted) return [{ line, row, isDeleted: true, cells: [] }]
    const entered = textAt(kind).trim()
    const typeOf = entered ? typeIn(entered) : patterns.has(type) ? type : ''
    if (row && entered && typeOf !== row.type) return add(TYPE, `The type of an object cannot change. This object is a ${localName(row.type)}.`)
    if (!row && !typeOf) return add(TYPE, choice)
    // A line that is too short does not delete values.
    const own = places.filter(({ property, index }) => property && cells[index] !== undefined).map((place) => ({ property: place.property, name: place.name, text: textAt(place) }))
    return [{ line, row: row ?? { ...patterns.get(typeOf), object: newIdentifier() }, isDeleted: false, cells: own }]
  })
  return { entries, problems }
}

const isLinkText = (text) => text.split(/\s+/).filter(Boolean).every(identifier)
/** The texts that are possibly the names of objects: in the cells with links, and the names of the new objects. */
export function namesIn(entries) {
  const names = new Set()
  for (const { row, cells } of entries) for (const { property, name, text } of cells) {
    const field = row.cells.get(property)?.field
    if (field?.kind === 'link' && text !== textOf(field) && !isLinkText(text) || row.isNew && name === 'IdentifiedObject.name' && text) names.add(text.trim())
  }
  return [...names]
}

/** The text of a cell in the form that the table uses, or the reason why this is not possible. */
function cleanText(text, field, { named, allowedFor, hasComma }) {
  if (field.kind === 'link' && text !== textOf(field) && !isLinkText(text)) {
    const allowed = allowedFor(field.range)
    const found = (named.get(text.trim()) ?? []).filter((item) => allowed.has(item.type))
    if (found.length === 1) return { text: found[0].iri }
    return { problem: found.length ? `${counted(found.length, 'object')} have the name "${text.trim()}". Enter the identifier.` : `No ${localName(field.range)} has the name "${text.trim()}".` }
  }
  if (field.kind !== 'value') return { text }
  if (field.datatype.endsWith('#boolean')) return { text: BOOLEANS.get(text.trim().toLowerCase()) ?? text }
  let entered = text
  if (isReal(field.datatype)) {
    if (hasComma && text.includes('.')) return { problem: 'The number has a point. Write a decimal comma, for example 1,5, and no separators for thousands.' }
    if (!hasComma && text.includes(',')) return { problem: 'The number has a comma. Write 1.5, or select "Decimal comma" for this file.' }
    entered = text.replace(',', '.')
    if (entered.trim() && (entered.includes(',') || !Number.isFinite(Number(entered)))) return { problem: `"${text.trim()}" is not a number. Write for example ${hasComma ? '1,5' : '1.5'}.` }
  }
  // A spreadsheet writes 1 for 1.0. This is not a change.
  const [old] = field.before
  return { text: isReal(field.datatype) && old && entered.trim() && Number(old.value) === Number(entered) ? textOf(field) : entered }
}

/**
 * The third step: the changes, the problems, and the numbers for the preview.
 * @param named   the objects for each name: a map from the name to { iri, type }
 * @param choices the values of each enumeration
 * @param fields  the result of readFields for each type
 * @param results the names of the results that a deletion does not change
 * @returns { changes, problems, counts, missing }. The member "missing" has the necessary properties without a value, with the number of new objects.
 */
export function planOf(entries, { classes, fields, named, choices, hasComma, results = new Set() }) {
  const ranges = new Map()
  const allowedFor = (range) => ranges.get(range) ?? ranges.set(range, new Set(withSubclasses(classes, range))).get(range)
  const problems = []
  const texts = new Map()
  const places = new Map()
  const missing = new Map()
  let values = 0
  for (const { line, row, isDeleted, cells } of entries) {
    if (isDeleted) continue
    for (const { property, name, text } of cells) {
      const field = row.cells.get(property)?.field
      const add = (problem) => problems.push({ line, column: name, text: problem })
      if (!field) {
        const profile = [...fields.get(row.type) ?? []].find(([, properties]) => properties.has(property))?.[0]
        if (text.trim()) add(profile ? `The data of this object has no model of the profile ${profile}, which contains this property.` : `An object of the type ${localName(row.type)} has no such property.`)
      } else if (field.kind === 'fixed' && row.isNew && text.trim()) add('Leave this cell empty for a new object. The page cannot set this property.')
      else {
        const result = cleanText(text, field, { named, allowedFor, hasComma })
        if (result.problem) add(result.problem)
        else {
          const cell = `${row.object} ${property}`
          texts.set(cell, result.text)
          places.set(cell, { line, column: name })
          if (field.before.length && !result.text.trim() && textOf(field).trim()) values += field.before.length
        }
      }
    }
    if (row.isNew) for (const { property, isRequired, kind } of row.sections[0].fields) if (isRequired && kind !== 'fixed' && !texts.get(`${row.object} ${property}`)?.trim()) missing.set(property, (missing.get(property) ?? 0) + 1)
  }
  const deleted = entries.filter(({ isDeleted }) => isDeleted)
  const kept = entries.filter(({ isDeleted }) => !isDeleted).map(({ row }) => row)
  const found = tableChanges(kept, texts, choices)
  for (const [cell, text] of found.problems) problems.push({ ...places.get(cell), text })
  // All values of the object disappear, as with the button in the form.
  const removals = deleted.flatMap(({ line, row }) => {
    const facts = row.facts.filter(({ graph }) => !results.has(graph))
    if (!facts.length) problems.push({ line, column: ACTION, text: 'Only results of calculations contain this object. The deletion does not change them.' })
    return facts.map((fact) => ({ ...fact, isAdded: false, subject: row.object }))
  })
  const changes = [...removals, ...found.changes]
  const added = kept.filter(({ isNew }) => isNew).length
  const changed = new Set(found.changes.map(({ subject }) => subject)).size - added
  return { changes, problems, missing, counts: { added, changed, deleted: deleted.length, equal: kept.length - added - changed, values } }
}

/**
 * The new objects that possibly exist: an object has the same type, the same name and the same links.
 * @param rows the rows of the objects with these names
 */
export function alikeIn(entries, rows, options) {
  const nameOf = (row) => [...row.cells.values()].find(({ field }) => field.name === 'IdentifiedObject.name')?.field.before[0]?.value
  const known = Map.groupBy(rows, (row) => `${row.type} ${nameOf(row)}`)
  const ranges = new Map()
  const allowedFor = (range) => ranges.get(range) ?? ranges.set(range, new Set(withSubclasses(options.classes, range))).get(range)
  return entries.filter(({ row, cells }) => {
    const name = cells.find((cell) => cell.name === 'IdentifiedObject.name')?.text.trim()
    if (!row.isNew || !name) return false
    const links = cells.filter(({ property, text }) => text.trim() && row.cells.get(property)?.field.kind === 'link')
      .map(({ property, text }) => [property, (cleanText(text, row.cells.get(property).field, { ...options, allowedFor }).text ?? '').split(/\s+/).map((item) => identifier(item) ?? item)])
    return (known.get(`${row.type} ${name}`) ?? []).some((other) => links.every(([property, targets]) => {
      const present = other.cells.get(property)?.field.before.map(({ value }) => value) ?? []
      return targets.every((target) => present.includes(target))
    }))
  }).length
}

/** The new lines of a file have no identifiers. Thus a second import makes the same objects again. */
export const warningFor = ({ alike, isKnown }) => isKnown ? 'You imported this file before, for the same branch. Its new objects then exist two times.'
  : alike ? `${counted(alike, 'new object')} possibly ${alike === 1 ? 'exists' : 'exist'}: an object of the same type has the same name and the same links. Did you import this file before?` : ''

/** The new objects are not in the data that the page read. The table with the changes gets their names from the file. */
export function withNewObjects(result, entries) {
  const added = new Map(entries.filter(({ row }) => row.isNew).map(({ row, cells }) => [row.object, { iri: row.object, type: row.type, graph: row.home, isPlanned: true,
    name: cells.find((cell) => cell.name === 'IdentifiedObject.name')?.text.trim() ?? '' }]))
  return { ...result, names: new Map([...result.names, ...added]), objects: result.objects.map((object) => {
    const own = added.get(object.iri)
    return own ? { ...object, name: own.name, type: own.type, home: own.graph, isPlanned: true } : object
  }) }
}

const MEMORY = 'cimnemom.csv-files'
const COMMA = 'cimnemom.decimal-comma'
/** A short number for a text. It only finds the same file again, thus it needs no protection against an attack. */
function sumOf(text) {
  let [a, b] = [0xdeadbeef, 0x41c6ce57]
  for (let i = 0; i < text.length; i++) {
    a = Math.imul(a ^ text.charCodeAt(i), 2654435761)
    b = Math.imul(b ^ text.charCodeAt(i), 1597334677)
  }
  return `${text.length}-${(a >>> 0).toString(36)}-${(b >>> 0).toString(36)}`
}
const readMemory = (storage) => { try { const list = JSON.parse(storage.getItem(MEMORY)); return Array.isArray(list) ? list : [] } catch { return [] } }
const keyOf = (place, text) => `${place} ${sumOf(text)}`
/** @param place the dataset and the branch */
export const isKnownFile = (place, text, storage = sessionStorage) => readMemory(storage).includes(keyOf(place, text))
export function rememberFile(place, text, storage = sessionStorage) {
  try { storage.setItem(MEMORY, JSON.stringify([...readMemory(storage), keyOf(place, text)].slice(-100))) } catch { /* Only the warning is then absent. */ }
}
/** The browser keeps the choice, because it depends on the spreadsheet of this computer. */
export const readComma = (storage = localStorage) => storage.getItem(COMMA) === 'true'
export function writeComma(hasComma, storage = localStorage) {
  try { storage.setItem(COMMA, String(hasComma)) } catch { /* The choice applies until the page loads again. */ }
}
