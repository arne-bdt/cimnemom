import { ask, read } from './api.js'
import { functionText } from './calculations.js'
import { afterText, conditionsOf, readWorkflows, saveWorkflow, stepsOf, taskText } from './workflows.js'

/**
 * The draft of a workflow in the editor. The draft is the JSON object of the definition, and each function gives a new object with only its own change.
 * Thus a member that the form does not know stays. The service examines the draft, thus this file does not contain the rules.
 */

// [impl->dsn~ui-workflow-editor~1]
const isObject = (value) => Boolean(value) && typeof value === 'object' && !Array.isArray(value)
const listOf = (value) => Array.isArray(value) ? value : []
const textOf = (value) => typeof value === 'string' ? value : ''
/** The members with a new value. Without a value, the member disappears. */
export const withMembers = (object, change) => Object.fromEntries(Object.entries({ ...object, ...change }).filter(([, value]) => value !== undefined))
const orNothing = (list) => list.length ? list : undefined

export const COPY = 'service/COPY'
export const VALIDATE = 'service/VALIDATE'
export const NEW_STUDY = 'NEW_STUDY'
export const newWorkflow = (type, names) => ({ format: 1, name: freeName('New workflow', names, 'workflow'), title: 'New workflow', appliesTo: type, triggers: [{ type: 'MANUAL' }], steps: [] })
/** A copy has its own name. Thus the original does not change. */
export const copyOf = (definition, names) => { const title = `Copy of ${textOf(definition.title) || definition.name}`; return { ...definition, name: freeName(title, names, 'workflow'), title } }

const NAME_LENGTH = 40
/**
 * A name for programs from a text for persons, that is not one of the given names
 * @param usual the name for a text without letters
 */
export function freeName(title, names, usual = 'step') {
  const plain = title.normalize('NFD').replace(/\p{M}/gu, '').toLowerCase().replaceAll('ß', 'ss').replace(/[^a-z0-9]+/g, '-').replace(/^[^a-z]+/, '')
  const cut = (length) => (plain || usual).slice(0, length).replace(/-+$/, '')
  let name = cut(NAME_LENGTH)
  for (let number = 2; names.includes(name); number++) name = `${cut(NAME_LENGTH - `-${number}`.length)}-${number}`
  return name
}

// The steps for the pages

/** A step without a usable identifier gets its number. The service uses the same text in its problems. */
function keysOf(steps) {
  const keys = new Map()
  steps.forEach((step, index) => {
    if (!isObject(step)) return
    let key = textOf(step.id) || `number ${index + 1}`
    if (keys.has(key)) key = `number ${index + 1}`
    while (keys.has(key)) key += '\''
    keys.set(key, index)
  })
  return keys
}
/** The steps in a form that no error in the definition can break. "own" is the step in the definition. */
export function viewOf(definition) {
  const steps = listOf(definition?.steps)
  return [...keysOf(steps)].map(([key, index]) => {
    const own = steps[index]
    return {
      id: key, own, title: textOf(own.title) || `Step ${index + 1} without a title`, task: textOf(own.task),
      after: listOf(own.after).filter((item) => isObject(item) && textOf(item.step)),
      answers: listOf(own.answers).filter(isObject).map(({ name, title, remark }) => ({ name: textOf(name), title: textOf(title) || textOf(name) || 'Answer without a title', remark: remark === true })),
    }
  })
}
/** All steps that wait for this one, also through other steps, and the step itself. */
export function stepsAfter(steps, id) {
  const found = new Set([id])
  for (let size = 0; size !== found.size;) {
    size = found.size
    for (const step of steps) if (step.after.some((item) => found.has(item.step))) found.add(step.id)
  }
  return found
}
/** The steps for the drawing. A loop has no place in a picture. Thus its last arrow is absent, and the service tells the problem. */
export function forDiagram(steps) {
  const known = new Map(steps.map((step) => [step.id, { ...step, after: [] }]))
  /** Test if a way goes from the first step to the other one. */
  const hasWay = (from, to, seen = new Set()) => from === to || !seen.has(to) && Boolean(seen.add(to)) && known.get(to).after.some((item) => hasWay(from, item.step, seen))
  for (const step of steps) {
    const own = known.get(step.id)
    for (const item of step.after) if (known.has(item.step) && !own.after.some((other) => other.step === item.step) && !hasWay(step.id, item.step)) own.after.push(item)
  }
  return [...known.values()]
}

