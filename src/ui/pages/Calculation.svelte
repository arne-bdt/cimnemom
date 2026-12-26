<script>
  import { Button, Checkbox, InlineLoading, Select, SelectItem, TextInput } from 'carbon-components-svelte'
  import { may, mayChange, whoChanges } from '../lib/access.js'
  import * as calculations from '../lib/calculations.js'
  import { merge } from '../lib/changes.js'
  import * as model from '../lib/model.js'
  import { rememberGrid } from '../lib/projects.js'
  import { createBranch, deleteBranch, discardEdit, problemOfBranch } from '../lib/session.js'
  import { CALCULATION, settingOf } from '../lib/settings.js'
  import { Task } from '../lib/task.svelte.js'
  import { openContext } from '../lib/view.js'
  import ContextForm from '../parts/ContextForm.svelte'
  import Gaps from '../parts/Gaps.svelte'
  import Loader from '../parts/Loader.svelte'
  import Parameters from '../parts/Parameters.svelte'
  import Problem from '../parts/Problem.svelte'
  import Table from '../parts/Table.svelte'
  import Time from '../parts/Time.svelte'
  let { selection, data, navigate, reload, settings } = $props()
  const setting = $derived(settingOf(settings.list, CALCULATION))
  const task = new Task(() => reload(), 'The data changed in a different window. The page shows the newest data now.')
  let authority = $state('')
  let isIncomplete = $state(false)
  let newBranch = $state('')
  /** The values on the page. The service gets them at the start of a calculation. */
  let edited = $state.raw({})
  /** The newest status of each calculation that this page follows. */
  let states = $state.raw({})
  let list = $state.raw(null)
  let followProblem = $state.raw(null)
  const link = (change) => model.writeSelection({ ...selection, ...model.NO_DETAILS, ...change })

  const load = $derived.by(() => {
    const [now, current] = [data, { ...selection }]
    return async (signal) => {
      const [modules, opened] = await Promise.all([calculations.readModules(signal), openContext(now, current, signal)])
      return { modules, report: opened.report, owners: [...new Set(opened.report.models.filter((item) => item.data.startsWith('cgmes:model:')).map((item) => item.mas))].sort() }
    }
  })
  $effect(() => {
    const [base, request] = [data.base, new AbortController()]
    calculations.readCalculations(base, request.signal).then((found) => {
      list = found
      for (const item of found) {
        if (!calculations.isDone(item)) calculations.follow(base, item, tell, request.signal).catch(fail(request.signal))
      }
    }).catch(fail(request.signal))
    return () => request.abort()
  })
  const tell = (state) => { states = { ...states, [state.id]: state } }
  const fail = (signal) => (error) => { if (!signal.aborted) followProblem = error }
  const newest = $derived((list ?? []).map((item) => states[item.id] ?? item))
  const shown = $derived(newest.find((item) => item.id === selection.calculation) ?? newest[0])

  const stop = new AbortController()
  $effect(() => () => stop.abort())
  const start = (module, values) => task.run('Start', async () => {
    const parameters = calculations.changedValues(module, values)
    const next = calculations.withValues(setting.value, module, values)
    // The next calculation starts with the same choice.
    if (setting.canChange && JSON.stringify(next) !== JSON.stringify(setting.value)) settings.save(CALCULATION, next)
    const calculation = await calculations.startCalculation(data.base, selection, data.entries, { module: module.name, parameters, authority, incomplete: isIncomplete })
    list = [calculation, ...list ?? []]
    navigate({ calculation: calculation.id })
    calculations.follow(data.base, calculation, tell, stop.signal).catch(fail(stop.signal))
  })
  const open = (item) => {
    rememberGrid(item.branch, `the result of the power flow of ${model.showTime(item.created)}`, 'calculation')
    navigate({ ...model.NO_DETAILS, view: 'objects', at: `branch=${item.branch}`, into: '', mas: item.request.authorities, scenarioTime: item.request.scenarioTime ?? '' })
  }
  const adopt = (item, into, isNew) => task.run('Adopt', async () => {
    if (isNew) await createBranch(selection.dataset, into, item.from.startsWith('temporary-') ? item.commit : item.from)
    const { commit } = await merge(data.base, into, item.branch, { message: item.message }).catch(async (error) => {
      // After the user solves the problem, the name must be free again.
      if (isNew) await deleteBranch(selection.dataset, into).catch(() => {})
      throw error
    })
    navigate({ ...model.NO_DETAILS, view: 'commit', commit: commit.id, ...into === selection.at.slice(7) ? {} : { at: `branch=${into}`, into: '' } })
    reload()
  })
  const discard = (item) => task.run('Discard', async () => {
    await discardEdit(selection.dataset, item.branch)
    navigate({ calculation: '' })
    list = list.filter((other) => other.id !== item.id)
  })
</script>

<svelte:head><title>Power flow – {selection.dataset} – cimnemom</title></svelte:head>

