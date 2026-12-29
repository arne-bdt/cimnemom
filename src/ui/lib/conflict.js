import { inverse } from './edit.js'

/** Solve the conflicts of a merge. All functions use the changes of the two sides since the same common commit. */

const TYPE = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type'
const keyOf = (change) => `${change.graph} ${change.subject}`
const statementOf = ({ isAdded, value }) => JSON.stringify([isAdded, value.type, value.value, value.datatype ?? '', value['xml:lang'] ?? ''])
const isDeleted = (changes) => changes.some((c) => c.property === TYPE && !c.isAdded) && !changes.some((c) => c.property === TYPE && c.isAdded)

// [impl->dsn~ui-conflicts~2]
/**
 * The conflicts for each object. If one side deleted the object, the user selects one side for the complete object.
 * This includes all graphs in which this side deleted it, also graphs without a conflict. Otherwise, a study could keep the values of one time without
 * their object. If nobody deleted the object, the user selects one side for each property.
 */
export function readConflicts(conflicts, mine, theirs) {
  const objects = new Map()
  const others = []
  const [ours, their] = [mine, theirs].map((changes) => Map.groupBy(changes, keyOf))
  /** The graphs in which one side deleted an object */
  const graphsOf = [ours, their].map((all) => Map.groupBy([...all].filter(([, changes]) => isDeleted(changes)).map(([, [{ graph, subject }]]) => ({ graph, subject })), ({ subject }) => subject))
  const deletions = new Set()
  for (const { graph, subject, predicate } of conflicts) {
    if (!subject || !predicate || !/^cgmes:(model|boundary|common):/.test(graph)) {
      others.push(graph)
      continue
    }
    const key = `${graph} ${subject}`
    const [own, other] = [ours.get(key) ?? [], their.get(key) ?? []]
    const deletedBy = isDeleted(own) ? 'mine' : isDeleted(other) ? 'theirs' : ''
    if (deletedBy) {
      const name = `${deletedBy} ${subject}`
      if (!deletions.has(name)) {
        deletions.add(name)
        const graphs = graphsOf[deletedBy === 'mine' ? 0 : 1].get(subject).map((item) => item.graph).sort()
        const all = (side) => graphs.flatMap((item) => side.get(`${item} ${subject}`) ?? [])
        objects.set(key, { key, graph, graphs, iri: subject, mine: all(ours), theirs: all(their), deletedBy, properties: [] })
      }
      continue
    }
    if (!objects.has(key)) objects.set(key, { key, graph, graphs: [graph], iri: subject, mine: own, theirs: other, deletedBy, properties: [] })
    const object = objects.get(key)
    const values = (changes, isAdded) => changes.filter((change) => change.property === predicate && change.isAdded === isAdded).map((change) => change.value)
    object.properties.push({ key: `${key} ${predicate}`, property: predicate, before: values([...object.mine, ...object.theirs], false).filter((value, i, list) => list.findIndex((other) => other.value === value.value) === i),
      mine: values(object.mine, true), theirs: values(object.theirs, true) })
  }
  return { objects: [...objects.values()], others: [...new Set(others)] }
}

/** The questions that the user must answer. */
export const questions = (objects) => objects.flatMap((object) => object.deletedBy ? [object.key] : object.properties.map(({ key }) => key))

/**
 * The two changes around a merge of the other side. The first one gives the objects the content of the other side, thus the merge has no
 * conflict. The second one brings back the changes of the user, but not the properties for which the user selected the other side.
 */
export function resolution(objects, answers) {
  const first = []
  const second = []
  for (const object of objects) {
    const [mine, theirs] = [object.mine, object.theirs].map((changes) => new Map(changes.map((change) => [`${change.graph} ${change.property} ${statementOf(change)}`, change])))
    const back = [...mine].filter(([key]) => !theirs.has(key)).map(([, change]) => change)
    const take = [...theirs].filter(([key]) => !mine.has(key)).map(([, change]) => change)
    const step = [...inverse(back), ...take]
    first.push(...step)
    const changedByMe = new Set(object.mine.map(({ property }) => property))
    const isMine = (property) => object.deletedBy ? answers[object.key] === 'mine'
      : changedByMe.has(property) && answers[`${object.key} ${property}`] !== 'theirs'
    second.push(...inverse(step).filter(({ property }) => isMine(property)))
  }
  return { first, second }
}