// Changes of steps

const indexOf = (definition, id) => keysOf(listOf(definition.steps)).get(id)
const withSteps = (definition, steps) => ({ ...definition, steps })
const mapSteps = (definition, change) => withSteps(definition, listOf(definition.steps).map((step, index) => isObject(step) ? change(step, index) : step))
export function changeStep(definition, id, change) {
  const place = indexOf(definition, id)
  return mapSteps(definition, (step, index) => index === place ? withMembers(step, change) : step)
}
/** The other steps keep their conditions on this step. */
export function renameStep(definition, id, name) {
  const place = indexOf(definition, id)
  const isKnown = listOf(definition.steps)[place]?.id === id
  return mapSteps(definition, (step, index) => {
    const own = index === place ? { ...step, id: name } : step
    return isKnown && listOf(own.after).some((item) => item?.step === id) ? { ...own, after: own.after.map((item) => item?.step === id ? { ...item, step: name } : item) } : own
  })
}
/** The steps before a step, with the position of each one in its list. The form changes one of them and keeps the others. */
export const conditionsIn = (step) => listOf(step.own.after).map((item, index) => ({ item, index })).filter(({ item }) => isObject(item))
export const changeCondition = (definition, id, place, change) => changeStep(definition, id, { after: listOf(listOf(definition.steps)[indexOf(definition, id)]?.after).map((item, index) => index === place ? withMembers(item, change) : item) })
export const removeCondition = (definition, id, place) => changeStep(definition, id, { after: orNothing(listOf(listOf(definition.steps)[indexOf(definition, id)]?.after).filter((_, index) => index !== place)) })
export const addCondition = (definition, id, before) => changeStep(definition, id, { after: [...listOf(listOf(definition.steps)[indexOf(definition, id)]?.after), { step: before }] })
/** Why the user cannot draw this arrow, or an empty text */
export function reasonAgainstWay(steps, from, to) {
  if (steps.find((step) => step.id === to)?.after.some((item) => item.step === from)) return 'This connection exists.'
  return stepsAfter(steps, to).has(from) ? 'The step would wait for itself.' : ''
}

/** The usual conditions have the same words as the diagram. Checks have their answers in the place of "successful". */
export const STARTS = [['done', 'if it is successful'], ['both', 'also with errors'], ['failed', 'only if it fails']]
const onOf = ({ on }) => on === undefined ? ['done'] : listOf(on)
export const startOf = (item) => { const on = onOf(item); return on.includes('failed') ? on.includes('done') ? 'both' : 'failed' : 'done' }
/** "done" is the usual value, thus the definition does not need it. */
export const onFor = (start) => ({ done: undefined, both: ['done', 'failed'], failed: ['failed'] })[start]
/** The answers of a check with their choice. An answer that the check does not have stays visible. */
export function choicesOf(item, before) {
  const on = onOf(item)
  const names = before.answers.map(({ name }) => name)
  return [...before.answers.length ? before.answers.map(({ name, title }) => ({ name, title, isChosen: on.includes('done') || on.includes(name) })) : [{ name: 'done', title: 'It is successful', isChosen: on.includes('done') }],
    ...on.filter((name) => typeof name === 'string' && !['done', 'failed', ...names].includes(name)).map((name) => ({ name, title: `${name} (not an answer of this step)`, isChosen: true })),
    { name: 'failed', title: before.answers.length ? 'The check itself fails' : 'It fails', isChosen: on.includes('failed') }]
}
/** The value of "on" after the user selected or removed one answer. "done" means each answer, also a later one. */
export function onAfter(item, before, name, isChosen) {
  const chosen = choicesOf(item, before).filter((choice) => choice.name === name ? isChosen : choice.isChosen).map((choice) => choice.name)
  const isAll = before.answers.length > 0 && before.answers.every((answer) => chosen.includes(answer.name))
  const on = isAll ? ['done', ...chosen.filter((other) => !before.answers.some((answer) => answer.name === other))] : chosen
  return on.length === 1 && on[0] === 'done' ? undefined : on
}