<h1>Power flow</h1>
<ContextForm entries={data.entries} {selection} {navigate} isShort />
<Loader {load}>
  {#snippet children({ modules, report, owners })}
    {const module = $derived(calculations.chosenModule(modules, { ...setting.value, ...edited.module ? { module: edited.module } : {} }))}
    <Gaps {report} {selection} />
    {#if !modules.length}
      <p role="status">This installation has no module for calculations. The operator can add one.</p>
    {:else if !module}
      <p role="status">No module for calculations answers now. Tell the operator.</p>
    {:else if !may('EDIT')}
      <p>You do not have the right to start a calculation.</p>
    {:else}
      {const values = $derived(edited[module.name] ?? calculations.valuesOf(module, setting.value))}
      {const hasProblem = $derived(module.parameters.some((item) => calculations.problemOfValue(item, values[item.name])))}
      <div class="row">
        {#if modules.length > 1}
          <Select size="sm" labelText="Module" selected={module.name} on:update={(event) => { edited = { ...edited, module: event.detail } }}>
            {#each modules as item (item.name)}<SelectItem value={item.name} text={item.available ? item.title : `${item.name} (does not answer)`} disabled={!item.available} />{/each}
          </Select>
        {/if}
        {#if owners.length > 1}
          <Select size="sm" labelText="Authority of the result" selected={authority} on:update={(event) => { authority = event.detail }}>
            <SelectItem value="" text="Select an authority" />
            {#each owners as owner (owner)}<SelectItem value={owner} text={model.showAuthority(owner)} />{/each}
          </Select>
        {/if}
      </div>
      <Parameters {module} {values} onchange={(next) => { edited = { ...edited, [module.name]: next } }} />
      {#if report.missing.length}<Checkbox labelText="Calculate without the missing models" bind:checked={isIncomplete} />{/if}
      <div class="row">
        <Button size="small" disabled={Boolean(task.text) || hasProblem || owners.length > 1 && !authority || report.missing.length > 0 && !isIncomplete} on:click={() => start(module, values)}>Calculate the power flow</Button>
        <span class="quiet">{module.title}, {module.version}</span>
      </div>
    {/if}
  {/snippet}
</Loader>
{#if task.problem}<Problem error={task.problem} />{/if}
{#if followProblem}<Problem error={followProblem} />{/if}

{#if shown}
  {const target = $derived(calculations.targetOf(shown))}
  {const isDirect = $derived(target !== null && (target.startsWith('temporary-') || mayChange(target)))}
  {const branchProblem = $derived(problemOfBranch(newBranch.trim(), data.refs))}
  <section aria-label="Result">
    <h2>Result</h2>
    <p role="status">{#if !calculations.isDone(shown)}<InlineLoading description={`The calculation ${calculations.statusText(shown)} …`} />{/if}
      {#if shown.result?.converged}<strong class="good">The power flow has a solution.</strong>{:else if shown.status === 'FAILED'}<strong class="missing">There is no result.</strong> {shown.problem}{/if}</p>
    <dl class="facts">
      {#each shown.result?.values ?? [] as { name, value, unit }, index (index)}<div><dt>{name}</dt><dd>{value}{unit ? ` ${unit}` : ''}</dd></div>{/each}
      {#each calculations.stepsOf(shown) as [name, time] (name)}<div><dt>{name}</dt><dd>{time}</dd></div>{/each}
      <div><dt>Data</dt><dd>{shown.from.startsWith('temporary-') ? 'your changes' : shown.from}, <a href={link({ view: 'commit', commit: shown.commit })}><code>{shown.commit.slice(-8)}</code></a>, {calculations.inputsText(shown)}</dd></div>
      <div><dt>Parameters</dt><dd>{calculations.parametersText(shown)}</dd></div>
    </dl>
    {#if shown.status === 'DONE'}
      <p>Only you see this result. If you do not adopt it, the server deletes it after one day without use.</p>
      <div class="row">
        <Button size="small" on:click={() => open(shown)}>Open the result</Button>
        {#if isDirect}<Button size="small" kind="tertiary" disabled={Boolean(task.text)} on:click={() => adopt(shown, target, false)}>Adopt it into {target.startsWith('temporary-') ? 'your changes' : target}</Button>{/if}
        <Button size="small" kind="ghost" disabled={Boolean(task.text)} on:click={() => discard(shown)}>Discard</Button>
      </div>
      {#if !isDirect}
        {#if target}<p class="quiet">{whoChanges(target)}</p>{/if}
        <form class="row" onsubmit={(event) => { event.preventDefault(); if (!branchProblem) adopt(shown, newBranch.trim(), true) }}>
          <TextInput size="sm" labelText="Name of a new branch" bind:value={newBranch} invalid={Boolean(newBranch && branchProblem)} invalidText={branchProblem} />
          <Button size="small" kind="tertiary" type="submit" disabled={Boolean(task.text || branchProblem)}>Adopt it into the new branch</Button>
        </form>
      {/if}
    {/if}
  </section>
{/if}

{#if newest.length > 1}
  <section>
    <h2>Your calculations</h2>
    <Table label="Your calculations" columns={['Start', 'Status', 'Module', 'Data', 'Parameters']}>
      {#each newest as item (item.id)}
        <tr><th scope="row"><a href={link({ view: 'calculation', calculation: item.id })} aria-current={item.id === shown.id ? 'true' : undefined}><Time time={item.created} /></a></th><td><span class={calculations.statusKind(item)}>{calculations.statusText(item)}</span></td>
          <td>{item.request.module}</td><td>{calculations.inputsText(item)}</td><td class="text">{calculations.parametersText(item)}</td></tr>
      {/each}
    </Table>
  </section>
{/if}
