import { inGraphs, iri, profileOf } from '@cimnemom/cim'
import { mayChangeProfile } from './access.js'
import { objectForm, sections, withoutEmpty } from './edit.js'
import { optionsFor } from './references.js'
import { mappingsOf, withMappings } from './series.js'
import { TSM } from './seriesnames.js'

/** The targets of time series in the form of their object. Each target has the same fields and the same rules as in its own form. */

const TYPE = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type'
const KINDS = [['numbers', TSM.numberTarget], ['booleans', TSM.booleanTarget]]
/** The sequence of the fields. All others come after them. */
const FIELDS = [TSM.seriesOf, TSM.propertyOf, TSM.profileOf, TSM.rule, TSM.conversion, TSM.share, TSM.unit, TSM.factor, TSM.parts]
const place = ({ property }) => FIELDS.includes(property) ? FIELDS.indexOf(property) : FIELDS.length

/** The stored graphs with a mapping. A place without data is not one of them. */
export const mappingsIn = (models, classes) => [...new Set(mappingsOf(models.filter((item) => !item.isFirst), classes).map(({ data }) => data))]
export const allTargetTypes = (classes) => KINDS.map(([, type]) => type).filter((type) => classes.has(type))
// [impl->dsn~ui-series-form~1]
/** The types of targets that an object can have. It needs a number, or a value with true or false, that a user can enter. */
export function targetTypes(properties, classes, type) {
  const kinds = new Set(optionsFor(properties, classes, type).map(({ kind }) => kind))
  return KINDS.filter(([kind, target]) => kinds.has(kind) && classes.has(target)).map(([, target]) => target)
}

export const targetFactsQuery = (object, graphs) => `SELECT ?graph ?target ?property ?value WHERE {
  ${inGraphs(graphs, `?target ${iri(TSM.objectOf)} ${iri(object)} ; ?property ?value`)}
}`
/** The targets of one object: { object, type, graph, facts }. The member "object" is the identifier of the target. */
export function readTargetFacts(rows) {
  const known = new Set(KINDS.map(([, type]) => type))
  return [...Map.groupBy(rows.filter((row) => row.target?.type === 'uri'), (row) => row.target.value)].map(([object, own]) => {
    const facts = own.map((row) => ({ graph: row.graph.value, property: row.property.value, value: row.value }))
    return { object, type: facts.find(({ property, value }) => property === TYPE && known.has(value.value))?.value.value, graph: facts[0].graph, facts }
  }).filter(({ type }) => type).sort((a, b) => (a.object < b.object ? -1 : 1))
}

/** The statements to delete for a target */
export const removalOf = ({ object, facts }) => facts.map((fact) => ({ ...fact, isAdded: false, subject: object }))

/** The changes of one target before the user enters something */
export const NO_EDIT = { isNew: false, isRemoved: false, entered: new Map() }

// [impl->dsn~ui-series-form~1]
/**
 * The section with the targets of an object.
 * @param object  the identifier of the object, and its type
 * @param home    the stored graph that creates the object. Its authority tells which mapping gets a new target.
 * @param edits   a map from a target to { isNew, isRemoved, entered, type, graph }. The last two members are only for a new target.
 * @param types   the result of targetTypes
 * @param targets the result of readTargetFacts
 * @param fields  the fields of each type of target
 * @param models  the working data, with the places for data that does not exist
 * @returns { isVisible, isLocked, isFirst, profile, graph, types, targets, changes, changed, problemCount }
 *   graph   the mapping for a new target. If it is empty, the selected data has no place for it.
 *   targets the forms, with the members type, graph, section, shown, isNew and isRemoved
 */
export function seriesForm({ object, type, home, edits, types, targets, fields, models, classes }) {
  const all = withMappings(models, classes)
  const authority = models.find(({ data }) => data === home)?.mas
  const mapping = authority && all.find((item) => item.isMapping && item.mas === authority)
  const added = [...edits].filter(([, edit]) => edit.isNew).map(([target, edit]) => ({ object: target, type: edit.type, graph: edit.graph, facts: [] }))
  const list = [...targets, ...added].map((target) => {
    const edit = edits.get(target.object) ?? NO_EDIT
    const own = withoutEmpty(sections({ type: target.type, home: target.graph, models: models.filter(({ data }) => data === target.graph), facts: target.facts, fields: fields.get(target.type), classes, isEditing: true }))
    const form = objectForm({ object: target.object, isNew: edit.isNew, list: own, entered: edit.entered, given: edit.isNew ? [[`${target.graph} ${TSM.objectOf}`, [object]]] : [], facts: target.facts, classes,
      typeOf: (other) => other === object ? type : undefined })
    const [section] = own
    // The object of the target is the object of the page. A second object is an error that the user must see.
    const shown = section.fields.filter((field) => field.name !== 'IdentifiedObject.mRID' && (field.property !== TSM.objectOf || field.before.length > 1)).sort((a, b) => place(a) - place(b))
    return { ...form, type: target.type, graph: target.graph, section, shown, isNew: edit.isNew, isRemoved: edit.isRemoved, ...edit.isRemoved && { changes: removalOf(target), problems: new Map(), missing: [] } }
  })
  const profile = profileOf(mapping?.graph ?? list[0]?.graph ?? '')
  return { isVisible: Boolean(list.length || mapping && types.length), isLocked: !mayChangeProfile(profile), isFirst: Boolean(mapping?.isFirst), profile, graph: mapping?.data ?? '', types, targets: list,
    changes: list.flatMap(({ changes }) => changes), changed: list.filter(({ changes }) => changes.length).length, problemCount: list.reduce((sum, { problems }) => sum + problems.size, 0) }
}
