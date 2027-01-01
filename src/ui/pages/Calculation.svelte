<script>
  import { tick, untrack } from 'svelte'
  import { Button, Checkbox, InlineLoading, Select, SelectItem, TextInput } from 'carbon-components-svelte'
  import { may, mayChange, whoChanges } from '../lib/access.js'
  import * as calculations from '../lib/calculations.js'
  import { merge } from '../lib/changes.js'
  import { criticalTimes, figuresOfTimes } from '../lib/criticaltimes.js'
  import { writeOther } from '../lib/differences.js'
  import * as model from '../lib/model.js'
  import { rememberGrid } from '../lib/projects.js'
  import * as studies from '../lib/studies.js'
  import { createBranch, deleteBranch, problemOfBranch, readEdits } from '../lib/session.js'
  import { CALCULATION, settingOf } from '../lib/settings.js'
  import { Task } from '../lib/task.svelte.js'
  import { openContext } from '../lib/view.js'
  import { keep } from '../lib/way.svelte.js'
  import Gaps from '../parts/Gaps.svelte'
  import MissingInputs from '../parts/MissingInputs.svelte'
  import Loader from '../parts/Loader.svelte'
  import Capacities from '../parts/Capacities.svelte'
  import CriticalTimes from '../parts/CriticalTimes.svelte'
  import Figures from '../parts/Figures.svelte'
  import GridState from '../parts/GridState.svelte'
  import Hint from '../parts/Hint.svelte'
  import Outages from '../parts/Outages.svelte'
  import Parameters from '../parts/Parameters.svelte'
  import PageParts from '../parts/PageParts.svelte'
  import Problem from '../parts/Problem.svelte'
  import Substitutes from '../parts/Substitutes.svelte'
  import Time from '../parts/Time.svelte'
  import TimeResults from '../parts/TimeResults.svelte'
  import Violations from '../parts/Violations.svelte'
  let { selection, data, navigate, reload, settings } = $props()
  const setting = $derived(settingOf(settings.list, CALCULATION))
  const task = new Task(() => reload(), 'The data changed in a different window. The page shows the newest data now.')
  let authority = $state('')
  let isIncomplete = $state(false)
  const timeChoice = keep('timeChoice', '')
  let newBranch = $state('')
  /** The values on the page. The service gets them at the start of a calculation. */
  let chosen = $state('')
  /** The function that the user selected for the next calculation. It applies until the page shows a different result. */
  let chosenFunction = $state.raw({ name: '', beside: '' })
  let edited = $state.raw({})
  /** The newest status of each calculation: from the list of the service, and from this page. */
  let states = $state.raw({})
  let list = $state.raw(null)
  let followProblem = $state.raw(null)
  const link = (change) => model.writeSelection({ ...selection, ...model.NO_DETAILS, ...change })

  /** The modules do not depend on the selected data. */
  let modules = null
  /** The same modules after their load. The part with a result does not wait for them. */
  let known = $state.raw([])
  const load = $derived.by(() => {
    const [now, current] = [data, { ...selection }]
    return async (signal) => {
      modules ??= calculations.readModules().catch((error) => { modules = null; throw error })
      const [found, opened] = await Promise.all([modules, openContext(now, current, signal)])
      known = found
      return { modules: found, report: opened.report, models: opened.report.models, owners: [...new Set(opened.report.models.filter((item) => item.data.startsWith('cgmes:model:')).map((item) => item.mas))].sort() }
    }
  })
  const choices = $derived(calculations.timeChoices(selection, data))
  /** After a change of the authorities, the same text can be missing. Then the selected time applies. */
  const times = $derived(choices.find(({ text }) => text === timeChoice.value) ?? choices[0])
  /** Without data with times, the user selects one time of the period. */
  const isFree = $derived(calculations.needsTime(selection, data))
  let typedTime = $state('')
  const freeTime = $derived(isFree ? typedTime || selection.scenarioTime || data.study.start : '')
  const hasWrongTime = $derived(isFree && !(Date.parse(data.study.start) <= Date.parse(freeTime) && Date.parse(freeTime) < Date.parse(data.study.end)))
  /** The user can go to a different page while a calculation starts. */
  let isGone = false
  $effect(() => () => { isGone = true })
  const tell = (state) => { states = { ...states, [state.id]: state } }
  /** After an interruption of the connection, the page continues. */
  async function follow(base, item, signal) {
    for (let state = item; !signal.aborted;) {
      try {
        await calculations.follow(base, state, (next) => { state = next; if (!signal.aborted) { tell(next); followProblem = null } }, signal)
        return
      } catch (error) {
        if (signal.aborted) return
        followProblem = error
        if (error.code !== 'no_answer') return
        await new Promise((next) => setTimeout(next, 3000))
      }
    }
  }
  $effect(() => {
    const [base, request] = [data.base, new AbortController()]
    calculations.readCalculations(base, request.signal).then((found) => {
      if (request.signal.aborted) return
      list = found.map((item) => item.id)
      states = { ...states, ...Object.fromEntries(found.map((item) => [item.id, item])) }
      followProblem = null
    }).catch((error) => { if (!request.signal.aborted) followProblem = error })
    return () => request.abort()
  })
  /** The calculations that started on this page after the last list. */
  let started = $state.raw([])
  let discarded = $state.raw([])
  const newest = $derived([...new Set([...started, ...list ?? []])].filter((id) => !discarded.includes(id)).map((id) => states[id]).filter(Boolean))
  const shown = $derived(selection.calculation ? newest.find((item) => item.id === selection.calculation) : newest[0])
  /** The user opened or closed the form beside this result. Without a choice, the form is only open if there is no result. */
  let formChoice = $state.raw(null)
  /** A link from the results asks for a new calculation. The old result must not hide the form. */
  let wantsForm = $state(selection.mode === 'new')
  $effect(() => { if (selection.mode === 'new') untrack(() => { openForm(); navigate({ mode: '' }, true) }) })
  function openForm(isWanted = true) {
    wantsForm = isWanted
    formChoice = null
  }
  const isFormOpen = $derived(formChoice && formChoice.beside === shown?.id ? formChoice.isOpen : wantsForm || !shown && Boolean(list || followProblem))
  let resultTitle = $state(null)
  let formTitle = $state(null)
  /** The form agrees with the result below it, until the user selects a different function. */
  const wantedFunction = $derived(chosenFunction.name && [undefined, shown?.id].includes(chosenFunction.beside) ? chosenFunction.name : shown?.request.function ?? '')
  /** A browser permits only some open requests. Thus the page follows only the calculation that the user sees. */
  const openId = $derived(shown && !calculations.isDone(shown) ? shown.id : '')
  $effect(() => {
    const [base, id, request] = [data.base, openId, new AbortController()]
    if (id) follow(base, untrack(() => states[id]), request.signal)
    return () => request.abort()
  })

  /** A report is large, thus the page reads it only when the user looks at it. */
  let reportProblem = $state.raw(null)
  const missingReport = $derived(shown && calculations.needsReport(shown) ? shown.id : '')
  $effect(() => {
    const [base, id, request] = [data.base, missingReport, new AbortController()]
    reportProblem = null
    if (id) calculations.readCalculation(base, { id }, request.signal).then((found) => { if (!request.signal.aborted) tell(found) }).catch((error) => { if (!request.signal.aborted) reportProblem = error })
    return () => request.abort()
  })

  // [impl->dsn~ui-missing-inputs~3]
  /** A module calculates also without some values, for example as if a load had no power. Nobody must read such a result as a safe one. */
  let inputs = $state.raw({ id: '', facts: null })
  const wantedInputs = $derived(shown && ['DONE', 'FAILED'].includes(shown.status) && data.session?.type === 'STUDY' ? shown.id : '')
  const missing = $derived(inputs.id === shown?.id ? inputs.facts : null)
  $effect(() => {
    const [base, id, request] = [data.base, wantedInputs, new AbortController()]
    if (!id) return
    const { commit, request: { authorities }, runs } = untrack(() => states[id])
    studies.readMissingAt(base, { commit, mas: authorities, times: runs.map(({ scenarioTime }) => scenarioTime ?? '') }, request.signal)
      .then((found) => { if (!request.signal.aborted) inputs = { id, facts: studies.summaryOfMissing(found) } }, () => {})
    return () => request.abort()
  })
  /** The result is only good if its inputs were complete and if it agrees with the present data. */
  let later = $state.raw({ id: '', isOld: false, isAdopted: false })
  const isOld = $derived(later.id === shown?.id && later.isOld)
  const isAdopted = $derived(later.id === shown?.id && later.isAdopted)
  $effect(() => {
    const [now, id, request] = [data, shown?.status === 'DONE' ? shown.id : '', new AbortController()]
    if (!id) return
    const item = untrack(() => states[id])
    calculations.laterFacts(now.base, item, calculations.targetOf(item, readEdits()), now.entries, request.signal).then((facts) => { if (!request.signal.aborted) later = { id, ...facts } }, () => {})
    return () => request.abort()
  })

  const start = (module, name, values, owner, incomplete) => task.run('Start', async () => {
    const parameters = calculations.changedValues(calculations.forFunction(module, name), values)
    const next = calculations.withValues(setting.value, module, values)
    // The next calculation starts with the same choice.
    if (setting.canChange && JSON.stringify(next) !== JSON.stringify(setting.value)) settings.save(CALCULATION, next)
    const calculation = await calculations.startCalculation(data.base, selection, data,
      { module: module.name, function: name, parameters, authority: owner, incomplete, times: freeTime ? [freeTime] : times?.times ?? [] })
    tell(calculation)
    started = [calculation.id, ...started]
    chosenFunction = { name: '', beside: '' }
    if (isGone) return
    openForm(false)
    navigate({ calculation: calculation.id })
    // The form closes now, with the button that had the focus.
    await tick()
    resultTitle?.focus()
  })
  /** Each page then tells that the user sees a result, and how to go back. */
  const remember = (item) => rememberGrid(item.branch, `the result of the power flow of ${model.showTime(item.created)}`, 'calculation')
  /** Where the drawing of a result begins: at the object with the largest violation. The page of the drawing finds the diagram. */
  const drawingOf = (item, run, object = calculations.limitsOfRuns([run])?.[0]) => ({ ...model.NO_DETAILS, view: 'diagram', at: item.branch ? `branch=${item.branch}` : `commit=${item.commit}`, into: '', mas: item.request.authorities,
    scenarioTime: object?.time ?? run.scenarioTime ?? '', with: object?.object ?? '', mode: item.branch ? calculations.modeFor(object) : '' })
  const open = (item, run, view) => {
    remember(item)
    navigate({ ...model.NO_DETAILS, view, at: `branch=${item.branch}`, into: '', mas: item.request.authorities, scenarioTime: run.scenarioTime ?? '' })
  }
  /** Compare a result with the previous one or with the data before the calculation. For a time without a solution, compare the inputs with the time before. */
  const compare = (item, run) => task.run('Compare', async () => {
    const previous = await calculations.readPrevious(data.base, item, run)
    if (isGone) return
    if (item.branch) remember(item)
    navigate({ ...model.NO_DETAILS, view: 'differences', at: item.branch ? `branch=${item.branch}` : `commit=${item.commit}`, into: '', mas: item.request.authorities, scenarioTime: run.scenarioTime ?? '',
      with: item.branch && run.status === 'DONE' ? writeOther({ at: previous ? `branch=${previous.branch}` : `commit=${item.commit}`, scenarioTime: run.scenarioTime ?? '', mas: [] }) : '' })
  })
  const adopt = (item, into, isNew) => task.run('Adopt', async () => {
    const reason = await calculations.reasonAgainstAdopt(data.base, item, calculations.targetOf(item, readEdits()))
    if (reason) throw new Error(reason)
    if (isNew) await createBranch(selection.dataset, into, item.from.startsWith('temporary-') ? item.commit : item.from)
    const { commit } = await merge(data.base, into, item.branch, { message: item.message }).catch(async (error) => {
      // After the user solves the problem, the name must be free again.
      if (isNew) await deleteBranch(selection.dataset, into).catch(() => {})
      throw error
    })
    const edit = readEdits().find((other) => other.dataset === selection.dataset && other.branch === into)
    navigate({ ...model.NO_DETAILS, view: 'commit', commit: commit.id, ...into === selection.at.slice(7) ? {} : { at: `branch=${into}`, into: edit?.into ?? '' } })
    reload()
  })
  const stop = (item) => task.run('Stop', async () => tell(await calculations.stop(data.base, item)))
  const discard = (item) => task.run('Discard', async () => {
    await calculations.discard(data.base, item)
    discarded = [...discarded, item.id]
    navigate({ calculation: '' })
  })
