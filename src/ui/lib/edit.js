import { PREFIXES, iri, localName, profileOf, rank, text } from '@cimnemom/cim'
import { mayChangeProfile } from './access.js'
import { markFields, optionsFor } from './references.js'

/** Functions for the forms: the fields from the schema, the test of the values, and the changes for the store. */

const XSD = 'http://www.w3.org/2001/XMLSchema#'
const TYPE = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type'

/** All properties of the classes in each profile, with the properties of their parents. */
export const fieldsQuery = (types) => `${PREFIXES}
SELECT DISTINCT ?class ?graph ?property ?comment ?multiplicity ?used ?datatype ?primitive ?isPrimitive ?range ?isEnumeration ?isCompound WHERE {
  GRAPH ?graph {
    VALUES ?class { ${types.map(iri).join(' ')} }
    ?class rdfs:subClassOf* ?domain .
    ?property rdfs:domain ?domain ; a rdf:Property .
    OPTIONAL { ?property rdfs:comment ?comment }
    OPTIONAL { ?property cims:multiplicity ?multiplicity }
    OPTIONAL { ?property cims:AssociationUsed ?used }
    OPTIONAL { ?property rdfs:range ?range }
    OPTIONAL { ?property cims:dataType ?datatype .
      BIND(EXISTS { ?datatype cims:stereotype "Primitive" } AS ?isPrimitive)
    }
    OPTIONAL { ?property cims:dataType/^rdfs:domain ?v . ?v cims:dataType ?primitive ; rdfs:label ?vl . FILTER(STR(?vl) = "value") }
    BIND(EXISTS { ?property rdfs:range ?e . ?e cims:stereotype uml:enumeration } AS ?isEnumeration)
    BIND(EXISTS { ?property (rdfs:range|cims:dataType) ?c . ?c cims:stereotype "Compound" } AS ?isCompound)
  }
  FILTER(STRSTARTS(STR(?graph), "cgmes:schema:"))
}`

export const choicesQuery = (enumerations) => `${PREFIXES}
SELECT DISTINCT ?enumeration ?choice WHERE {
  VALUES ?enumeration { ${enumerations.map(iri).join(' ')} }
  GRAPH ?graph { ?choice a ?enumeration }
  FILTER(STRSTARTS(STR(?graph), "cgmes:schema:"))
}`

const DATATYPES = { Boolean: 'boolean', Integer: 'integer', Int: 'int', Long: 'long', Float: 'float', Double: 'double', Decimal: 'decimal', Date: 'date', DateTime: 'dateTime',
  DateTimeStamp: 'dateTimeStamp', Time: 'time', Duration: 'duration', MonthDay: 'gMonthDay', Month: 'gMonth', Day: 'gDay', Year: 'gYear', YearMonth: 'gYearMonth', URI: 'anyURI',
  NonNegativeInteger: 'nonNegativeInteger', PositiveInteger: 'positiveInteger', Base64Binary: 'base64Binary', HexBinary: 'hexBinary' }
/** The datatype of the import. An unknown datatype is a string. */
export const datatypeOf = (name) => XSD + (DATATYPES[name] ?? 'string')

// [impl->dsn~ui-form~2]
/** The fields for each profile. An association that the profile does not use in this direction has no field. */
export function readFields(rows) {
  const profiles = new Map()
  for (const row of rows) {
    if (row.used && row.used.value !== 'Yes') continue
    const profile = profileOf(row.graph.value)
    if (!profiles.has(profile)) profiles.set(profile, new Map())
    const property = row.property.value
    const [, least, most] = /M:(\d+)(?:\.\.(\d+|n))?$/.exec(row.multiplicity?.value ?? '') ?? [null, '0', '1']
    const range = row.range?.value ?? ''
    const isTrue = (name) => row[name]?.value === 'true'
    const kind = isTrue('isCompound') || localName(property) === 'IdentifiedObject.mRID' ? 'fixed' : isTrue('isEnumeration') ? 'choice'
      : row.datatype || range.startsWith(XSD) ? 'value' : range ? 'link' : 'fixed'
    const datatype = kind !== 'value' ? '' : range.startsWith(XSD) ? range : datatypeOf(localName(isTrue('isPrimitive') ? row.datatype.value : row.primitive?.value ?? ''))
    profiles.get(profile).set(property, { property, name: localName(property), kind, datatype, range, isRequired: Number(least) > 0, isMany: (most ?? least) === 'n' || Number(most ?? least) > 1 })
  }
  return profiles
}

