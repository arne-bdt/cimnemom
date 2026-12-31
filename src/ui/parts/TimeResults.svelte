<script>
  import { Button, Select, SelectItem } from 'carbon-components-svelte'
  import * as calculations from '../lib/calculations.js'
  import { worstFirst } from '../lib/criticaltimes.js'
  import { showTime } from '../lib/model.js'
  import { keep } from '../lib/way.svelte.js'
  import Table from './Table.svelte'
  import Time from './Time.svelte'
  /** The values of all times. After the end of a power flow, the worst time is the first one. The text "absent" replaces the status of a failure if there was no calculation. */
  let { calculation, critical, columns, onopen, oncompare = null, absent = '' } = $props()
  // Also a day with 25 hours is complete.
  const FIRST = 25
  let chosen = $state('')
  const sequence = $derived(!critical ? 'time' : chosen || (calculations.isDone(calculation) ? 'worst' : 'time'))
  const sorted = $derived(sequence === 'worst' ? worstFirst(critical.times).map(({ index }) => index) : calculation.runs.map((_, index) => index))
  const isAll = keep('times-all', false)
  const rows = $derived((isAll.value ? sorted : sorted.slice(0, FIRST)).map((index) => ({ index, item: calculation.runs[index] })))
</script>

<h3>Key figures of each time</h3>
{#if critical}
  <div class="filter"><Select inline size="sm" labelText="Sequence" selected={sequence} on:update={(event) => { chosen = event.detail }}><SelectItem value="worst" text="Worst time first" /><SelectItem value="time" text="By time" /></Select></div>
{/if}
<Table label="Results of the times" columns={['Time', 'Status', ...columns.map(({ name, unit, isNumber }) => ({ text: unit ? `${calculations.titleOfValue(name)} (${unit})` : calculations.titleOfValue(name), isNumber })), '']}>
  {#each rows as { item, index } (item.id)}
    <tr><th scope="row"><Time time={item.scenarioTime} /></th><td><span class={calculations.statusKind(item)}>{absent && item.status === 'FAILED' ? absent : calculations.statusText(item)}</span>{item.problem ? ` – ${item.problem}` : ''}</td>
      {#each columns as { name, isNumber } (name)}<td class={{ number: isNumber }}>{calculations.valueOfRun(item, name)}</td>{/each}
      <td>{#if item.status === 'DONE' && calculation.branch}<button type="button" class="plain" onclick={() => onopen(item)}>Open<span class="hidden"> the result of {showTime(item.scenarioTime)}</span></button>{:else if item.status === 'FAILED' && index && oncompare}<button type="button" class="plain" onclick={() => oncompare(item)}>Compare<span class="hidden"> {showTime(item.scenarioTime)}</span> with the time before</button>{/if}</td></tr>
  {/each}
</Table>
{#if sorted.length > rows.length}<Button size="small" kind="ghost" on:click={() => { isAll.value = true }}>Show all {sorted.length} times</Button>{/if}