</script>

<svelte:head><title>Calculations – {selection.dataset} – cimnemom</title></svelte:head>

<h1>Calculations</h1>
<PageParts {selection} />
<!-- The result is more important than the form for the next calculation. The line of the form is there before the data arrives, thus nothing moves. -->
<details class="selection new-calculation" open={isFormOpen} ontoggle={(event) => { if (event.currentTarget.open !== isFormOpen) formChoice = { beside: shown?.id, isOpen: event.currentTarget.open } }}>
<summary bind:this={formTitle}>New calculation</summary>
{#if data.session?.type === 'STUDY' && data.entries.length}<MissingInputs selection={freeTime ? { ...selection, scenarioTime: freeTime } : selection} {data} />{/if}
<Loader {load} title="The modules for calculations did not load">
  {#snippet children({ modules, report, owners, models })}
    {const module = $derived(calculations.chosenModule(modules, { ...setting.value, ...chosen ? { module: chosen } : {} }))}
    <Gaps {report} {selection} />
    {#if !modules.length}
      <p role="status">This installation has no module for calculations. The operator can add one.</p>
    {:else if !module}
      <p role="status">No module for calculations answers now. Tell the operator.</p>
    {:else if !may('EDIT')}
      <p>You do not have the right to start a calculation.</p>
    {:else}
      {const name = $derived(module.functions.includes(wantedFunction) ? wantedFunction : module.functions[0])}
      {const form = $derived(calculations.forFunction(module, name))}
      {const isFlow = $derived(name === 'POWER_FLOW')}
      {const values = $derived(edited[module.name] ?? calculations.valuesOf(module, setting.value))}
      {const hasProblem = $derived(form.parameters.some((item) => calculations.problemOfValue(item, values[item.name])))}
      {const owner = $derived(calculations.authorityOf(authority, owners, newest, models))}
      {const isMissing = $derived(report.missing.length > 0 || report.missingObjects?.length > 0)}
      {const reasons = $derived(calculations.reasonsAgainstStart({ hasProblem, hasWrongTime, needsOwner: isFlow && owners.length > 1 && !owner, needsPermission: isMissing && !isIncomplete }))}
      <div class="row top">
        {#if module.functions.length > 1}
          <Select size="sm" labelText="Calculation" selected={name} on:update={(event) => { if (event.detail !== name) chosenFunction = { name: event.detail, beside: shown?.id } }}>
            {#each module.functions as item (item)}<SelectItem value={item} text={calculations.functionText(item)} />{/each}
          </Select>
        {/if}
        {#if isFree}<div class="bx--form-item"><label class="bx--label" for="calculation-time">Time</label>
            <input class="bx--text-input bx--text-input--sm" id="calculation-time" type="datetime-local" min={studies.toLocal(data.study.start)} value={studies.toLocal(freeTime)} onchange={(event) => { typedTime = studies.toUtc(event.currentTarget.value) }} /></div>
        {:else if choices.length}
          <Select size="sm" labelText="Times" selected={times.text} on:update={(event) => { timeChoice.value = event.detail }}>
            {#each choices as { text } (text)}<SelectItem value={text} {text} />{/each}
          </Select>
        {/if}
        {#if modules.length > 1}
          <Select size="sm" labelText="Module" selected={module.name} on:update={(event) => { chosen = event.detail }}>
            {#each modules as item (item.name)}<SelectItem value={item.name} text={item.available ? item.title : `${item.name} (does not answer)`} disabled={!item.available} />{/each}
          </Select>
        {/if}
        {#if isFlow && owners.length > 1}
          <Select size="sm" labelText="Authority of the result" selected={owner} on:update={(event) => { authority = event.detail }}>
            <SelectItem value="" text="Select an authority" />
            {#each owners as owner (owner)}<SelectItem value={owner} text={model.showAuthority(owner)} />{/each}
          </Select>
        {/if}
      </div>
      {#if name === 'CAPACITY'}<p>Free capacity at each voltage level, without outages (N-0) <Hint about="this calculation">The module adds a new connection at each voltage level, one after the other. It increases the power until a limit is violated. The result is a report, and the data stays the same. It does not examine the failure of an element.</Hint></p>
      {:else if !isFlow}<p>Failure of each line, transformer and generator <Hint about="this calculation">The module examines what happens if one element fails. The result is a report, and the data stays the same.</Hint></p>{/if}
      <Parameters module={form} {values} about={`Module: ${module.title}, ${module.version}`} onchange={(next) => { edited = { ...edited, [module.name]: next } }} />
      {#if isMissing}<Checkbox labelText="Calculate without the missing data" bind:checked={isIncomplete} />{/if}
      <div class="row">
        <Button size="small" disabled={Boolean(task.text || reasons)} on:click={() => start(module, name, values, isFlow ? owner : '', isMissing && isIncomplete)}>Calculate</Button>
        <span role="status">{reasons}</span>
      </div>
    {/if}
  {/snippet}
</Loader>
</details>
{#if task.problem}<Problem error={task.problem} />{/if}
{#if followProblem}<Problem error={followProblem} title="The state of the calculation did not load" />{/if}

{#if selection.calculation && list && !shown}<p role="status">This calculation does not exist any more. The server keeps calculations only until its next start. If there are too many or too large ones, it deletes the oldest ones earlier.</p>{/if}
{#if shown}
  {const target = $derived(calculations.targetOf(shown, readEdits()))}
  {const isEdit = $derived(target?.startsWith('temporary-'))}
  {const isDirect = $derived(target !== null && (isEdit || mayChange(target)))}
  {const branchProblem = $derived(problemOfBranch(newBranch.trim(), data.refs))}
  {const progress = $derived(calculations.progressOf(shown))}
  {const run = $derived(shown.runs[0])}
  {const values = $derived(calculations.valuesOfRuns(shown.runs))}
  {const outages = $derived(calculations.outagesOfRuns(shown.runs))}
  {const capacities = $derived(calculations.capacitiesOfRuns(shown.runs))}
  <!-- The other functions examine something else: their reports have their own worst times. -->
  {const critical = $derived(calculations.isReport(shown) ? null : criticalTimes(shown.runs))}
  {const figures = $derived(critical ? figuresOfTimes(shown, critical) : calculations.figuresOf(shown))}
  {const part = $derived(calculations.isDone(shown) ? null : calculations.partOf(shown))}
  {const isSafe = $derived(Boolean(missing?.isComplete || data.session?.type !== 'STUDY') && !isOld)}
  {const inputOf = $derived((item) => link({ view: 'object', object: item.object, at: `commit=${shown.commit}`, into: '', mas: shown.request.authorities, scenarioTime: item.time ?? run.scenarioTime ?? '' }))}
  {const isStored = $derived(shown.status === 'DONE' && Boolean(shown.branch))}
  {const linkOfResult = $derived((item) => calculations.isReport(shown) ? inputOf(item) : isStored ? link({ view: 'object', object: item.object, at: `branch=${shown.branch}`, into: '', mas: shown.request.authorities, scenarioTime: item.time ?? '' }) : '')}
  {const drawing = $derived((item) => link(drawingOf(shown, run, item)))}
  <section aria-label="Result">
    <h2 bind:this={resultTitle} tabindex="-1">{calculations.functionText(shown.request.function)}</h2>
    {const different = $derived(calculations.differentInputs(shown, selection, data))}
    <p class="inputs">Data: {isEdit ? 'your changes' : target ?? 'a fixed version'}, {calculations.inputsText(shown)} <span class="quiet">· Started <Time time={shown.created} /></span>{#if different.length}<br /><strong class="outdated"><span aria-hidden="true">▲</span> The bar shows a different {different.join(', ')}</strong>{/if}</p>
    <!-- A screen reader reads each change here. Thus the progress is next to it. -->
    <div class="row centered">
      <div role="status">{#if !calculations.isDone(shown)}<InlineLoading description={shown.status === 'WAITING' ? 'Waiting' : 'Running'} />
        {:else if shown.status === 'STOPPED'}<strong class="outdated">{progress.all > 1 ? `Stopped. ${progress.text}.` : 'The calculation was stopped.'}</strong>
        {:else if progress.all > 1}<strong class={progress.failed ? 'missing' : { good: isSafe }}>{progress.text}.</strong>
        {:else if shown.status === 'FAILED'}<strong class="missing">There is no result.</strong> {run.problem}
        {:else if outages}<strong class={outages.length ? 'missing' : { good: isSafe }}>{outages.length ? 'Some outages cause a problem.' : 'No outage causes a problem.'}</strong>
        {:else if run.result?.converged && !calculations.isReport(shown)}<strong class={{ good: isSafe }}>The power flow has a solution.</strong>{/if}</div>
      {#if part}<label class="progress"><progress value={part.done} max={part.all}></progress> {part.text}</label>
      {:else if !calculations.isDone(shown)}<span>The module {calculations.statusText(shown)}{run.problem ? `: ${run.problem}` : ''}.</span>{/if}
      {#if isOld}<span role="status"><strong class="outdated"><span aria-hidden="true">▲</span> The data changed after this calculation.</strong> <button type="button" class="plain" onclick={() => { openForm(); tick().then(() => { formTitle?.focus(); formTitle?.scrollIntoView({ block: 'center' }) }) }}>Calculate again</button></span>{/if}
      {#if missing?.worst}<MissingInputs selection={{ ...selection, at: `commit=${shown.commit}`, into: '', mas: shown.request.authorities, scenarioTime: missing.worst.scenarioTime ?? '' }} {data} given={missing.worst} times={shown.runs.length > 1 ? `at ${missing.times} of ${shown.runs.length} times` : ''} />{/if}
      {#if missing?.substitutes.length}<div><Substitutes groups={missing.substitutes} /></div>{/if}
      {#if missing?.failed}<strong class="outdated"><span aria-hidden="true">▲</span> The page could not examine if the inputs are complete{shown.runs.length > 1 ? ` at ${missing.failed} of ${shown.runs.length} times` : ''}</strong>{/if}
    </div>
    <Figures {figures} />
    {#if reportProblem}<Problem error={reportProblem} title="The report did not load" />{:else if missingReport}<InlineLoading description="Reading the report …" />{/if}
    {#if shown.status === 'DONE'}<p>{isAdopted ? `The result is in ${isEdit ? 'your changes' : target}.` : shown.branch ? 'Only for you, not saved. Adopt it to keep it. If nobody uses it for some time, the server deletes it.' : 'Only for you. The server keeps this report until its next start.'}</p>{/if}
    <div class="row">
      {#if shown.status === 'DONE' && shown.branch}
        {#if progress.all === 1}
          <Button size="small" on:click={() => open(shown, run, 'objects')}>Open<span class="hidden">{' '}the result</span></Button>
          <Button size="small" kind="tertiary" on:click={() => { remember(shown); navigate(drawingOf(shown, run)) }}>Diagram</Button>
        {/if}
        {#if isDirect && !isAdopted}<Button size="small" kind="tertiary" disabled={Boolean(task.text)} on:click={() => adopt(shown, target, false)}>Adopt into {isEdit ? 'your changes' : target}</Button>{/if}
        {#if progress.all === 1}<Button size="small" kind="ghost" disabled={Boolean(task.text)} on:click={() => compare(shown, run)}>Compare</Button>{/if}
      {/if}
      <!-- The second part of a double click must not discard the calculation. -->
      <Button size="small" kind="danger-ghost" on:click={(event) => { if (!task.text && event.detail < 2) (calculations.isDone(shown) ? discard : stop)(shown) }}>{calculations.isDone(shown) ? 'Discard' : 'Stop'}</Button>
    </div>
    {#if shown.status === 'DONE' && shown.branch && !isDirect}
      {#if target}<p class="quiet">{whoChanges(target)}</p>{/if}
      <form class="row" onsubmit={(event) => { event.preventDefault(); if (!branchProblem) adopt(shown, newBranch.trim(), true) }}>
        <TextInput size="sm" labelText="Name of a new branch" bind:value={newBranch} invalid={Boolean(newBranch && branchProblem)} invalidText={branchProblem} />
        <Button size="small" kind="tertiary" type="submit" disabled={Boolean(task.text || branchProblem)}>Adopt<span class="hidden">{' '}into the new branch</span></Button>
      </form>
    {/if}
    <details>
      <summary>Details</summary>
      <dl class="facts">
        <div><dt>Commit</dt><dd><a href={link({ view: 'commit', commit: shown.commit })}><code>{shown.commit.slice(-8)}</code></a></dd></div>
        <div><dt>Module</dt><dd>{shown.request.module}</dd></div>
        <div><dt>Parameters</dt><dd>{calculations.parametersText(shown)}</dd></div>
        {#each calculations.detailsOf(progress.all === 1 ? run.result?.values ?? [] : values.same, figures) as { name, value, unit }, index (index)}<div><dt>{calculations.titleOfValue(name)}</dt><dd>{value}{unit ? ` ${unit}` : ''}</dd></div>{/each}
        {#if progress.all === 1}
          {#each calculations.stepsOf(run) as [name, time] (name)}<div><dt>{name}</dt><dd>{time}</dd></div>{/each}
        {/if}
      </dl>
    </details>
    {#if outages}<Outages runs={shown.runs} linkOf={inputOf} {drawing} setting={calculations.settingOf(known, shown, 'max-outages')} settingForLimits={calculations.settingOf(known, shown, 'max-outage-violations')} />{/if}
    {#if capacities}<Capacities places={capacities} isMany={shown.runs.length > 1} absent={calculations.absentPlaces(shown.runs)} linkOf={inputOf} />{/if}
    {#if critical}
      <!-- The selection of a time belongs to one calculation. -->
      {#key shown.id}
      <CriticalTimes {critical} isComplete={isSafe} selected={selection.time} onselect={(time) => navigate({ time }, true)} setting={calculations.settingOf(known, shown, 'max-violations')} linkOf={linkOfResult} onopen={() => remember(shown)}>
        {#snippet actions({ run: item, time })}{#if isStored && item.status === 'DONE'}
          <Button size="small" kind="tertiary" on:click={() => open(shown, item, 'objects')}>Open<span class="hidden">{` the result at ${model.showTime(time)}`}</span></Button>
          <Button size="small" kind="ghost" on:click={() => { remember(shown); navigate(drawingOf(shown, item)) }}>Diagram</Button>
        {/if}{/snippet}
      </CriticalTimes>
      {/key}
    {/if}
    <Violations runs={shown.runs} isCertain={isSafe} title={capacities ? 'Violated limits without a new connection' : outages ? 'Violated limits without an outage' : undefined} onopen={() => shown.branch && remember(shown)} drawing={calculations.isReport(shown) || isStored ? drawing : null} linkOf={linkOfResult} hasPeriods={Boolean(critical)} setting={calculations.settingOf(known, shown, 'max-violations')} />
    {#if isStored && !calculations.isReport(shown)}{#key shown.id}<GridState {data} selection={{ ...selection, ...model.NO_DETAILS, at: `branch=${shown.branch}`, into: '', mas: shown.request.authorities, start: '', version: '' }}
      place={selection} onplace={(change) => navigate(change, true)}
      times={shown.runs.filter(({ status }) => status === 'DONE').map(({ scenarioTime }) => scenarioTime ?? '')} hasReport onopen={() => remember(shown)} />{/key}{/if}
    {#if progress.all > 1}{#key shown.id}<TimeResults calculation={shown} {critical} columns={values.different} onopen={(item) => open(shown, item, 'objects')} oncompare={(item) => compare(shown, item)} />{/key}{/if}
  </section>
{/if}
