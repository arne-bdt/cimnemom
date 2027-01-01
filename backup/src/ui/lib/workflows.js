import masterDataExample from '../examples/check-master-data.json?raw'
import studyExample from '../examples/prepare-study.json?raw'
import { change, read } from './api.js'
import { durationText, functionText } from './calculations.js'
import { showAuthority } from './model.js'
import { counted } from './names.js'
import { newIdentifier } from './session.js'

/** Workflows, their definitions and their runs. The service examines each definition, thus the pages do not know the rules. */

// Definitions

// [impl->dsn~ui-workflows~3]
/** The two types of datasets: the name in a sentence, and the supplied example. */
export const TYPES = {
  MASTER_DATA: { text: 'master data', example: masterDataExample },
  STUDY: { text: 'studies', example: studyExample },
}
export const otherType = (type) => type === 'STUDY' ? 'MASTER_DATA' : 'STUDY'
export const readWorkflows = (base, signal) => read(`${base}/workflows`, signal)

/** The title for the user. A text that is not JSON has only its name. */
export const titleOf = ({ name, definition }) => (typeof definition?.title === 'string' && definition.title) || name
const listOf = (value) => Array.isArray(value) ? value : []
export const stepsOf = ({ definition }) => listOf(definition?.steps).filter((step) => step && typeof step === 'object')
export const inputsOf = ({ definition }) => listOf(definition?.inputs)
const hasTrigger = ({ definition }, type) => listOf(definition?.triggers).some((trigger) => trigger?.type === type)

/**
 * A user sees only the workflows for the type of the dataset. The others are important only for a person who manages the definitions.
 * A definition that nobody can read has no type.
 */
export function splitWorkflows({ type, workflows }) {
  const own = workflows.filter(({ definition }) => definition?.appliesTo === type)
  return { own, others: workflows.filter((item) => !own.includes(item)) }
}
/** The workflows for a new study from this dataset. Some of them possibly cannot start now. */
// [impl->dsn~ui-study-workflow~3]
export const forNewStudy = ({ workflows }) => workflows.filter((item) => hasTrigger(item, 'NEW_STUDY'))
/** The only own workflow. Without an own one, it is the only supplied one. */
export function usualForNewStudy(offered) {
  const own = offered.filter(({ isSupplied }) => !isSupplied)
  const [first, ...others] = own.length ? own : offered
  return others.length ? null : first ?? null
}
/** Why a workflow cannot start with a new study, or an empty text. */
export const reasonAgainstStudy = (item) => item.problems?.length ? `The workflow cannot start. ${item.problems[0].text}` : reasonOfRights(item)

// [impl->dsn~ui-workflow-rights~1]
/** Without a login, the service sends no member "access", and each workflow can do everything. */
export const missingFor = ({ access }) => access?.missing ?? []
/** Why the permissions of the workflow do not permit a start, or an empty text. The page shows the details in a table. */
export function reasonOfRights({ access }) {
  if (!access) return ''
  if (access.missing.some(({ isNecessary }) => isNecessary)) return 'The workflow does not have all necessary permissions. An administrator can add them.'
  return access.isApproved ? '' : 'An administrator must approve this version of the definition first.'
}
export const approveWorkflow = (base, { name, access }) => change(`${base}/workflows/${encodeURIComponent(name)}/approval`, { method: 'PUT', type: 'application/json', body: JSON.stringify({ definition: access.definition }) })

/** Why a user cannot start this workflow here, or an empty text. */
export function reasonAgainstStart(item, type) {
  if (item.problems?.length) return item.isSupplied ? 'The workflow cannot start with the present configuration of the server.' : 'The definition has errors.'
  if (item.definition.appliesTo !== type) return `This workflow is for ${TYPES[item.definition.appliesTo].text}.`
  return hasTrigger(item, 'MANUAL') ? reasonOfRights(item) : 'This workflow starts only together with a new study.'
}
export const startText = (item) => [hasTrigger(item, 'MANUAL') && 'by a user', hasTrigger(item, 'NEW_STUDY') && 'with a new study'].filter(Boolean).join(', ')

const TASKS = { 'service/COPY': 'Copy of the data', 'service/VALIDATE': 'Validation' }
export function taskText(task) {
  if (TASKS[task]) return TASKS[task]
  const [module, name] = `${task ?? ''}`.split('/')
  return name ? `${functionText(name)} (${module})` : module
}
/** The title of a check can be a question. */
export const withTitle = (title, text) => `${title}${title.endsWith('?') ? '' : ':'} ${text}`
export const findStep = (steps, id) => steps.find((step) => step.id === id)
/**
 * The conditions of a step: [{ step, on, answers }]. "on" contains "done", "failed" or the two of them, and "answers" the titles of the answers of a check.
 * A run contains them. The definition has the names of the answers.
 */
