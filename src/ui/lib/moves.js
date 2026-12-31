import { localName, withSubclasses } from '@cimnemom/cim'
import { ask, change, query, read } from './api.js'
import { limits } from './limits.js'
import { identifier, namesQuery, readObjects, readSearch, searchQuery } from './objects.js'
import { openContext } from './view.js'
import { isSamePlace, keyOfPlace, nameOfPlace, readPlace, readStored, writeStored } from './cut.svelte.js'
import { showAuthority, versionParameters } from './model.js'
import { BORDER, PAGE, listOf, problemText } from './movetexts.js'
import { readable } from './names.js'
import { dataText, placeOf } from './places.js'

/** The preview of a move, the answers of the user, and the move itself. The service calculates everything. */

const UUID = 'urn:uuid:'
// [impl->dsn~ui-move-preview~3]
/** The address contains the places and the objects. Thus a user can send it to a colleague. */
export const addressOf = ({ from, objects }, to) => ({ view: 'move', from: keyOfPlace(from), to: keyOfPlace(to), objects: objects.map(({ iri }) => iri.startsWith(UUID) ? iri.slice(UUID.length) : iri).join(' ') })
export function readMove({ from, to, objects }) {
  const list = [...new Set(objects.split(/\s+/).filter(Boolean).map((item) => item.includes(':') ? item : UUID + item))]
  return { from: readPlace(from), to: readPlace(to), objects: list }
}

/** The answers and the other decisions of the user. They stay in this window until the move is ready. */
export const NO_CHOICES = { answers: {}, without: [], alone: [], times: 'LATER', border: { boundary: '', option: '' } }
const keyOfMove = (dataset, { from, to, objects }) => `cimnemom.move ${dataset} ${from} ${to} ${objects}`
export const readChoices = (dataset, selection, storage) => ({ ...NO_CHOICES, ...readStored(keyOfMove(dataset, selection), storage) })
export const writeChoices = (dataset, selection, choices, storage) => writeStored(keyOfMove(dataset, selection), choices, storage)
export const hasChoices = ({ answers, without, alone, times, border }) => Boolean(Object.keys(answers).length || without.length || alone.length || times !== 'LATER' || border.boundary || border.option || border.isNew)