/** Test if the usual three choices are sufficient for a condition. */
export const isPlain = (item, before) => !before?.answers.length && onOf(item).every((name) => ['done', 'failed'].includes(name)) && onOf(item).length > 0
const changeOwn = (definition, id, change) => changeStep(definition, id, change(listOf(definition.steps)[indexOf(definition, id)]))
export const addAnswer = (definition, id) => changeOwn(definition, id, ({ answers }) => ({ answers: [...listOf(answers), { name: freeName('answer', listOf(answers).map((answer) => answer?.name)), title: 'New answer' }] }))
export const removeAnswer = (definition, id, name) => changeOwn(definition, id, ({ answers }) => ({ answers: listOf(answers).filter((answer) => answer?.name !== name) }))
/** The steps after the check keep their conditions if the answer gets a different name. */
export function changeAnswer(definition, id, place, change) {
  const old = listOf(definition.steps)[indexOf(definition, id)].answers.filter(isObject)[place]
  const next = changeOwn(definition, id, ({ answers }) => ({ answers: answers.map((answer) => answer === old ? withMembers(answer, change) : answer) }))
  if (change.name === undefined || !old.name) return next
  return mapSteps(next, (step) => listOf(step.after).some((item) => item?.step === id && listOf(item.on).includes(old.name))
    ? { ...step, after: step.after.map((item) => item?.step === id && Array.isArray(item.on) ? { ...item, on: item.on.map((name) => name === old.name ? change.name : name) } : item) } : step)
}

const inputName = (value) => isObject(value) && Object.keys(value).length === 1 ? textOf(value.input) : ''
/** The input that supplies a value at the start, or null for a constant */
export const inputOf = (definition, value) => { const name = inputName(value); return name ? listOf(definition.inputs).find((input) => input?.name === name) ?? { name } : null }
const valuesIn = (step) => [step.authorities, step.resultAuthority, ...isObject(step.parameters) ? Object.values(step.parameters) : []]
const usedInputs = (definition) => new Set(listOf(definition.steps).filter(isObject).flatMap(valuesIn).map(inputName).filter(Boolean))
/** An input that lost its last use would still ask a question at the start. An input that nobody used before is not the work of this change. */
function withoutLostInputs(before, after) {
  const [old, now] = [usedInputs(before), usedInputs(after)]
  const inputs = listOf(after.inputs).filter((input) => !old.has(input?.name) || now.has(input.name))
  return inputs.length === listOf(after.inputs).length ? after : withMembers(after, { inputs: orNothing(inputs) })
}
/** Set a value of a step that can come from an input. */
export const setValue = (definition, id, change) => withoutLostInputs(definition, changeStep(definition, id, change))
const QUESTIONS = { resultAuthority: ['authority', 'Authority of the result', 'TEXT'], authorities: ['authorities', 'Authorities', 'AUTHORITIES'] }
/** The user enters the value at the start of each run. Steps with the same question share one input. */
export function askAtStart(definition, id, member) {
  const [start, title, type] = QUESTIONS[member]
  const inputs = listOf(definition.inputs)
  const used = new Set(listOf(definition.steps).map((step) => inputName(step?.[member])).filter(Boolean))
  const own = inputs.find((input) => used.has(input?.name) && input.type === type)
  if (own) return changeStep(definition, id, { [member]: { input: own.name } })
  const name = freeName(start, inputs.map((input) => input?.name))
  return changeStep({ ...definition, inputs: [...inputs, { name, title, type }] }, id, { [member]: { input: name } })
}
export const renameQuestion = (definition, name, title) => ({ ...definition, inputs: listOf(definition.inputs).map((input) => input?.name === name ? { ...input, title } : input) })

// New steps