export const conditionsOf = (step, steps) => step.conditions ?? listOf(step.after).map((item) => typeof item === 'string' ? { step: item } : item).map(({ step: id, on = ['done'] }) => ({
  step: id, on: listOf(on).filter((name) => name === 'done' || name === 'failed'),
  answers: listOf(findStep(steps, id)?.answers).filter(({ name }) => listOf(on).includes(name)).map(({ title }) => title),
}))
/** In a draft, a check without a decision must be visible, because its answers then have no effect. */
export const EACH_ANSWER = 'for each answer'
export const isForEachAnswer = ({ step, on }, steps) => on.includes('done') && Boolean(findStep(steps, step)?.answers?.length)
/**
 * The steps before a step, and the condition if it is not the usual one.
 * @param isDraft true in the editor
 */
export function afterText(step, steps, isDraft = false) {
  const text = (condition) => {
    const { step: id, on, answers } = condition
    const title = findStep(steps, id)?.title ?? id
    if (isDraft && isForEachAnswer(condition, steps)) return `${title} (${EACH_ANSWER}${on.includes('failed') ? ', or if it fails' : ''})`
    if (answers.length && !on.includes('done')) return `${withTitle(title, answers.join(' or '))}${on.includes('failed') ? ', or if it fails' : ''}`
    return !on.includes('failed') ? title : on.includes('done') ? `${title} (also if it fails)` : `${title} (only if it fails)`
  }
  return conditionsOf(step, steps).map(text).join(', ')
}
/** Other steps wait for a check, but none for this answer. Thus the answer ends the workflow. */
export function isAnswerWithoutStep(step, answer, steps) {
  if (!step.answers?.length || !answer) return false
  const conditions = steps.flatMap((other) => conditionsOf(other, steps)).filter((condition) => condition.step === step.id)
  return conditions.length > 0 && !conditions.some(({ on, answers }) => on.includes('done') || answers.includes(answer))
}
/** The row of a step in the table below the diagram */
export const rowOf = ({ id }) => `step-${id}`
export const showRow = (id) => document.getElementById(rowOf({ id }))?.focus()
/** The answers of a check that end the workflow, as one sentence for the table. */
export function endText(step, steps) {
  const ends = listOf(step.answers).map((answer) => answer.title ?? answer).filter((title) => isAnswerWithoutStep(step, title, steps))
  return ends.length ? `The workflow ends after ${ends.length > 1 ? 'these answers' : 'this answer'}: ${ends.join(' / ')}` : ''
}
const valueText = (value, inputs) => value && typeof value === 'object' && !Array.isArray(value) ? `input "${inputs.find(({ name }) => name === value.input)?.title ?? value.input}"` : [value].flat().map((item) => typeof item === 'string' ? showAuthority(item) : `${item}`).join(', ')
/** The values of a step that are not the usual ones, as pairs of a name and a text. */
export function settingsOf(step, inputs) {
  const { ruleSet, ...others } = step.parameters ?? {}
  return [['Rule set', ruleSet], ['Authorities', step.authorities], ['Authority of the result', step.resultAuthority], ...Object.entries(others)].filter(([, value]) => value !== undefined).map(([name, value]) => [name, valueText(value, inputs)])
    .concat(step.require === 'ONE' ? [['Necessary results', 'one scenario time']] : [], step.attempts > 1 ? [['Attempts', `${step.attempts}`]] : [])
}

/** The identifier of a step in a problem. A step without an identifier has its number. */
export function stepText(step, definition) {
  if (!step) return 'Complete definition'
  const title = stepsOf({ definition }).find(({ id }) => id === step)?.title
  return typeof title === 'string' && title ? `${title} (${step})` : `Step ${step}`
}

const NAME = /^[a-z][a-z0-9-]{0,39}$/
/** Read a file with a definition. The result has a problem if the file does not contain JSON. */
export function readDefinition(text) {
  try {
    const definition = JSON.parse(text)
    // The address needs a permitted name. With a different one, the service tells the problem with the name, and all others.
    return { definition, name: typeof definition?.name === 'string' && NAME.test(definition.name) ? definition.name : 'without-a-name', problems: [] }
  } catch (error) {
    return { definition: null, name: '', problems: [{ step: null, text: `The file does not contain JSON. The browser reports: ${error.message}` }] }
  }
}
/**
 * @param expected the commit that the user saw. If the dataset has a newer one, the service saves nothing.
 * @returns the problems that the service found. The list is empty if the dataset contains the definition now.
 */