// [impl->dsn~ui-move-border~2]
/** A boundary point is not useful for a line that already goes to a boundary, or whose two ends move. */
export const isBorderPossible = ({ border, isInside }) => !border && !isInside
/** The end of a line that stays, if its node can become the boundary point */
export const farEnd = ({ ends }, { id }) => ends?.find((end) => end.question && end.question !== id)
export const nearEnd = ({ ends }) => ends?.find(({ isMoved }) => isMoved)
/** Test if the user selected the other end of a line for the boundary point. */
export const isFar = ({ answers }, item, question) => { const end = farEnd(item, question); return Boolean(end) && item.answer === 'MOVE' && answers[end.question]?.objects[end.object]?.answer === 'BORDER' }
/** A new decision about a line also ends the decision about its other end. */
function withoutFar(answers, question, items) {
  const next = { ...answers }
  for (const end of items.map((item) => farEnd(item, question)).filter(Boolean)) {
    if (next[end.question]?.objects[end.object]?.answer !== 'BORDER') continue
    const { [end.object]: _, ...objects } = next[end.question].objects
    next[end.question] = { ...next[end.question], objects }
  }
  return next
}
/** Move a line, and make the boundary point at its other end. */
export function answerFar(choices, question, item) {
  const end = farEnd(item, question)
  return answerOne(answerOne(choices, question, item, 'MOVE'), { id: end.question }, { object: end.object }, 'BORDER')
}
/** The page needs the fields for a boundary if a new point is in the move, or if the user wants one. */
export const usesBorder = ({ answers }, preview) => preview.borderPoints.length > 0 || Object.values(answers).some(({ all, objects }) => [all, ...Object.values(objects).map(({ answer }) => answer)].includes('BORDER'))
/** The user wants a new boundary, but it has no correct name. The service would then use the usual boundary. */
export const lacksName = ({ border }) => Boolean(border.isNew) && !border.boundary
/** The user wants a new point, but the service does not know in which boundary. */
export const needsBoundary = ({ answers, border }, { id, isAnswered }, { boundaries }) => (lacksName({ border }) || !isAnswered && !border.boundary && !boundaries.some(({ isUsual }) => isUsual)) && usesBorder({ answers: { [id]: answers[id] ?? { objects: {} } } }, { borderPoints: [] })
/** The service refuses such a name of a new boundary. */
export const boundaryProblem = (name, taken) => !name ? '' : !/^[a-z][a-z\d+.-]*:[^\s<>"{}|\\^`]+$/i.test(name) ? BORDER.noAddress : taken.some((mas) => showAuthority(mas) === showAuthority(name)) ? BORDER.isTaken : ''
/** The choice after the user wrote a name for the new boundary. An incorrect name must not keep the name before it. */
export const withName = (border, text, taken) => {
  const name = String(text ?? '').trim()
  return { ...border, isNew: true, name, boundary: boundaryProblem(name, taken) ? '' : name }
}
/** Each remark one time. If it is not about all points, it names them. */
export function remarksOf(points) {
  const notes = Map.groupBy(points.flatMap((point) => [...point.isNew ? [BORDER.isNew] : [], ...point.notes].map((note) => ({ note, name: nameOfPoint(point) }))), ({ note }) => note)
  return [...notes].map(([note, items]) => BORDER.remark(note, items.length === points.length ? [] : items.map(({ name }) => name)))
}
/** All new objects in groups by type. The columns are their properties. An identifier is not a useful column. The numbers that are different come first, and the equal values last. */
export function createdOf(points) {
  const rows = points.flatMap((point) => point.created.map((item) => ({ ...item, point, values: item.values.filter(({ value }) => value !== item.name && !item.object.endsWith(value)) })))
  // The service has no fixed sequence. With a new answer, the groups must not change their position.
  return [...Map.groupBy(rows, ({ type }) => type)].sort(([a], [b]) => collator.compare(a, b)).map(([type, objects]) => {
    const columns = [...Map.groupBy(objects.flatMap(({ values }) => values), ({ property, profile }) => `${profile} ${property}`).values()].map((values) => {
      const isEqual = new Set(values.map(({ value }) => value)).size === 1
      return { property: values[0].property, profile: values[0].profile, order: isEqual ? 2 : values.every(({ value }) => value !== '' && Number.isFinite(Number(value))) ? 0 : 1 }
    })
    return { type, objects, columns: columns.sort((a, b) => a.order - b.order).map(({ property, profile }) => ({ property, profile })) }
  })
}
/** The name of a point is the name of its lines. The node often has only a technical name. */
export const nameOfPoint = ({ node, boundary, created }) => created.find(({ mas, name, isCopy }) => mas === boundary && name && !isCopy)?.name ?? (node.name || localName(node.object))

// [impl->dsn~ui-move-questions~4]
/** An object cannot stay and move. The newer decision of the user applies. */
const withoutMoved = ({ without }, answer, moved) => answer === 'MOVE' ? without.filter(({ object }) => !moved.includes(object)) : without
/** One answer for all objects of a question. It replaces the answers for single objects. */
export function answerAll(choices, question, answer) {
  const { id, objects } = question
  // The other lines of the question move.
  const own = answer === 'BORDER' ? Object.fromEntries(objects.filter((item) => !isBorderPossible(item)).map(({ object }) => [object, { answer: 'MOVE' }])) : {}
  const moved = answer === 'MOVE' ? objects.map(({ object }) => object) : Object.keys(own)
  return { ...choices, without: withoutMoved(choices, 'MOVE', moved), answers: { ...withoutFar(choices.answers, question, objects), [id]: { all: answer, objects: own } } }
}
/** @param use the object of the target for the answer USE */
export function answerOne(choices, question, item, answer, use = undefined) {
  const [answers, { id }, { object }] = [withoutFar(choices.answers, question, [item]), question, item]
  const known = answers[id] ?? { objects: {} }
  return { ...choices, without: withoutMoved(choices, answer, [object]), answers: { ...answers, [id]: { ...known, objects: { ...known.objects, [object]: use ? { answer, use } : { answer } } } } }
}

/** The body for the preview and for the move */
export const requestOf = ({ from, to, objects }, { answers, without, alone, times, border = NO_CHOICES.border }) => ({
  from, to, times, without: without.map(({ object }) => object),
  objects: objects.map((object) => to.kind === 'grid' && alone.includes(object) ? { object, parts: false } : { object }),
  answers: Object.entries(answers).flatMap(([question, { all, objects: own }]) => [...all ? [{ question, answer: all }] : [], ...Object.entries(own).map(([object, answer]) => ({ question, object, ...answer }))])
    // One node can be in only one boundary, thus the user selects one boundary for all new points.
    .map((answer) => answer.answer !== 'BORDER' ? answer : { ...answer, ...border.boundary ? { boundary: border.boundary } : {}, ...border.option ? { option: border.option } : {} }),
})

/** The branch and the time of a selection. The service does not accept the other parameters of a context. */
const parametersOf = ({ at, scenarioTime }) => new URLSearchParams([...versionParameters(at), ...scenarioTime ? [['scenarioTime', scenarioTime]] : []])
export const readTargets = (base, at, signal) => read(`${base}/moves/targets?${parametersOf({ at, scenarioTime: '' })}`, signal)
export const readPreview = (base, selection, request, signal) => ask(`${base}/moves/preview?${parametersOf(selection)}`, request, signal)
/** Move the objects in one commit. If the data is newer than the preview, the service refuses it. */
export const move = (base, selection, request, { expected, message }) => change(`${base}/moves?${parametersOf(selection)}`, { type: 'application/json', body: JSON.stringify(request), expected, message })

// [impl->dsn~ui-move-cut~2]
/** The targets in groups, without the present place. The title of the group tells the kind. A user who can only read a place can also see the preview for it. */
export function targetsOf(targets, from) {
  const others = targets.filter(({ place }) => !isSamePlace(place, from)).map(({ place, creating }) => ({ key: keyOfPlace(place), kind: place.kind, mas: place.mas, name: showAuthority(place.mas), canMove: creating.length > 0 }))
  return ['grid', 'boundary', 'common'].map((kind) => ({ kind, targets: others.filter((target) => target.kind === kind) })).filter(({ targets: list }) => list.length)
}
/** If the user sees only the data of one other authority, this one is the target. */
export function usualTarget(groups, selection) {
  const wanted = groups.flatMap(({ targets }) => targets).filter((target) => target.kind === 'grid' && selection.mas.includes(target.mas))
  return selection.mas.length === 1 && wanted.length === 1 ? wanted[0].key : ''
}

const collator = new Intl.Collator('en', { numeric: true, sensitivity: 'base' })
/** The objects that move, in groups by type. The largest group is first. */
export const typesOf = (objects) => [...Map.groupBy(objects, ({ type }) => type ?? '')].map(([type, list]) => ({ type, objects: list.toSorted((a, b) => collator.compare(a.name ?? '', b.name ?? '')) }))
  .sort((a, b) => b.objects.length - a.objects.length || collator.compare(a.type, b.type))

/** The statements for each profile. For more than one time, the numbers are the sum. */
export function amountsOf(statements) {
  const groups = new Map()
  for (const { profile, objects, statements: count, equal, replaced, isNew } of statements) {
    if (!groups.has(profile)) groups.set(profile, { profile, objects: 0, count: 0, equal: 0, replaced: 0, isNew: false })
    const group = groups.get(profile)
    group.objects = Math.max(group.objects, objects)
    group.count += count
    group.equal += equal
    group.replaced += replaced
    group.isNew ||= isNew
  }
  return [...groups.values()].sort((a, b) => b.count - a.count)
}

/** The object of the target that surely is the same. Only this object replaces an object without a decision about the single object. */
export const sureProposal = ({ proposals }) => proposals?.find(({ isSure }) => isSure)?.object
/** The question with the newest answers of the user. The page shows them until the service sends the next preview. */
export function withAnswers(question, own) {
  if (!own) return question
  const objects = question.objects.map((item) => {
    const answer = own.objects[item.object] ?? (own.all ? { answer: own.all } : null)
    if (!answer) return item
    const use = answer.answer === 'USE' ? answer.use ?? sureProposal(item) : undefined
    return { ...item, answer: answer.answer === 'USE' && !use ? undefined : answer.answer, use }
  })
  // The list can contain only some of the objects. The others need the answer for all objects.
  return { ...question, objects, isAnswered: objects.every(({ answer }) => answer) && (question.count === objects.length || Boolean(own.all)) }
}

/** A question keeps its position after an answer. New questions come after the old ones. */
export function inOrder(questions, order) {
  for (const { id } of questions) if (!order.includes(id)) order.push(id)
  return questions.toSorted((a, b) => order.indexOf(a.id) - order.indexOf(b.id))
}
/** The decision for all objects of a question, or an empty text if they are different */
export function commonAnswer({ objects }) {
  // The answer for a boundary point does not apply to each line.
  const lines = objects.filter((item) => item.answer !== 'MOVE' || isBorderPossible(item))
  const answers = new Set((lines.some(({ answer }) => answer === 'BORDER') ? lines : objects).map(({ answer }) => answer ?? ''))
  return answers.size === 1 ? [...answers][0] : ''
}
/** The number of the objects in the list without a decision */
export const undecidedCount = ({ objects }) => objects.filter(({ answer }) => !answer).length
/** Only this question is about the container of a node. The boundary needs a line for it. */
export const needsContainer = ({ questions }, to) => to.kind === 'boundary' && questions.some(({ kind, property }) => kind === 'TO_STAYING' && localName(property) === 'ConnectivityNode.ConnectivityNodeContainer')
export const openCount = ({ questions }) => questions.filter(({ isAnswered }) => !isAnswered).length

/** "http://iec.ch/TC57/ns/CIM/CoreEquipment-EU/3.0" becomes "CoreEquipment-EU 3.0". */
const profileName = (name) => /^\w+$/.test(name) ? name : name.replace(/\/$/, '').split('/').slice(-2).join(' ')
/** A grid can use its own data, the boundaries and the common data. A boundary and common data can use only themselves and common data. */
const canUse = (to, { kind, mas }) => isSamePlace(to, { kind, mas }) || kind === 'common' || to.kind === 'grid' && kind === 'boundary'
/**
 * Search for an object that can replace an object that stays.
 * @param range the general class of the possible objects
 */
export async function findReplacement(data, selection, { to, range }, text) {
  const { report, classes } = await openContext(data, { ...selection, mas: [] })
  const kinds = new Map(data.entries.map((entry) => [entry.data.data, entry.kind]))
  const graphs = report.models.filter((item) => item.mas && !item.result && canUse(to, { kind: kinds.get(item.data), mas: item.mas })).map((item) => item.data)
  if (!graphs.length) return { objects: [], isComplete: true }
  const [version, types, most] = [new URLSearchParams(versionParameters(selection.at)), withSubclasses(classes, range), limits().maxFound]
  const iri = identifier(text)
  if (iri) return { objects: [...readObjects(await query(data.base, version, namesQuery([iri], graphs, classes)), classes).values()].filter(({ type }) => types.includes(type)), isComplete: true }
  return readSearch(await query(data.base, version, searchQuery(text, graphs, classes, types, most)), classes, most)
}

/** The reasons why a move is not possible, each one time. Equal reasons for many times are one line. */
export function problemsOf({ problems, objects }, entries) {
  const names = new Map(objects.map(({ object, name }) => [object, name || localName(object)]))
  const nameFor = { SCHEMA: profileName, USED: (name) => names.get(name) ?? name, NO_DATA: (name) => name, PROFILE: readable }
  return [...new Set(problems.map(({ kind, text, graph, operations, names: own }) => problemText(kind, { data: graph ? dataText(placeOf(graph, entries)) : '', operations: operations ?? [], names: (own ?? []).map(nameFor[kind] ?? String) }, text)))]
}

// [impl->dsn~ui-move-commit~2]
/** For example "Move NORTH with 139 more objects from example.org/a to example.org/b" */
export function messageOf(selected, count, { from, to }) {
  return PAGE.message(selected.map(({ name, object }) => name || localName(object)), count - selected.length, nameOfPlace(from), nameOfPlace(to))
}
const MOVE = /^Move .+ from .+ to .+$/
export const isMove = ({ message }) => MOVE.test(message ?? '')
/** The steps of a temporary branch that are moves and that no other step undid, the newest one first */
export function movesIn(steps) {
  const undone = new Set(steps.map(({ reverts }) => reverts).filter(Boolean))
  return steps.filter((step) => isMove(step) && !step.reverts && !undone.has(step.id))
}
const LAST = 'cimnemom.moved'
/** The objects that the user selected for the last move, for the page after it. The commit itself does not tell them. */
export const rememberMoved = (moved, storage) => writeStored(LAST, moved, storage)
export function readMoved(commit, storage) {
  const moved = readStored(LAST, storage)
  return moved?.commit === commit ? moved : null
}

// [impl->dsn~ui-move-open-links~1]
/** The links between some objects and the objects of a place that the data cannot use. The service finds them in the data of this version. */
export const readOpenLinks = (base, selection, objects, signal) => ask(`${base}/moves/links?${parametersOf(selection)}`, { objects }, signal)
/** The objects that a table of changes shows as moved, each one time */
export const movedObjects = (objects) => [...new Set(objects.filter(({ state }) => state === 'moved').map(({ iri }) => iri))]
export const namesOf = (objects) => listOf(objects.map(({ name, object, iri }) => name || localName(object ?? iri)))
