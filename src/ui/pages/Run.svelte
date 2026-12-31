<script>
  import { Button, InlineLoading, Modal } from 'carbon-components-svelte'
  import { canRetry } from '../lib/api.js'
  import { getSession, may } from '../lib/access.js'
  import { readOverview } from '../lib/calculations.js'
  import * as model from '../lib/model.js'
  import { Task } from '../lib/task.svelte.js'
  import * as workflows from '../lib/workflows.js'
  import CancelRun from '../parts/CancelRun.svelte'
  import PageParts from '../parts/PageParts.svelte'
  import Problem from '../parts/Problem.svelte'
  import RunStatus from '../parts/RunStatus.svelte'
  import Table from '../parts/Table.svelte'
  import Time from '../parts/Time.svelte'
  import WorkflowDiagram from '../parts/WorkflowDiagram.svelte'
  let { selection, data } = $props()
  // The tag of the design item is in the file workflows.js.
  const INTERVAL = 2000
  let run = $state.raw(null)
  let now = $state('')
  let problem = $state.raw(null)
  let turn = $state(0)
  let canceled = $state.raw(null)
  /** What the user wants to start again: { from }, or null */
  let again = $state.raw(null)
  /** The calculations that the server still has in its memory. */
  let calculations = $state.raw(new Set())
  const task = new Task(() => { turn++ }, 'The run changed. Try again.')
  const act = (text, action) => task.run(text, async () => { try { await action() } finally { turn++ } })

  $effect(() => {
    void turn
    const [id, request] = [selection.run, new AbortController()]
    let timer
    const look = async () => {
      if (!run || !document.hidden) {
        try {
          const next = await workflows.readRun(id, request.signal)
          if (request.signal.aborted) return
          run = next
          now = new Date().toISOString()
          problem = null
        } catch (error) {
          if (request.signal.aborted) return
          problem = error
          if (!canRetry(error)) return
        }
      }
      if (!run || problem || workflows.isChanging(run)) timer = setTimeout(look, INTERVAL)
    }
    look()
    return () => { request.abort(); clearTimeout(timer) }
  })
  /** Only the person who started the run and can read all data knows the identifiers of the calculations. */
  const withWork = $derived((run?.steps ?? []).filter(({ work }) => work?.traces).map(({ work }) => work.traces.calculation).join())
  $effect(() => {
    if (!withWork) return
    const request = new AbortController()
    readOverview(request.signal).then((list) => { calculations = new Set(list.map(({ id }) => id)) }, () => {})
    return () => request.abort()
  })
  const link = (change) => model.writeSelection({ ...selection, ...model.NO_DETAILS, dataset: run.dataset, at: run.branch === 'main' ? '' : `branch=${run.branch}`, into: '', mas: [], scenarioTime: '', start: '', version: '', ...change })
  const definitionLink = $derived(run && model.writeSelection({ ...selection, ...model.NO_DETAILS, dataset: run.source, view: 'workflows', group: run.workflow, at: '', into: '', mas: [], scenarioTime: '', start: '', version: '' }))
  /** The definition of a study is also in the study. There, the copy is complete, thus the user needs no new study. */
  const newRun = $derived(run && link({ view: 'workflows', group: run.workflow }))
  const spoken = $derived(run ? [`Run: ${workflows.statusOf(workflows.statusOfRun(run)).text}`, ...run.steps.filter(({ status }) => !['WAITING', 'SKIPPED'].includes(status)).map((step) => workflows.withTitle(step.title, step.statusName ?? workflows.statusOf(workflows.statusOfStep(step, run.steps)).text))].join('. ') : '')
  const hasReports = (step) => step.task === 'service/VALIDATE' && step.input && ['DONE', 'FAILED'].includes(step.status)
  /** What a box of the diagram opens: the most detailed result of the step. Without one, it is the row of the table. */
  function targetOf(step) {
    const calculation = step.status !== 'STOPPED' && step.work?.traces?.calculation
    if (hasReports(step)) return { href: link({ view: 'commit', commit: step.input }), text: 'Show the reports' }
    if (calculations.has(calculation)) return { href: link({ view: 'calculation', calculation }), text: 'Show the calculation' }
    if (step.commit) return { href: link({ view: 'commit', commit: step.commit }), text: 'Show the commit' }
    return { href: `#${workflows.rowOf(step)}`, text: 'Go to the row in the table' }
  }