export async function saveWorkflow(base, { name, definition }, author, expected) {
  try {
    await change(`${base}/workflows/${encodeURIComponent(name)}`, { method: 'PUT', type: 'application/json', body: JSON.stringify(definition), author, expected })
    return []
  } catch (error) {
    if (error.problems?.length) return error.problems
    throw error
  }
}
export const deleteWorkflow = (base, name, author) => change(`${base}/workflows/${encodeURIComponent(name)}`, { method: 'DELETE', author })

// Start with inputs

/** The inputs that select the authority of a result. The page offers the authorities of the data for them. */
export const authorityInputs = (item) => new Set(stepsOf(item).map(({ resultAuthority }) => resultAuthority?.input).filter(Boolean))
/** A run whose inputs the user wants to correct. The next form for its workflow takes them. */
let proposal = null
export const proposeInputs = ({ dataset, workflow, inputs }) => { proposal = { dataset, workflow, inputs: inputs ?? {} } }
export const takeProposal = () => { const taken = proposal; proposal = null; return taken }
/** The definition can have different inputs now. */
const isUsable = (type, value) => value !== undefined && (type === 'AUTHORITIES' ? Array.isArray(value) : type === 'BOOLEAN' ? typeof value === 'boolean' : ['string', 'number'].includes(typeof value))
/**
 * The content of the form at the start: the defaults, and the authority if there is only one.
 * @param old the inputs of an earlier run. They come first.
 */
export function firstValues(item, authorities = [], old = {}) {
  const forAuthority = authorityInputs(item)
  return Object.fromEntries(inputsOf(item).map(({ name, type, default: usual }) => [name, isUsable(type, old[name]) ? old[name] : usual, type]).map(([name, value, type]) => [name, type === 'BOOLEAN' ? value ?? false : type === 'AUTHORITIES' ? value ?? [] : value !== undefined ? `${value}`
    : forAuthority.has(name) && authorities.length === 1 ? authorities[0] : '']))
}
/** Why the value cannot be correct, or an empty text. */
export function problemOfInput({ type }, value) {
  if (type === 'NUMBER') return `${value}`.trim() !== '' && Number.isFinite(Number(value)) ? '' : 'Enter a number with a decimal point.'
  if (type === 'AUTHORITIES') return value.length ? '' : 'Select a minimum of one authority.'
  return type === 'BOOLEAN' || value.trim() ? '' : 'Enter a value.'
}
/** What the user must do before the start, or an empty text. */
export const missingInputs = (item, values) => { const open = inputsOf(item).filter((input) => problemOfInput(input, values[input.name])); return open.length ? `Missing: ${open.map(({ name, title }) => title ?? name).join(', ')}.` : '' }
export const inputValues = (item, values) => Object.fromEntries(inputsOf(item).map(({ name, type }) => [name, type === 'NUMBER' ? Number(values[name]) : type === 'TEXT' ? values[name].trim() : values[name]]))

/**
 * If the service gives no answer, the user sends the same request again. With the same key, the service then makes no second run.
 * A different request gets a different key.
 */
export function makeKeys() {
  let last = { text: '', key: '' }
  return {
    keyOf(request) {
      const text = JSON.stringify(request)
      if (last.text !== text) last = { text, key: newIdentifier() }
      return last.key
    },
    /** The service answered. The next start is a new one, also with the same values. */
    forget() { last = { text: '', key: '' } },
  }
}
const post = (path, body, author) => change(path, { type: 'application/json', author, ...body ? { body: JSON.stringify(body) } : {} })
/** Send a request with a key. Only a request without an answer keeps its key. */
export async function sendOnce(keys, request, send) {
  try {
    const answer = await send({ ...request, key: keys.keyOf(request) })
    keys.forget()
    return answer
  } catch (error) {
    if (error.code !== 'no_answer') keys.forget()
    throw error
  }
}
export const startRun = (base, request) => post(`${base}/runs`, request)

// Runs

// [impl->dsn~ui-workflow-runs~4]
export const readRuns = ({ dataset = '', status = '', limit = 100 }, signal) => read(`/runs?${new URLSearchParams({ ...dataset && { dataset }, ...status && { status }, limit })}`, signal)
export const readRun = (id, signal) => read(`/runs/${encodeURIComponent(id)}`, signal)
export const cancelRun = ({ id }) => post(`/runs/${id}/stop`)
/** @param from do this step and all steps after it again, or an empty text */
export const continueRun = ({ id }, from = '') => post(`/runs/${id}/continue`, from ? { from } : null)