/** The places for a new step: the end, after the selected step, and between it and each next step. Each one is { key, text, after, before }. */
export function placesFor(steps, selected) {
  const chosen = steps.find((step) => step.id === selected)
  const last = steps.findLast((step) => !steps.some((other) => other.after.some((item) => item.step === step.id))) ?? steps.at(-1)
  const next = chosen ? steps.filter((step) => step.after.some((item) => item.step === chosen.id)) : []
  return [
    ...next.map((step) => ({ key: keyOfPlace(chosen.id, step.id), text: `between "${chosen.title}" and "${step.title}"`, after: chosen.id, before: step.id })),
    ...chosen && (next.length || chosen !== last) ? [{ key: keyOfPlace(chosen.id), text: `after "${chosen.title}"${next.length ? ', at the same time as the next step' : ''}`, after: chosen.id, before: '' }] : [],
    { key: '', text: 'at the end', after: last?.id ?? '', before: '' },
  ]
}
export const keyOfPlace = (after, before = '') => JSON.stringify([after, before])
/** A step usually belongs to the way of the selected one. Thus the first place is between it and its next step. */
export const usualPlace = (places) => places[0]

/**
 * @param place { after, before }: the steps around the new one, or empty texts
 * @param step  the new step without its identifier and its conditions
 * @returns the definition, and the identifier of the new step
 */
export function addStep(definition, place, step) {
  const steps = listOf(definition.steps)
  const id = freeName(step.title, steps.map((item) => item?.id))
  const index = indexOf(definition, place.after)
  const { id: _, title, task, ...others } = step
  let own = { id, title, task, ...place.after ? { after: [{ step: place.after }] } : {}, ...others }
  const all = steps.map((item, number) => {
    if (!place.before || number !== indexOf(definition, place.before)) return item
    // The new step takes the condition, and the next step waits only for the new one.
    own = { ...own, after: item.after.filter((entry) => entry?.step === place.after).slice(0, 1) }
    return { ...item, after: item.after.map((entry) => entry?.step === place.after ? { step: id } : entry) }
  })
  return { definition: withSteps(definition, index === undefined ? [...all, own] : all.toSpliced(index + 1, 0, own)), id }
}
/** The steps after it then wait for the steps before it. */
export function removeStep(definition, id) {
  const index = indexOf(definition, id)
  const removed = listOf(definition.steps)[index]
  const before = listOf(removed.after).filter((item) => isObject(item) && item.step !== id)
  const steps = listOf(definition.steps).flatMap((step, number) => {
    if (number === index) return []
    if (!isObject(step) || !listOf(step.after).some((item) => item?.step === id)) return [step]
    const others = step.after.filter((item) => item?.step !== id)
    return [withMembers(step, { after: orNothing([...others, ...before.filter((item) => item.step !== step.id && !others.some((other) => other?.step === item.step))]) })]
  })
  const next = withoutLostInputs(definition, withSteps(definition, steps))
  // The copy and the start with a new study belong together.
  return removed.task === COPY ? { ...next, triggers: listOf(next.triggers).filter((trigger) => trigger?.type !== NEW_STUDY) } : next
}

// The workflow

export const hasTrigger = (definition, type) => listOf(definition.triggers).some((trigger) => trigger?.type === type)
export const setTrigger = (definition, type, isOn) => ({ ...definition, triggers: isOn ? [...listOf(definition.triggers), { type }] : listOf(definition.triggers).filter((trigger) => trigger?.type !== type) })
/** A new study starts with the copy. Thus one choice of the user changes the trigger and the first step together. */
export function setNewStudy(definition, isOn) {
  const steps = listOf(definition.steps)
  const copy = steps.find((step) => step?.task === COPY)
  if (!isOn) return setTrigger(copy ? removeStep(definition, copy.id) : definition, NEW_STUDY, false)
  const next = hasTrigger(definition, NEW_STUDY) ? definition : setTrigger(definition, NEW_STUDY, true)
  if (copy) return next
  const id = freeName('copy', steps.map((step) => step?.id))
  return withSteps(next, [{ id, title: 'Copy the master data', task: COPY }, ...steps.map((step) => isObject(step) && !listOf(step.after).length ? { ...step, after: [{ step: id }] } : step)])
}

// Tasks