</script>

<svelte:head><title>{run?.title ?? 'Run of a workflow'} – cimnemom</title></svelte:head>

<h1>{run?.title ?? 'Run of a workflow'}</h1>
{#if data.dataset}<PageParts {selection} />{/if}
{#if problem && !run}<Problem error={problem} title="The run did not load" />
{/if}
{#if task.problem}<Problem error={task.problem} />{/if}
{#if !run}
  {#if !problem}<InlineLoading description="Loading …" />{/if}
{:else}
  {const cause = $derived(workflows.causeOf(run))}
  {const name = $derived(workflows.endName(run))}
  <div role="status" class="hidden">{spoken}</div>
  <!-- Everything above the diagram keeps its height while the status changes. Thus the picture and the buttons stay below the pointer. -->
  {const status = $derived(name ? `: ${name}` : run.status === 'RUNNING' && run.current.length ? `: ${run.current.join(', ')}` : '')}
  <dl class="facts of-run">
    <div><dt>Status</dt><dd title={`${workflows.statusOf(workflows.statusOfRun(run)).text}${status}`}><RunStatus status={workflows.statusOfRun(run)} />{status}</dd></div>
    <div><dt>Data</dt><dd>{#if workflows.hasData(run)}<a href={link({ view: 'objects' })}>{workflows.placeText(run)}</a>{:else}{workflows.placeText(run)}{/if}</dd></div>
    <div><dt>Workflow</dt><dd><a href={definitionLink}>{run.workflow}</a></dd></div>
    <div><dt>Start</dt><dd><Time time={run.created} /></dd></div>
    <div class="duration"><dt>Duration</dt><dd>{workflows.durationOf(run, now) || 'not started'}</dd></div>
    {#if workflows.starterText(run)}<div><dt>Started by</dt><dd>{workflows.starterText(run)}</dd></div>{/if}
    {#each workflows.inputTexts(run) as { name: input, title, text } (input)}<div><dt>{title}</dt><dd>{text}</dd></div>{/each}
  </dl>
  <div class="run-head"><h2>Progress</h2>
    {#if task.text}<InlineLoading description={`${task.text} …`} />
    {:else if workflows.mayCancel(run, getSession())}<Button size="small" kind="danger-tertiary" on:click={() => { canceled = run }}>Cancel the run …</Button>
    {:else if workflows.mayContinue(run) && may('EDIT')}<Button size="small" on:click={() => { again = { from: '' } }}>Continue …</Button>{/if}
  </div>
  {#if run.appliesTo}{#key run.id}<WorkflowDiagram steps={run.steps} isRun {now} {targetOf} onjump={workflows.showRow} />{/key}{/if}
  {#if problem}<div class="problem" role="status">{problem.message} The page shows the state of <Time time={now} />, and it tries again.</div>{/if}
  {#if run.reason}<p class={['problem', run.status === 'FAILED' && 'failure']}>{run.reason}</p>{:else if run.status === 'QUEUED'}<p class="problem">{cause} This run starts after it.{#if run.waitsFor}{' '}<a href={link({ view: 'run', run: run.waitsFor.id })}>Show the run "{run.waitsFor.title}"</a>{/if}</p>{/if}
  {#if run.status === 'FAILED' && workflows.mayContinue(run) && may('EDIT')}<p class="quiet">If the data has an error, correct it first. After "Continue", the steps use the newest data, but the same inputs.{#if workflows.hasData(run) && run.inputs}{' '}<a href={newRun} onclick={() => workflows.proposeInputs(run)}>Start a new run with different inputs</a>{/if}</p>{/if}
  {#if !workflows.hasData(run)}<p class="quiet">The dataset {run.dataset} does not exist yet.</p>{/if}

  <h2>Steps</h2>
  <Table label="Steps" columns={['Step', 'Status', 'Result', 'Task', 'After', { text: 'Duration', isNumber: true }, 'Attempts', 'Action']}>
    {#each run.steps as step (step.id)}
      {const calculation = $derived(step.work?.traces?.calculation)}
      {const ended = $derived(step.status === 'DONE' && workflows.isAnswerWithoutStep(step, step.statusName, run.steps))}
      <tr id={workflows.rowOf(step)} tabindex="-1"><th scope="row">{step.title}</th>
        <td class="text"><RunStatus status={workflows.statusOfStep(step, run.steps)} />{#if step.statusName}<div>{step.statusName}</div>{/if}{#if step.skipped}<div class="quiet">{step.skipped}</div>{/if}{#if ended}<div class="quiet">No step follows this answer.</div>{/if}{#if step.count}<div>{workflows.countText(step)}</div>{/if}{#if step.progress}<div class="quiet">{step.progress}</div>{/if}{#if step.due && Date.parse(step.due) > Date.parse(now)}<div class="quiet">Next attempt: <Time time={step.due} /></div>{/if}</td>
        <td class="text">{#if step.error}<div class={step.status === 'FAILED' ? 'missing' : 'quiet'}>{step.status === 'FAILED' ? '' : 'Last attempt: '}{step.error}</div>{/if}
          {#if workflows.resultText(step.result)}<div>{workflows.resultText(step.result)}</div>{/if}
          {#if step.commit}<div><a href={link({ view: 'commit', commit: step.commit })}>Show the commit<span class="hidden"> of {step.title}</span></a></div>{/if}
          {#if hasReports(step)}<div><a href={link({ view: 'commit', commit: step.input })}>Show the reports<span class="hidden"> of {step.title}</span></a></div>{/if}
          {#if calculation && step.status !== 'STOPPED'}{#if calculations.has(calculation)}<div><a href={link({ view: 'calculation', calculation })}>Show the calculation<span class="hidden"> of {step.title}</span></a></div>{:else if step.status !== 'RUNNING'}<span class="quiet">The calculation is not in the memory of the server now.</span>{/if}{/if}</td>
        <td>{workflows.taskText(step.task)}</td>
        <td class="text">{run.appliesTo ? workflows.afterText(step, run.steps) || 'the start' : ''}</td>
        <td class="number">{workflows.durationOf(step, now)}</td>
        <td>{workflows.attemptText(step)}</td>
        <td>{#if may('EDIT') && workflows.mayRepeat(run, step)}<button type="button" class="plain" disabled={Boolean(task.text)} onclick={() => { again = { from: step.id } }}>Do again …<span class="hidden"> {step.title}</span></button>{/if}</td></tr>
    {/each}
  </Table>

  <details>
    <summary>History ({run.history.length} entries)</summary>
    <Table label="History" columns={['Time', 'Entry', 'Person', 'Reason']}>
      {#each run.history as entry (entry.number)}
        <tr><th scope="row"><Time time={entry.at} /></th><td class="text">{workflows.entryText(entry, run.steps)}{entry.attempt > 1 ? ` (attempt ${entry.attempt})` : ''}</td><td>{entry.person ?? ''}</td><td class="text wide">{entry.message ?? ''}</td></tr>
      {/each}
    </Table>
  </details>
  <CancelRun bind:run={canceled} cancel={(chosen) => act('Cancel the run', () => workflows.cancelRun(chosen))} />
  <Modal size="sm" open={Boolean(again)} modalHeading={again?.from ? 'Do these steps again?' : 'Continue the run?'} primaryButtonText={again?.from ? 'Do them again' : 'Continue'} secondaryButtonText="Close"
    on:click:button--secondary={() => { again = null }} on:close={() => { again = null }} on:submit={() => { const chosen = again; again = null; if (chosen) act('Continue the run', () => workflows.continueRun(run, chosen.from)) }}>
    <p>These steps start again with the newest data:</p>
    <ul>{#each again ? workflows.stepsAgain(run, again.from) : [] as step (step.id)}<li>{step.title}</li>{/each}</ul>
    <p>The run uses the same inputs and its own copy of the definition{getSession().login ? '. It has the permissions of the workflow, and not your permissions' : ''}. To change an input or to use a newer definition, start a new run.</p>
  </Modal>
{/if}
