<script>
  import { tick } from 'svelte'
  import { Button, InlineLoading, Select, SelectItem } from 'carbon-components-svelte'
  import { may } from '../lib/access.js'
  import * as calculations from '../lib/calculations.js'
  import * as model from '../lib/model.js'
  import { Task } from '../lib/task.svelte.js'
  import { keep } from '../lib/way.svelte.js'
  import PageParts from '../parts/PageParts.svelte'
  import Problem from '../parts/Problem.svelte'
  import Table from '../parts/Table.svelte'
  import Time from '../parts/Time.svelte'
  let { selection } = $props()
  // The tag of the design item is in the file calculations.js.
  const FIRST = 50
  const INTERVAL = 5000
  let list = $state.raw(null)
  let problem = $state.raw(null)
  let chosen = $state('')
  const isAll = keep('isAll', false)
  let ends = $state('')
  let heading
  const task = new Task(() => refresh(), 'The list changed. Try again.')
  const found = $derived((list ?? []).filter((item) => !chosen || calculations.stateOf(item) === chosen))
  const rows = $derived(isAll.value ? found : found.slice(0, FIRST))
  const isOpen = $derived((list ?? []).some((item) => !calculations.isDone(item)))
  /** The other data of the address belongs to a different dataset. */
  const linkOf = (item) => model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'calculation', dataset: item.dataset, at: '', into: '', mas: item.authorities, scenarioTime: '', start: '', version: '', calculation: item.id })

  /** Only the newest request can change the list. */
  let request = new AbortController()
  let isReading = false
  async function refresh() {
    request.abort()
    const { signal } = request = new AbortController()
    isReading = true
    try {
      const next = await calculations.readOverview(signal)
      if (signal.aborted) return
      ends = calculations.endsOf(list ?? [], next) || ends
      list = next
      problem = null
    } catch (error) {
      if (!signal.aborted) problem = error
    }
    if (!signal.aborted) isReading = false
  }
  $effect(() => { refresh(); return () => request.abort() })
  $effect(() => {
    if (!isOpen) return
    const look = () => { if (!document.hidden && !isReading) refresh() }
    const timer = setInterval(look, INTERVAL)
    document.addEventListener('visibilitychange', look)
    return () => { clearInterval(timer); document.removeEventListener('visibilitychange', look) }
  })

  const act = (item) => task.run('Change', async () => {
    const isDone = calculations.isDone(item)
    try {
      await (isDone ? calculations.discard : calculations.stop)(calculations.baseOf(item), item)
    } finally {
      await refresh()
      await tick()
      // The row with the focus possibly disappeared.
      if (document.activeElement === document.body) heading?.focus()
    }
  })
</script>

<svelte:head><title>Your calculations – cimnemom</title></svelte:head>

<h1 bind:this={heading} tabindex="-1">Your calculations</h1>
{#if may('EDIT')}<PageParts {selection} />{/if}
{#if problem}<Problem error={problem} title="The list did not load" />{/if}
{#if task.problem}<Problem error={task.problem} />{/if}
<div role="status" class="hidden">{ends}</div>
{#if !list}
  {#if !problem}<InlineLoading description="Loading …" />{/if}
{:else if !list.length}
  <p>You have no calculations. The server keeps them only until its next start.</p>
{:else}
  <div class="filter">
    <Select inline size="sm" labelText="Status" selected={chosen} on:update={(event) => { chosen = event.detail }}>
      {#each calculations.stateChoices(list) as [value, text] (value)}<SelectItem {value} {text} />{/each}
    </Select>
  </div>
  {#if !found.length}<p>No calculation has this status.</p>{:else}
    <Table label="Your calculations" columns={['Calculation', 'Status', 'Action', 'Start', { text: 'Duration (h:min:s)', isNumber: true }, 'Dataset', 'Data']}>
      {#each rows as item (item.id)}
        {const status = $derived(calculations.stateOf(item))}
        <tr><th scope="row"><a href={linkOf(item)}>{calculations.functionText(item.function)}<span class="hidden"> of {model.showTime(item.created)}</span></a></th>
          <td class="text"><span class={calculations.STATES[status]}>{status}</span>{calculations.detailOf(item)}</td>
          <!-- The second part of a double click must not discard the calculation. -->
          <td>{#if may('EDIT')}<button type="button" class="plain" onclick={(event) => { if (!task.text && event.detail < 2) act(item) }}>{calculations.isDone(item) ? 'Discard' : 'Stop'}<span class="hidden"> {calculations.titleOf(item.function, item.created)}</span></button>{/if}</td>
          <td><Time time={item.created} /></td><td class="number">{calculations.durationText(item.milliseconds)}</td><td>{item.dataset}</td><td class="text wide">{calculations.dataText(item)}</td></tr>
      {/each}
    </Table>
    {#if found.length > rows.length}<Button size="small" kind="ghost" on:click={() => { isAll.value = true }}>Show all {found.length}</Button>{/if}
  {/if}
{/if}