/**
 * The fields for each type, from one query for many types. A type does not have the properties that only a different type has.
 * @param properties the properties to which a value can refer, from loadProperties
 */
export function readFieldsOf(rows, classes, types, properties = []) {
  const byClass = Map.groupBy(rows, (row) => row.class.value)
  return new Map(types.map((type) => [type, markFields(readFields(classesOf(classes, type).flatMap((name) => byClass.get(name) ?? [])), classes, type, properties)]))
}

const NUMBER = /^[+-]?(\d+\.?\d*|\.\d+)([eE][+-]?\d+)?$/
const DATE = String.raw`\d{4}-(0[1-9]|1[0-2])-(0[1-9]|[12]\d|3[01])`
const TIME = String.raw`([01]\d|2[0-3]):[0-5]\d:[0-5]\d(\.\d+)?`
const ZONE = String.raw`(Z|[+-]([01]\d|2[0-3]):[0-5]\d)`
const RULES = [
  [/^(float|double)$/, NUMBER, 'Enter a number with a decimal point, for example 1.5.'],
  [/^decimal$/, /^[+-]?(\d+\.?\d*|\.\d+)$/, 'Enter a number with a decimal point, for example 1.5.'],
  [/^(nonNegativeInteger|unsigned\w+)$/, /^\+?\d+$/, 'Enter a whole number that is not negative.'],
  [/^positiveInteger$/, /^\+?0*[1-9]\d*$/, 'Enter a whole number that is more than 0.'],
  [/^(int|integer|long|short|byte)$/, /^[+-]?\d+$/, 'Enter a whole number.'],
  [/^boolean$/, /^(true|false)$/, 'Select true or false.'],
  [/^dateTime(Stamp)?$/, new RegExp(`^${DATE}T${TIME}${ZONE}$`), 'Enter a time with its difference from UTC, for example 2026-12-31T23:00:00Z.'],
  [/^date$/, new RegExp(`^${DATE}${ZONE}?$`), 'Enter a date, for example 2026-12-31.'],
]

/** The text for the user if a value does not agree with the datatype, or an empty text. */
export function problemOf(value, datatype) {
  const name = datatype.slice(XSD.length)
  const rule = RULES.find(([names]) => names.test(name))
  return !rule || rule[1].test(value) ? '' : rule[2]
}

/** The class that a profile uses for an object. SSH uses Equipment for a line, because it has no class for lines. */
export function classIn(classes, type, profile) {
  let level = [type]
  const seen = new Set()
  while (level.length) {
    const found = level.find((item) => classes.get(item)?.get(profile)?.concrete)
    if (found) return found
    level.forEach((item) => seen.add(item))
    level = [...new Set(level.flatMap((item) => [...classes.get(item)?.keys() ?? []].flatMap((each) => classes.parents.get(`${each} ${item}`) ?? [])))].filter((item) => !seen.has(item))
  }
  return ''
}

/** The classes that the profiles use for one object. The properties of a more general class are always also properties of the object. */
export const classesOf = (classes, type) => {
  const profiles = new Set([...classes.values()].flatMap((entries) => [...entries.keys()]))
  return [...new Set([type, ...[...profiles].map((profile) => classIn(classes, type, profile)).filter(Boolean)])]
}

