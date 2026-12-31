<script>
  import { untrack } from 'svelte'
  import { Button } from 'carbon-components-svelte'
  import Table from './Table.svelte'
  import { keep } from '../lib/way.svelte.js'
  import Time from './Time.svelte'
  /** The highest loadings, also below the limit. The function onshow gets the objects and the times in the table, because the page reads only their names. */
  let { rows, nameOf, linkOf, drawing, onopen, onshow, isMany } = $props()
  const [FIRST, MOST] = [20, 200]
  const most = keep('loadings-most', FIRST)
  const visible = $derived(rows.slice(0, most.value))
  $effect(() => { const objects = visible.map((item) => ({ object: item.object, time: item.time })); untrack(() => onshow(objects)) })
  const unit = $derived(new Set(rows.map((item) => item.unit)).size === 1 ? rows[0].unit : '')
  const withUnit = (text) => ({ text: unit ? `${text} (${unit})` : text, isNumber: true })
</script>

<h3>Highest loadings</h3>
{#if !rows.length}<p>No equipment has a flow and a permanent limit (PATL).</p>
{:else}
  <p class="quiet">Each value is the highest one of all ends{isMany ? ' and times' : ''}, compared with the permanent limit (PATL).</p>
  <Table label="Highest loadings" columns={['Object', 'Diagram', { text: 'Loading (%)', isNumber: true }, withUnit('Value'), withUnit('Limit'), ...unit ? [] : ['Unit'], ...isMany ? ['Time'] : []]}>
    {#each visible as item (item.object)}
      <tr><th scope="row"><a href={linkOf(item)} onclick={onopen}>{nameOf(item.object)}</a></th><td><a href={drawing(item)} onclick={onopen}>Show<span class="hidden">{` ${nameOf(item.object)} on a diagram`}</span></a></td>
        <td class="number">{#if item.percent > 100}<strong class="missing">{item.percent.toFixed(1)}</strong>{:else}{item.percent.toFixed(1)}{/if}</td><td class="number">{item.value.toFixed(1)}</td><td class="number">{Number(item.limit.toFixed(1))}</td>{#if !unit}<td>{item.unit}</td>{/if}
        {#if isMany}<td><Time time={item.time} /></td>{/if}</tr>
    {/each}
  </Table>
  {#if rows.length > most.value && most.value < MOST}<Button size="small" kind="ghost" on:click={() => { most.value = MOST }}>Show {rows.length > MOST ? `the ${MOST} highest loadings` : `all ${rows.length} loadings`}</Button>
  {:else if rows.length > most.value}<p class="quiet">The table contains the {MOST} highest of {rows.length.toLocaleString('en')} loadings.</p>{/if}
{/if}
