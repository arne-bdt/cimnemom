<script>
  import { Button } from 'carbon-components-svelte'
  import * as calculations from '../lib/calculations.js'
  import { showNumber } from '../lib/units.js'
  import { keep } from '../lib/way.svelte.js'
  import Table from './Table.svelte'
  import Time from './Time.svelte'
  /** The violated limits of all runs. The function linkOf gives the address of an object in the result, or an empty text while there is no stored result. The function drawing gives the address of its place on a diagram. Without all inputs, isCertain is false. If the page shows the periods above, the number of times is not necessary. The list of a module is possibly not complete. The setting is the one for the length of the list. */
  let { runs, linkOf, drawing = null, onopen, title = 'Violated limits', hasPeriods = false, isCertain = true, setting = '' } = $props()
  const FIRST = 20
  const found = $derived(calculations.limitsOfRuns(runs))
  const isMany = $derived(runs.length > 1)
  const isAll = keep('violations-all', false)
  const rows = $derived(isAll.value ? found : found?.slice(0, FIRST) ?? [])
  /** The unit is in the header if it is the same for all rows. */
  const unit = $derived(new Set(found?.map((item) => item.unit)).size === 1 ? found[0].unit : '')
  const withUnit = (text) => ({ text: unit ? `${text} (${unit})` : text, isNumber: true })
  const hasTime = $derived(found?.some((item) => item.permittedSeconds !== null))
</script>

{#if found}
  <h3>{title}</h3>
  {#if !found.length}{#if isCertain && runs.every((run) => run.result?.violations)}<p class="good"><span aria-hidden="true">✔</span> No limit is violated</p>{:else}<p>{runs.every((run) => run.result?.violations) ? 'No violated limit was found.' : 'No violated limit was found, but not all limits and times were compared.'}</p>{/if}
  {:else}
    <Table label={title} columns={['Object', ...drawing ? ['Diagram'] : [], 'Problem', withUnit('Value'), withUnit('Limit'), ...unit ? [] : ['Unit'], { text: 'Value / limit (%)', isNumber: true },
      ...hasTime ? [{ text: 'Permitted for (min)', isNumber: true }] : [], ...isMany ? ['Worst time'] : [], ...isMany && !hasPeriods ? [{ text: 'Number of times', isNumber: true }] : []]}>
      {#each rows as item (item.object + item.kind)}
        {const address = $derived(linkOf(item))}
        <tr><th scope="row">{#if address}<a href={address} onclick={onopen}>{item.name}</a>{:else}{item.name}{/if}</th>{#if drawing}<td><a href={drawing(item)} onclick={onopen}>Show<span class="hidden">{` ${item.name} on a diagram`}</span></a></td>{/if}<td>{calculations.problemText(item)}</td>
          <td class="number">{showNumber(String(item.value))}</td><td class="number">{showNumber(String(item.limit))}</td>{#if !unit}<td>{item.unit}</td>{/if}<td class="number">{item.percent.toFixed(1)}</td>
          {#if hasTime}<td class="number">{item.permittedSeconds === null ? '' : showNumber(String(item.permittedSeconds / 60))}</td>{/if}
          {#if isMany}<td><Time time={item.time} /></td>{#if !hasPeriods}<td class="number">{item.times}</td>{/if}{/if}</tr>
      {/each}
    </Table>
    {#if found.length > FIRST && !isAll.value}<Button size="small" kind="ghost" on:click={() => { isAll.value = true }}>Show all {found.length}</Button>{/if}
    {#if calculations.shortText(runs)}<p class="quiet">{calculations.shortText(runs, setting)}</p>{/if}
  {/if}
{/if}