const functionOf = (task) => task.slice(task.indexOf('/') + 1)
const isService = (task) => task.startsWith('service/')
/** What the service tells about a task, or null for an unknown one */
export const factsOf = (options, task) => options.tasks.find(({ name }) => name === (isService(task) ? task : `MODULE/${functionOf(task)}`)) ?? null
/** The form shows a member if the task uses it, or if the definition contains it. Thus the user can always see and delete an incorrect one. */
export const usesMember = (options, step, member) => Boolean(factsOf(options, step.task)?.members.includes(member)) || step.own[member] !== undefined
const textOfTask = (task, module) => functionOf(task) === 'CHECK' && module.title ? `Check: ${module.title} (${module.name})` : taskText(task)
/** All tasks that the service and the modules offer for a type of dataset, as { task, name, text }. "name" is the same for all modules with this function. */
export function tasksFor(options, modules, type) {
  const possible = options.tasks.filter(({ types }) => !options.tasks.some((task) => task.types.includes(type)) || types.includes(type))
  return possible.flatMap(({ name }) => isService(name) ? [{ task: name, name: taskText(name), text: taskText(name) }]
    : modules.filter((module) => module.functions?.includes(functionOf(name))).map((module) => ({ task: `${module.name}/${functionOf(name)}`, name: functionText(functionOf(name)), text: textOfTask(`${module.name}/${functionOf(name)}`, module), ...functionOf(name) === 'CHECK' && module.title && { title: module.title } })))
}
/** One button for each function. The user can select a different module in the form. The copy comes with the choice "a new study". */
export const buttonsFor = (tasks) => tasks.filter(({ task, name }, index) => task !== COPY && tasks.findIndex((other) => other.name === name) === index)
/** The names of the modules that do not answer. Nobody knows their functions now. */
export const silentModules = (modules) => modules.filter(({ available }) => !available).map(({ name }) => name)
export const readOptions = async (base, signal) => {
  const [options, modules] = await Promise.all([read(`${base}/workflows/options`, signal), read('/modules', signal)])
  return { options, modules }
}

/** The service names the members of the JSON text. The form has labels for them. */
const LABELS = { attempts: 'attempts', pause: 'pause', timeLimit: 'time limit', title: 'title', name: 'short name', id: 'short name', after: 'steps before it', on: 'start condition', answers: 'answers', authorities: 'authorities', resultAuthority: 'authority of the result', require: 'scenario times that must have a solution', parameters: 'parameters' }
export const textForForm = (text) => text.replace(/\b(member|parameter) (\w+)/g, (all, kind, name) => LABELS[name] ? `value "${LABELS[name]}"` : name === 'ruleSet' ? 'value "rule set"' : all)
  .replace(/\bPT?\d[\dDTHMS.]*/g, (time) => { const last = time.endsWith('.') ? '.' : ''; return durationText(last ? time.slice(0, -1) : time) + last })
  .replace(/\bidentifier\b/g, 'short name')

/** The answers of a check have names that only its module knows. A different workflow with the same check contains them. */
export function knownAnswers(workflows, task) {
  const step = workflows.flatMap(stepsOf).find((item) => item.task === task && listOf(item.answers).length)
  return step?.answers
}
/** What a new step needs, thus it is complete without more work if this is possible. */
export function stepFor(chosen, { titles, ruleSets, workflows }) {
  const { task } = chosen
  let title = usualTitle(chosen)
  for (let number = 2; titles.includes(title); number++) title = `${usualTitle(chosen)} ${number}`
  const answers = functionOf(task) === 'CHECK' ? knownAnswers(workflows, task) : undefined
  const ruleSet = task === VALIDATE ? (ruleSets.find((item) => item.name === 'profiles') ?? ruleSets[0])?.name : undefined
  return withMembers({ title, task }, { parameters: ruleSet && { ruleSet }, answers })
}
/** All checks have the same function. Thus the title of the module tells more. */
const usualTitle = (chosen) => chosen?.title ?? chosen?.name
/** A different task. Members that the new task does not use disappear, but not those of a module with the same function. */
export function changeTask(definition, step, task, { options, workflows, tasks }) {
  const [old, next] = [factsOf(options, step.task), factsOf(options, task)]
  const lost = (old?.members ?? []).filter((member) => !next?.members.includes(member))
  const change = { ...Object.fromEntries(lost.map((member) => [member, undefined])), task }
  // Each task has its own parameters, and each module has its own answers.
  if (functionOf(step.task) !== functionOf(task) || functionOf(task) === 'CHECK') change.parameters = undefined
  if (functionOf(task) === 'CHECK') change.answers = knownAnswers(workflows, task)
  // A title that the user did not change belongs to the task.
  const [before, after] = [step.task, task].map((name) => usualTitle(tasks.find((item) => item.task === name)))
  if (step.own.title === before && after) change.title = after
  return setValue(definition, step.id, change)
}