/** The working data that the user can possibly change. An internal profile needs a permission with its name. */
export const changeable = (models) => models.filter((item) => mayChangeProfile(profileOf(item.graph)))
/** The stored graphs in which the user can make an object of the class. */
export const targetsFor = (models, classes, type) => models.filter((item) => rank(classes, type, item.graph) === 0)
/** The graph for a new object, or an empty text if the user must select it. Boundaries and common data are never the first proposal. */
export function defaultTarget(targets) {
  const grids = targets.filter((item) => item.graph.startsWith('cgmes:model:'))
  return grids.length === 1 ? grids[0].data : targets.length === 1 ? targets[0].data : ''
}
/** The classes whose objects the profiles of the context create. */
export const creatable = (models, classes) => [...classes.keys()].filter((type) => targetsFor(models, classes, type).length)
  .sort((a, b) => localName(a).localeCompare(localName(b), 'en'))

const profileWith = (fields, classes, type, graph) => fields.has(profileOf(graph)) ? profileOf(graph)
  : [...classes.get(type) ?? []].find(([profile, entry]) => entry.concrete && !entry.described && fields.has(profile))?.[0] ?? ''

/**
 * The sections of the form. The first one is the graph that creates the object. Each property is in one section only.
 * A section can also be a graph without the object if its profile describes objects of this class.
 *
 * @param models the working data of the context, with the member "data" for the name of the stored graph
 * @param facts  the statements of the object in the form { graph, property, value }, with stored graphs
 * @param isEditing the user changes the data. Internal data without a permission is then only for reading.
 */
export function sections({ type, home, models, facts, fields, classes, isEditing = false }) {
  const authority = models.find((item) => item.data === home)?.mas
  const holds = (graph) => facts.some((fact) => fact.graph === graph)
  const others = models.filter((item) => item.data !== home && (holds(item.data)
    || item.graph.startsWith('cgmes:model:') && item.mas === authority && rank(classes, classIn(classes, type, profileOf(item.graph)), item.graph) === 2))
  const used = new Set([TYPE])
  return [models.find((item) => item.data === home), ...others].filter(Boolean).map((item) => {
    const own = facts.filter((fact) => fact.graph === item.data)
    const known = fields.get(profileWith(fields, classes, type, item.graph)) ?? new Map()
    const names = [...known.keys(), ...own.map((fact) => fact.property)]
    const list = [...new Set(names)].filter((property) => !used.has(property))
    list.forEach((property) => used.add(property))
    const isLocked = isEditing && !mayChangeProfile(profileOf(item.graph))
    return { graph: item.data, profile: profileOf(item.graph), isLocked, isHome: item.data === home, type: holds(item.data) ? '' : item.data === home ? type : classIn(classes, type, profileOf(item.graph)),
      fields: list.map((property) => {
        const before = own.filter((fact) => fact.property === property).map((fact) => fact.value)
        const field = known.get(property) ?? { property, name: localName(property), kind: 'fixed', datatype: '', range: '', isRequired: false, isMany: false }
        // The form shows one text for one value. It does not change more values than it shows.
        return { ...field, before, kind: isLocked || field.kind !== 'link' && before.length > 1 ? 'fixed' : field.kind }
      }).sort((a, b) => a.name.localeCompare(b.name, 'en')) }
  }).filter((section) => section.isHome || (section.isLocked ? holds(section.graph) : section.fields.length))
}

const same = (a, b) => a.type === b.type && a.value === b.value && (a.datatype ?? '') === (b.datatype ?? '') && (a['xml:lang'] ?? '') === (b['xml:lang'] ?? '')
const without = (list, others) => list.filter((value) => !others.some((other) => same(value, other)))
/** What the user entered as RDF terms. A value that did not change keeps its datatype. */
export function termsOf(field, entered) {
  if (field.kind === 'link') return entered.map((value) => ({ type: 'uri', value }))
  const value = field.datatype === `${XSD}string` ? entered : entered.trim()
  if (!value) return []
  if (field.kind === 'choice' || field.kind === 'property') return [{ type: 'uri', value }]
  if (field.before[0]?.value === value) return field.before
  return [{ type: 'literal', value, ...field.datatype !== `${XSD}string` && { datatype: field.datatype }, ...field.before[0]?.['xml:lang'] && { 'xml:lang': field.before[0]['xml:lang'] } }]
}