/** The texts, and a symbol for each status. A success with remarks is not a status of the service. Thus the color is never the only difference. */
export const RUN_STATUS = { QUEUED: ['○', 'waits', 'quiet'], RUNNING: ['●', 'running', 'edited'], DONE: ['✔', 'successful', 'good'], FAILED: ['✖', 'failed', 'missing'], STOPPED: ['■', 'stopped', 'outdated'] }
const REMARKS = 'REMARKS'
const CONTINUED = 'CONTINUED'
const STEP_STATUS = { ...RUN_STATUS, WAITING: ['○', 'waits for other steps', 'quiet'], READY: ['○', 'starts soon', 'quiet'], SKIPPED: ['–', 'not necessary', 'quiet'], [REMARKS]: ['⚠', 'successful, with remarks', 'outdated'], [CONTINUED]: ['⚠', 'failed, but the run continues', 'outdated'] }
export const statusOf = (status) => { const [symbol, text, kind] = STEP_STATUS[status] ?? ['', status, 'quiet']; return { symbol, text, kind } }
/** A successful run has a reason only if the user must read something. */
// [impl->dsn~workflow-remarks~1]
export const statusOfRun = ({ status, reason }) => status === 'DONE' && reason ? REMARKS : status
/** The step before ended with a result that the condition permits. */
function isPermitted({ step: id, on, answers }, steps) {
  const before = findStep(steps, id)
  if (before?.status === 'DONE') return on.includes('done') || answers.includes(before.statusName)
  return before?.status === 'FAILED' && on.includes('failed')
}
/** A cancel also stops steps that did not start. After a repetition, they still have the number of their old attempts. Thus only their conditions tell where the run was. */
export const isStoppedHere = (step, steps) => step.status === 'STOPPED' && conditionsOf(step, steps).every((condition) => isPermitted(condition, steps))
/** The step started, or it starts soon. */
export const isStarted = (step, steps) => ['READY', 'RUNNING', 'DONE', 'FAILED'].includes(step.status) || step.attempt > 0 && isStoppedHere(step, steps)
/** The run went this way: the step before it ended with a permitted result, and the step started or starts soon. */
export const isTaken = (condition, step, steps) => isPermitted(condition, steps) && isStarted(step, steps)
/** A failure does not end the run if a step after it operates because of this failure. */
export const statusOfStep = (step, steps) => step.status === 'FAILED' && steps.some((other) => conditionsOf(other, steps).some((condition) => condition.step === step.id && isTaken(condition, other, steps))) ? CONTINUED : step.status
/** How much of the present work is complete, for example "14 of 24 times". */
export const countText = ({ count, task }) => count ? `${count.done.toLocaleString('en')} of ${counted(count.total, ...task === 'service/VALIDATE' ? ['validation'] : ['time'])}` : ''
export const isOpen = ({ status }) => status === 'QUEUED' || status === 'RUNNING'
/** After the end, the server can still close an old attempt. Then the page continues to ask. */
export const isChanging = (run) => isOpen(run) || run.steps.some(({ progress }) => progress)
/** Without a login, there is only one person. */
export const isOwn = (run, session) => [run.person ?? null, run.starter ?? null].includes(session.user ?? null)
export const mayCancel = (run, session) => isOpen(run) && (session.rights.includes('CONFIGURE') || session.rights.includes('EDIT') && isOwn(run, session))
/** First the own open runs, then the other open ones. The service supplies the runs from new to old. */
export const sortRuns = (runs, session) => runs.toSorted((a, b) => (isOpen(b) + (isOpen(b) && isOwn(b, session))) - (isOpen(a) + (isOpen(a) && isOwn(a, session))))
/** Why a run has its status, or what it does now. */
export function causeOf(run) {
  if (run.reason) return run.reason
  if (run.status === 'QUEUED') return `A different run operates on the branch ${run.branch}.`
  return run.status === 'RUNNING' ? run.current.join(', ') : ''
}
export const placeText = ({ dataset, branch }) => branch === 'main' ? dataset : `${dataset}, branch ${branch}`
/** The person who started the run. "Continue" can change the other person. */
export const starterOf = ({ starter, person }) => starter ?? person ?? ''
/** Who started the run, and how. */
export const starterText = (run) => [starterOf(run), run.person && run.person !== starterOf(run) ? `continued by ${run.person}` : '', placeOfStart(run)].filter(Boolean).join(', ')
const placeOfStart = ({ dataset, source }) => dataset === source ? '' : `with a new study from ${source}`
/** @param now the time of the last answer, for a run or a step that continues */
export const durationOf = ({ started, ended }, now) => started ? durationText(Math.max(0, Date.parse(ended ?? now) - Date.parse(started))) : ''
/** The runs that ended after the last answer, for a screen reader. */
export const endsOf = (before, after) => after.filter((run) => !isOpen(run) && before.some((old) => old.id === run.id && isOpen(old))).map((run) => `${run.title}, ${placeText(run)}: ${statusOf(statusOfRun(run)).text}.`).join(' ')

