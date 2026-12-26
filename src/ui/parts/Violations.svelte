<script>
  import { Button } from 'carbon-components-svelte'
  import * as calculations from '../lib/calculations.js'
  import { showNumber } from '../lib/units.js'
  import Table from './Table.svelte'
  import Time from './Time.svelte'
  /** The violated limits of all runs. The function linkOf gives the address of an object in the result, or an empty text while there is no stored result. */
  let { runs, linkOf, onopen, title = 'Violated limits' } = $props()
  const FIRST = 20
  const found = $derived(calculations.limitsOfRuns(runs))
  const isMany = $derived(runs.length > 1)
  let isAll = $state(false)
  const rows = $derived(isAll ? found : found?.slice(0, FIRST) ?? [])
  const hasTime = $derived(found?.some((item) => item.permittedSeconds !== null))
</script>

{#if found}
  <h3>{title}</h3>
  {#if !found.length}<p class="good">The result agrees with all limits in the data.</p>
  {:else}
    <Table label={title} columns={['Object', 'Problem', { text: 'Value', isNumber: true }, { text: 'Limit', isNumber: true }, 'Unit', { text: 'Relative to the limit (%)', isNumber: true },
      ...hasTime ? [{ text: 'Permitted for (min)', isNumber: true }] : [], ...isMany ? ['Worst time', { text: 'Number of times', isNumber: true }] : []]}>
      {#each rows as item (item.object + item.kind)}
        {const address = $derived(linkOf(item))}
        <tr><th scope="row">{#if address}<a href={address} onclick={onopen}>{item.name}</a>{:else}{item.name}{/if}</th><td>{calculations.problemText(item)}</td>
          <td class="number">{showNumber(String(item.value))}</td><td class="number">{showNumber(String(item.limit))}</td><td>{item.unit}</td><td class="number">{item.percent.toFixed(1)}</td>
          {#if hasTime}<td class="number">{item.permittedSeconds === null ? '' : showNumber(String(item.permittedSeconds / 60))}</td>{/if}
          {#if isMany}<td><Time time={item.time} /></td><td class="number">{item.times}</td>{/if}</tr>
      {/each}
    </Table>
    {#if found.length > FIRST && !isAll}<Button size="small" kind="ghost" on:click={() => { isAll = true }}>Show all {found.length}</Button>{/if}
    {#if calculations.isShort(runs)}<p class="quiet">For each time, the list contains only the {calculations.LARGEST} largest problems.</p>{/if}
  {/if}
{/if}