// [impl->dsn~ui-changed-fields~1]
/** The input of the user is different from the data. */
export const isDifferent = (field, input) => field.kind !== 'fixed' && JSON.stringify([input].flat().filter(Boolean)) !== JSON.stringify(field.before.map(({ value }) => value).filter(Boolean))

// [impl->dsn~ui-form-changes~2]
/**
 * The statements to delete and to add. If a different profile repeats the old value, it gets the new value too.
 *
 * @param entered a map from the graph and the property to the input: a text, or a list of identifiers for links
 */
export function formChanges(object, sectionList, entered, facts) {
  const changes = []
  const locked = new Set(sectionList.filter(({ isLocked }) => isLocked).map(({ graph }) => graph))
  for (const { graph, type, isHome, fields } of sectionList) {
    const own = []
    for (const field of fields) {
      const input = entered.get(`${graph} ${field.property}`)
      if (input === undefined) continue
      const after = termsOf(field, input)
      const [removed, added] = [without(field.before, after), without(after, field.before)]
      for (const place of new Set([graph, ...facts.filter((fact) => !locked.has(fact.graph) && fact.property === field.property && removed.some((value) => same(value, fact.value))).map((fact) => fact.graph)])) {
        const there = facts.filter((fact) => fact.graph === place && fact.property === field.property).map((fact) => fact.value)
        const statement = (isAdded) => (value) => ({ isAdded, graph: place, subject: object, property: field.property, value })
        own.push(...removed.map(statement(false)), ...without(added, place === graph ? [] : there).map(statement(true)))
      }
    }
    if (type && (isHome || own.length)) own.unshift({ isAdded: true, graph, subject: object, property: TYPE, value: { type: 'uri', value: type } })
    changes.push(...own)
  }
  return changes
}

/** The mRID of a new object, or an empty list if the profile has none. */
export const identityOf = (object, [home]) => (home?.fields ?? []).filter((field) => field.name === 'IdentifiedObject.mRID')
  .map((field) => ({ isAdded: true, graph: home.graph, subject: object, property: field.property, value: { type: 'literal', value: object.slice('urn:uuid:'.length) } }))

// [impl->dsn~ui-series-connect~1]
/** The values that a new object already has. The address contains pairs of a property and its value. */
export function readGiven(text) {
  const parts = text.split(' ')
  return Array.from({ length: Math.floor(parts.length / 2) }, (_, i) => ({ property: parts[2 * i], value: parts[2 * i + 1] }))
}
/** The input of the form for these values. A property that the form does not contain has no input. */
export const givenInputs = (given, home) => home ? given.flatMap(({ property, value }) => {
  const field = home.fields.find((item) => item.property === property)
  return field ? [[`${home.graph} ${property}`, field.kind === 'link' ? [value] : value]] : []
}) : []

// [impl->dsn~ui-form~2]
/**
 * What the user entered for one object. The page uses it for the object of the form and for each target of a time series.
 * @param list    the sections of the object
 * @param entered a map from the graph and the property to the input
 * @param given   the inputs that a new object already has, as pairs of a key and an input
 * @param typeOf  the type of an object, or undefined if the context does not contain it
 * @returns { object, list, keyOf, inputOf, problems, missing, changes }
 */