/** The inputs with their titles from the definition. */
export const inputTexts = ({ inputs, inputTitles }) => Object.entries(inputs ?? {}).map(([name, value]) => ({ name, title: inputTitles?.[name] ?? name, text: [value].flat().map((item) => typeof item === 'string' ? showAuthority(item) : `${item}`).join(', ') }))

/** The study of the run, after the copy. Before it, the dataset does not exist or is empty. */
export const hasData = (run) => run.dataset === run.source || run.steps.some(({ task, status }) => task === 'service/COPY' && status === 'DONE')

const RESULTS = [['text', (text) => text], ['limited', () => 'examined only the data that the workflow can read'], ['validations', (count) => counted(count, 'validation')], ['violations', (count) => counted(count, 'violation')], ['warnings', (count) => count ? counted(count, 'warning') : ''], ['infos', (count) => count ? counted(count, 'info', 'infos') : ''],
  ['calculated', (count, { times }) => `${count.toLocaleString('en')} of ${counted(times, 'scenario time')} with a result`], ['violatedLimits', (count) => counted(count, 'violated limit')],
  ['highestLoading', (percent) => `highest loading ${percent.toLocaleString('en', { maximumFractionDigits: 1 })} %`], ['outagesWithProblem', (count) => `${counted(count, 'outage')} with a problem`], ['places', (count) => counted(count, 'examined place')]]
/** The numbers of a step in one text. */
export const resultText = (result) => result ? RESULTS.filter(([name]) => result[name] !== undefined && result[name] !== null).map(([name, text]) => text(result[name], result)).filter(Boolean).join(', ') : ''
/** How often the step started. The usual case needs no text. */
export const attemptText = ({ attempt, failures, interruptions }) => [failures && counted(failures, 'failure'), interruptions && counted(interruptions, 'interruption')].filter(Boolean).join(', ') || (attempt ? '1' : '')

/** A step after a failure operates only because of this failure. "Continue" then keeps the two steps. */
const isHandled = (step, steps) => step.status === 'FAILED' && steps.some((other) => other.after.includes(step.id) && ['DONE', 'FAILED'].includes(other.status))
/** The steps that start again after "Continue". With "from", this step and all steps after it are a part of them. */
export function stepsAgain({ steps }, from = '') {
  const again = new Set(from ? [from] : [])
  for (let before = -1; before !== again.size;) {
    before = again.size
    for (const { id, after } of steps) if (after.some((other) => again.has(other))) again.add(id)
  }
  return steps.filter((step) => again.has(step.id) || step.status !== 'DONE' && !isHandled(step, steps))
}
/** A run that never got its branch has no steps to continue. */
export const mayContinue = (run) => ['FAILED', 'STOPPED'].includes(run.status) && Boolean(run.started)
/** The copy cannot start again, because its dataset exists. "Continue" starts a step that failed, but a successful run has no such button. */
export const mayRepeat = (run, step) => !isOpen(run) && Boolean(run.started) && (step.status === 'DONE' || run.status === 'DONE' && step.status === 'FAILED') && step.task !== 'service/COPY'

const ENTRIES = { RUN_CREATED: 'Start requested', RUN_STARTED: 'The run started', RUN_CONTINUED: 'Continued', RUN_DONE: 'The run was successful', RUN_FAILED: 'The run failed', RUN_STOPPED: 'The run was stopped', STEP_STARTED: 'started', STEP_DONE: 'successful', STEP_FAILED: 'failed',
  ATTEMPT_FAILED: 'attempt not successful', STEP_CLOSED: 'old attempt closed', STEP_NOT_COMPLETE: 'some actions after the commit are missing' }
/** One entry of the history. The definition can give a name to the end of a step or of the run. */
export function entryText({ type, step, statusName }, steps) {
  const text = statusName ?? ENTRIES[type] ?? type
  const title = step && (steps.find(({ id }) => id === step)?.title ?? step)
  return title ? type === 'RUN_CONTINUED' ? `${text} from the step ${title}` : withTitle(title, text) : text
}
/** The name for the end of a run from its definition, for example "Study complete". */
export const endName = ({ history, status }) => history?.findLast(({ type }) => type === `RUN_${status}`)?.statusName ?? ''
