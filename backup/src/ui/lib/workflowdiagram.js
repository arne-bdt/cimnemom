import { conditionsOf, countText, EACH_ANSWER, findStep, isAnswerWithoutStep, isForEachAnswer, isStoppedHere, isTaken, resultText, statusOf, statusOfStep, taskText } from './workflows.js'
import { showTime } from './model.js'
import { counted } from './names.js'

/** What the diagram of a workflow shows. A run and a definition give the same boxes at the same positions. */

// [impl->dsn~ui-workflow-diagram~1]
/** The answers that end the workflow. If no step follows the check, each answer is the usual end. */
const answersOf = (step) => (step?.answers ?? []).map((answer) => answer.title ?? answer)
const endsOf = (step, steps) => answersOf(step).filter((title) => isAnswerWithoutStep(step, title, steps))

function labelOf({ on, answers }) {
  if (answers.length && !on.includes('done')) return `${answers.join(' or ')}${on.includes('failed') ? ', or a failure' : ''}`
  return !on.includes('failed') ? '' : on.includes('done') ? 'also with errors' : 'only if it fails'
}
const AFTER_FAILURE = 'after a failure'
/** The number of characters that always have space in one line of a label */
const LINE = 10
/** The lines of a label. If this number is too small, the label ends with dots. */
export function linesOf(text) {
  let [lines, space] = [0, 0]
  for (const { length } of text.split(' ').filter(Boolean)) {
    if (length < space) { space -= length + 1; continue }
    lines += Math.ceil(length / LINE)
    space = LINE - (length - 1) % LINE - 1
  }
  return lines
}
/** The space for a label is sufficient for the condition and for each text that a run can show there. Thus a label never moves during a run. */
function spaceOf(condition, steps) {
  const texts = [labelOf(condition), ...condition.on.includes('failed') ? [AFTER_FAILURE] : [], ...condition.on.includes('done') ? answersOf(findStep(steps, condition.step)) : condition.answers]
  return Math.max(...texts.map(linesOf))
}
/**
 * The boxes and their links, without a status. Only a different definition changes the result, thus the picture does not move during a run.
 * @param steps the steps of a definition or of a run
 * @param isDraft true in the editor. An arrow then also tells if a check has no effect on it.
 */
export function graphOf(steps, isDraft = false) {
  const labelIn = (condition) => isDraft && isForEachAnswer(condition, steps) ? `${EACH_ANSWER}${condition.on.includes('failed') ? ', or a failure' : ''}` : labelOf(condition)
  const known = new Set(steps.map(({ id }) => id))
  return {
    steps: steps.map((step) => ({ id: step.id, title: step.title, task: taskText(step.task), ends: endsOf(step, steps), hasEnd: endsOf(step, steps).length > 0 })),
    links: steps.flatMap((step) => conditionsOf(step, steps).filter(({ step: before }) => known.has(before)).map((condition) => ({ id: `${condition.step}>${step.id}`, from: condition.step, to: step.id, label: labelIn(condition), lines: spaceOf(condition, steps) }))),
  }
}

/** A pause between two attempts can be hours long. The date is there only if it is not the present one. */
function startText({ due, attempt }, now) {
  if (!due || Date.parse(due) - Date.parse(now) < 60_000) return statusOf('READY').text
  const [day, clock] = [showTime(due).slice(0, 10), showTime(due).slice(11, 16)]
  return `${attempt ? 'next attempt' : 'starts at'} ${showTime(now).startsWith(day) ? '' : `${day} `}${clock}`
}
/** The short text in a box. It tells the result, and before this what the step does now. */
export function boxText(step, steps, now) {
  const failures = step.failures ? `, after ${counted(step.failures, 'failure')}` : ''
  if (step.status === 'RUNNING') return `${countText(step) || 'running'}${failures}`
  if (step.status === 'READY') return `${startText(step, now)}${failures}`
  if (step.status === 'FAILED' && step.result?.violations) return resultText({ violations: step.result.violations })
  return (['DONE', 'FAILED'].includes(step.status) && step.statusName) || statusOf(statusOfStep(step, steps)).text
}
/**
 * The status of each box: { symbol, text, kind, status, share, end }. "status" is the name for a screen reader, if the text does not already tell it.
 * @param now the time of the last answer of the service
 */
export const statesOf = (steps, now) => new Map(steps.map((step) => {
  const { symbol, text: name, kind } = statusOf(statusOfStep(step, steps))
  const text = boxText(step, steps, now)
  return [step.id, {
    symbol, kind, text, status: step.status === 'READY' || text.startsWith(name) ? '' : name, isRunning: step.status === 'RUNNING',
    share: step.count?.total ? step.count.done / step.count.total : null,
    end: step.status === 'DONE' && isAnswerWithoutStep(step, step.statusName, steps) ? step.statusName : '',
  }]
}))
/** What occurred at a step before an arrow. A success without an answer needs no text. */
const occurred = (step) => step.status === 'FAILED' ? AFTER_FAILURE : (answersOf(step).length && step.statusName) || ''
/** The links that the run used, with the answer that it got. The condition can permit more, for example also a failure that did not occur. */
export const takenOf = (steps) => new Map(steps.flatMap((step) => conditionsOf(step, steps).filter((condition) => isTaken(condition, step, steps))
  .map((condition) => [`${condition.step}>${step.id}`, occurred(findStep(steps, condition.step))])))

/** The step that a user wants to see first in a large diagram: the present one, the failure that ended the run, or the step where a user stopped it. */
export const firstToSee = (steps) => (steps.find(({ status }) => status === 'RUNNING') ?? steps.find(({ status }) => status === 'READY')
  ?? steps.find((step) => step.status === 'FAILED' && statusOfStep(step, steps) === 'FAILED') ?? steps.find((step) => isStoppedHere(step, steps)))?.id ?? ''

export const ZOOM = { largest: 1.5, step: 1.25, /** A smaller text is difficult to read. */ readable: .85 }
/** The zoom that shows the complete picture. It does not make a small picture larger. */
export const wholeZoom = (picture, space) => Math.min(1, space.width / picture.width, space.height / picture.height)
/** At first, the user sees the complete diagram if its text is readable. If not, the user moves it. */
export const firstZoom = (whole) => whole >= ZOOM.readable ? whole : 1