export function objectForm({ object, isNew, list, entered, given = [], facts, classes, typeOf }) {
  const keyOf = (section, field) => `${section.graph} ${field.property}`
  const values = new Map([...given, ...entered])
  const inputOf = (section, field) => values.get(keyOf(section, field)) ?? (field.kind === 'link' ? field.before.map((value) => value.value) : field.before[0]?.value ?? '')
  const problems = new Map(list.flatMap((section) => section.fields.filter((field) => field.kind === 'value' && entered.has(keyOf(section, field)))
    .map((field) => [keyOf(section, field), termsOf(field, inputOf(section, field)).filter((value) => !field.before.includes(value)).map((value) => problemOf(value.value, field.datatype)).find(Boolean) ?? ''])
    .filter(([, message]) => message)))
  // The rules for the data do not know the classes of the objects. Thus only this page can find an incorrect property.
  for (const section of list) for (const field of section.fields) {
    const [value, owner] = [inputOf(section, field), section.fields.find(({ property }) => property === field.of)]
    if (field.kind !== 'property' || !value || !entered.has(keyOf(section, field)) && !(owner && entered.has(keyOf(section, owner)))) continue
    const type = typeOf([owner ? inputOf(section, owner) : ''].flat()[0])
    if (type && !optionsFor(field.options, classes, type).some(({ property }) => property === value)) problems.set(keyOf(section, field), 'Select a different property.')
  }
  const missing = list.filter((section) => section.isHome || !section.type).flatMap((section) => section.fields.filter((field) => field.isRequired && field.kind !== 'fixed' && !inputOf(section, field).length))
  const changes = formChanges(object, list, values, facts)
  if (isNew) changes.push(...identityOf(object, list))
  return { object, list, keyOf, inputOf, problems, missing, changes }
}
/** Without the permission, an empty property has no use. */
export const withoutEmpty = (list) => list.map((section) => section.isLocked ? { ...section, fields: section.fields.filter((field) => field.before.length) } : section)

export const inverse = (changes) => changes.map((change) => ({ ...change, isAdded: !change.isAdded }))

const LOCAL = /^(.*[#/])([A-Za-z_][\w-]*(?:\.[\w-]+)*)$/
/** Short names for the namespaces of properties and datatypes. They make the update of a large table much smaller. */
function shortNames() {
  const prefixes = new Map()
  const names = new Map()
  const short = (value) => {
    if (!names.has(value)) {
      const [, namespace, name] = LOCAL.exec(value) ?? []
      if (namespace && !prefixes.has(namespace)) prefixes.set(namespace, `n${prefixes.size}`)
      names.set(value, namespace ? `${prefixes.get(namespace)}:${name}` : iri(value))
    }
    return names.get(value)
  }
  return { short, prologue: () => [...prefixes].map(([namespace, prefix]) => `PREFIX ${prefix}: ${iri(namespace)}\n`).join('') }
}

/** A literal in SPARQL */
export const literalOf = (value, datatype = iri) => `${text(value.value)}${value['xml:lang'] ? `@${value['xml:lang']}` : value.datatype ? `^^${datatype(value.datatype)}` : ''}`
/** A SPARQL update for the changes. The statements of one object are together. */
export function updateOf(changes) {
  const { short, prologue } = shortNames()
  const term = (value) => value.type === 'uri' ? iri(value.value) : value.type === 'bnode' ? null : literalOf(value, short)
  const block = (isAdded) => {
    const graphs = new Map()
    for (const change of changes) {
      if (change.isAdded !== isAdded) continue
      const value = term(change.value)
      if (!value) throw new Error('The form cannot change a value without an identifier (blank node).')
      if (!graphs.has(change.graph)) graphs.set(change.graph, new Map())
      const objects = graphs.get(change.graph)
      if (!objects.has(change.subject)) objects.set(change.subject, [])
      objects.get(change.subject).push(`${short(change.property)} ${value}`)
    }
    return [...graphs].map(([graph, objects]) => `  GRAPH ${iri(graph)} {\n${[...objects].map(([subject, values]) => `    ${iri(subject)} ${values.join(' ; ')} .\n`).join('')}  }\n`).join('')
  }
  const [deleted, added] = [block(false), block(true)]
  return prologue() + [deleted && `DELETE DATA {\n${deleted}}`, added && `INSERT DATA {\n${added}}`].filter(Boolean).join(' ;\n')
}