/** A parameter of a module is a text in the form. In the definition, it is a number or a truth value, if this does not change the text. */
export function parameterFor({ type }, text) {
  if (type === 'BOOLEAN') return text === 'true'
  return ['NUMBER', 'INTEGER'].includes(type) && `${Number(text)}` === text ? Number(text) : text
}
/** The parameters in three groups: those of the form, those that the user enters at the start, and those that the module does not know. */
export function parametersOf(definition, step, module) {
  const own = isObject(step.own.parameters) ? step.own.parameters : {}
  const parameters = (module?.parameters ?? []).filter((item) => !item.function || item.function === functionOf(step.task))
  const names = parameters.map(({ name }) => name)
  const isFixed = (name) => own[name] === undefined || typeof own[name] !== 'object'
  const others = Object.entries(own).filter(([name]) => !names.includes(name) || !isFixed(name))
  return {
    form: module && { ...module, parameters: parameters.filter(({ name }) => isFixed(name)) },
    values: Object.fromEntries(parameters.map(({ name, initial }) => [name, own[name] === undefined ? initial : `${own[name]}`])),
    others: others.map(([name, value]) => ({ name, title: parameters.find((item) => item.name === name)?.title ?? name, input: inputOf(definition, value), text: typeof value === 'object' ? JSON.stringify(value) : `${value}` })),
  }
}
export function setParameters(definition, step, { form, values }, next) {
  const changed = form.parameters.filter(({ name }) => next[name] !== values[name])
  const parameters = withMembers(isObject(step.own.parameters) ? step.own.parameters : {}, Object.fromEntries(changed.map((item) => [item.name, next[item.name] === item.initial ? undefined : parameterFor(item, next[item.name])])))
  return setValue(definition, step.id, { parameters: Object.keys(parameters).length ? parameters : undefined })
}
export function removeParameter(definition, step, name) {
  const parameters = withMembers(step.own.parameters, { [name]: undefined })
  return setValue(definition, step.id, { parameters: Object.keys(parameters).length ? parameters : undefined })
}

// Times

const UNITS = [['d', 'D', 'd|days?'], ['h', 'H', 'h|hours?'], ['min', 'M', 'm|min|minutes?'], ['s', 'S', 's|sec|seconds?']]
const DURATION = /^P(?:(\d+)D)?(?:T(?:(\d+)H)?(?:(\d+)M)?(?:(\d+(?:\.\d+)?)S)?)?$/
/** PT1M becomes "1 min". A text that is no such time stays. */
export function durationText(value) {
  const [, ...parts] = DURATION.exec(value) ?? []
  return parts.flatMap((part, index) => part ? [`${part} ${UNITS[index][0]}`] : []).join(' ') || (typeof value === 'string' ? value : value === undefined ? '' : JSON.stringify(value))
}
/** "2 h 30 min" becomes PT2H30M. A text that is no time stays, and the service then tells the problem. Thus no input of the user gets lost. */
export function durationOf(text) {
  const plain = text.trim()
  const match = new RegExp(`^${UNITS.map(([, , words]) => `(?:(\\d+(?:[.,]\\d+)?)\\s*(?:${words})\\b\\s*)?`).join('')}$`, 'i').exec(plain)
  if (!plain) return undefined
  if (!match) return plain
  // Only seconds can have a fraction in the definition.
  let rest = ''
  const parts = match.slice(1).map((part, index) => part && [Number(part.replace(',', '.')), index])
  if (parts.some((part) => part && part[1] < 3 && !Number.isInteger(part[0]))) {
    const seconds = parts.reduce((sum, part) => sum + (part ? part[0] * [86400, 3600, 60, 1][part[1]] : 0), 0)
    return `PT${seconds % 60 ? `${seconds}S` : `${seconds / 60}M`}`
  }
  const day = parts[0] ? `${parts[0][0]}D` : ''
  for (const part of parts.slice(1)) if (part) rest += `${part[0]}${UNITS[part[1]][1]}`
  return `P${day}${rest && `T${rest}`}`
}
export const isDuration = (value) => value === undefined || typeof value === 'string' && DURATION.test(value) && /\d/.test(value)

