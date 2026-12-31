import { conditionsOf, countText, findStep, isAnswerWithoutStep, isStarted, isTaken, resultText, statusOf, statusOfStep, taskText } from './workflows.js'
import { counted } from './names.js'

/** What the diagram of a workflow shows. A run and a definition give the same boxes at the same positions. */

// [impl->dsn~ui-workflow-diagram~1]
/** The answers that end the workflow. If no step follows the check, each answer is the usual end. */
const endsOf = (step, steps) => (step.answers ?? []).map((answer) => answer.title ?? answer).filter((title) => isAnswerWithoutStep(step, title, steps))

function labelOf({ on, answers }) {
  if (answers.length && !on.includes('done')) return `${answers.join(' or ')}${on.includes('failed') ? ', or a failure' : ''}`
  return !on.includes('failed') ? '' : on.includes('done') ? 'also with errors' : 'only if it fails'
}
/**
 * The boxes and their links, without a status. Only a different definition changes the result, thus the picture does not move during a run.
 * @param steps the steps of a definition or of a run
 */
export function graphOf(steps) {
  const known = new Set(steps.map(({ id }) => id))
  return {
    steps: steps.map((step) => ({ id: step.id, title: step.title, task: taskText(step.task), ends: endsOf(step, steps), hasEnd: endsOf(step, steps).length > 0 })),
    links: steps.flatMap((step) => conditionsOf(step, steps).filter(({ step: before }) => known.has(before)).map((condition) => ({ id: `${condition.step}>${step.id}`, from: condition.step, to: step.id, label: labelOf(condition) }))),
  }
}

/** The short text in a box. It tells the result, and before this what the step does now. */
export function boxText(step, steps) {
  const failures = step.failures ? `, after ${counted(step.failures, 'failure')}` : ''
  if (step.status === 'RUNNING') return `${countText(step) || 'running'}${failures}`
  if (step.status === 'READY') return `${statusOf('READY').text}${failures}`
  if (step.status === 'FAILED' && step.result?.violations) return resultText({ violations: step.result.violations })
  return (['DONE', 'FAILED'].includes(step.status) && step.statusName) || statusOf(statusOfStep(step, steps)).text
}
/** The status of each box: { symbol, text, kind, status, share, end } */
export const statesOf = (steps) => new Map(steps.map((step) => {
  const { symbol, text, kind } = statusOf(statusOfStep(step, steps))
  return [step.id, {
    symbol, kind, text: boxText(step, steps), status: text, isRunning: step.status === 'RUNNING',
    share: step.count?.total ? step.count.done / step.count.total : null,
    end: step.status === 'DONE' && isAnswerWithoutStep(step, step.statusName, steps) ? step.statusName : '',
  }]
}))
/** The links that the run used, with the answer that it got. */
export const takenOf = (steps) => new Map(steps.flatMap((step) => conditionsOf(step, steps).filter((condition) => isTaken(condition, step, steps)).map((condition) => {
  const before = findStep(steps, condition.step)
  return [`${condition.step}>${step.id}`, condition.answers.length && before.status === 'DONE' && before.statusName ? before.statusName : labelOf(condition)]
})))

/** The step that a user wants to see first in a large diagram: the present one, or the failure that ended the run. */
export const firstToSee = (steps) => (steps.find(({ status }) => status === 'RUNNING') ?? steps.find(({ status }) => status === 'READY')
  ?? steps.find((step) => step.status === 'FAILED' && statusOfStep(step, steps) === 'FAILED') ?? steps.findLast((step) => step.status === 'STOPPED' && isStarted(step)))?.id ?? ''

export const ZOOM = { largest: 1.5, step: 1.25, /** A smaller text is difficult to read. */ readable: .85 }
/** The zoom that shows the complete picture. It does not make a small picture larger. */
export const wholeZoom = (picture, space) => Math.min(1, space.width / picture.width, space.height / picture.height)
/** At first, the user sees the complete diagram if its text is readable. If not, the user moves it. */
export const firstZoom = (whole) => whole >= ZOOM.readable ? whole : 1
