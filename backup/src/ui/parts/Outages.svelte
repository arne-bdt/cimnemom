<script>
  import { Button } from 'carbon-components-svelte'
  import * as calculations from '../lib/calculations.js'
  import { adviceFor } from '../lib/limits.js'
  import { showNumber } from '../lib/units.js'
  import { keep } from '../lib/way.svelte.js'
  import Table from './Table.svelte'
  import Time from './Time.svelte'
  /** The outages with a problem, the most serious ones first. The functions linkOf and drawing give the addresses of an object and of its place on a diagram. The two settings are the ones for the number of outages, and of violated limits for each outage. */
  let { runs, linkOf, drawing, setting = '', settingForLimits = '' } = $props()
  const FIRST = 20
  const found = $derived(calculations.outagesOfRuns(runs))
  const isMany = $derived(runs.length > 1)
  const isAll = keep('outages-all', false)
  const rows = $derived(isAll.value ? found : found?.slice(0, FIRST) ?? [])
</script>

{#if found?.length}
  <h3>Outages with a problem</h3>
  {#each calculations.absentOutages(runs, setting) as text (text)}<p class="problem">{text}</p>{/each}
  <Table label="Outages with a problem" columns={['Element that fails', 'Diagram', 'Type', 'Problem', 'Worst violation', { text: 'Value / limit (%)', isNumber: true }, { text: 'Lost load (MW)', isNumber: true },
    ...isMany ? ['Worst time', { text: 'Number of times', isNumber: true }] : []]}>
    {#each rows as item (item.object)}
      {const [worst, ...others] = $derived(item.violations)}
      <tr><th scope="row"><a href={linkOf(item)}>{item.name}</a></th><td><a href={drawing({ object: item.object, time: item.time })}>Show<span class="hidden">{` ${item.name} on a diagram`}</span></a></td><td>{calculations.outageKind(item)}</td>
        <td class={{ missing: item.status === 'NO_SOLUTION' }}>{calculations.outageProblem(item)}</td>
        <td>{#if worst}<a href={linkOf(worst)}>{worst.name}</a>{#if others.length}<details><summary>{item.count - 1} more</summary>
            <ul>{#each others as other (other.object + other.kind)}<li><a href={linkOf(other)}>{other.name}</a>: {calculations.problemText(other)}, {showNumber(String(other.value))} {other.unit}, {other.percent.toFixed(1)} %</li>{/each}</ul>
            {#if item.count > item.violations.length}<p class="quiet">The list contains only the {item.violations.length} largest ones.{settingForLimits ? ` ${adviceFor(settingForLimits)}` : ''}</p>{/if}</details>{:else if item.count > 1}<p class="quiet">{item.count - 1} more. {settingForLimits ? adviceFor(settingForLimits) : ''}</p>{/if}{/if}</td>
        <td class="number">{worst ? worst.percent.toFixed(1) : ''}</td><td class="number">{item.lostLoad ? showNumber(String(item.lostLoad)) : ''}</td>
        {#if isMany}<td><Time time={item.time} /></td><td class="number">{item.times}</td>{/if}</tr>
    {/each}
  </Table>
  {#if found.length > FIRST && !isAll.value}<Button size="small" kind="ghost" on:click={() => { isAll.value = true }}>Show all {found.length}</Button>{/if}
{/if}