// Text, history and problems

export const jsonOf = (definition) => JSON.stringify(definition, null, 2)
export const isSame = (a, b) => JSON.stringify(a) === JSON.stringify(b)
/** @returns the definition, or the reason why the text is not one */
export function readText(text) {
  try {
    const definition = JSON.parse(text)
    return isObject(definition) ? { definition, problem: '' } : { definition: null, problem: 'The text must be a JSON object. It starts with { and ends with }.' }
  } catch (error) {
    return { definition: null, problem: `The text is not JSON. The browser reports: ${error.message}` }
  }
}

/** The versions of the draft. "text" is the JSON text of the user while it is different from the usual form of the definition. */
export const newHistory = (definition, text = null) => ({ past: [], future: [], now: { definition, text }, group: '' })
/** @param group changes with the same text one after the other are one step for "Undo", for example the letters of a title */
export function record(history, next, group = '') {
  if (isSame(history.now, next)) return history
  const isContinued = Boolean(group) && group === history.group && !history.future.length
  return { past: isContinued ? history.past : [...history.past, history.now], future: [], now: next, group }
}
export const undo = ({ past, future, now }) => past.length ? { past: past.slice(0, -1), future: [now, ...future], now: past.at(-1), group: '' } : { past, future, now, group: '' }
export const redo = ({ past, future, now }) => future.length ? { past: [...past, now], future: future.slice(1), now: future[0], group: '' } : { past, future, now, group: '' }

/** The problems of the service for each step. A problem without a visible step belongs to the workflow. */
export function problemsBy(problems, steps) {
  const known = new Set(steps.map(({ id }) => id))
  return Map.groupBy(problems, ({ step }) => known.has(step) ? step : '')
}
/** An address needs a name. Without one, the service still tells all problems. */
const nameOf = ({ name }) => encodeURIComponent(textOf(name) || 'without-a-name')
/** @param name the name of the stored workflow. A new one has the name in its definition. */
export const examine = async (base, name, definition, signal) => (await ask(`${base}/workflows/${name ? encodeURIComponent(name) : nameOf(definition)}/examination`, definition, signal)).problems

/** What the user saw at the start of the change. A supplied workflow and its own copy are different, also with the same content. */
export const stampOf = (item) => item ? JSON.stringify([Boolean(item.isSupplied), item.definition]) : ''
const TRIES = 5
/**
 * Save the draft, but never replace a version that the user did not see. The dataset gets commits for many reasons, and most of them do not concern this workflow.
 * @param stamp the version that the user saw, or an empty text if there was none
 * @returns { problems } from the service, { conflict } with the present version, or an empty object after a success
 */
export async function saveDraft(base, name, definition, stamp, author) {
  for (let i = 1; ; i++) {
    const { commit, workflows } = await readWorkflows(base)
    const present = workflows.find((item) => item.name === name) ?? null
    // The answer to the last request possibly did not arrive.
    if (present && !present.isSupplied && isSame(present.definition, definition)) return {}
    if (stampOf(present) !== stamp) return { conflict: present ?? { name, isDeleted: true } }
    try {
      const problems = await saveWorkflow(base, { name, definition }, author, commit)
      return problems.length ? { problems } : {}
    } catch (error) {
      if (error.code !== 'precondition_failed' || i === TRIES) throw error
    }
  }
}

/** The words for the list: the same as on the page of the workflow */
export const rowsOf = (steps) => steps.map((step) => ({ id: step.id, title: step.title, task: taskText(step.task), after: afterText(step, steps) || 'the start', count: conditionsOf(step, steps).length }))
