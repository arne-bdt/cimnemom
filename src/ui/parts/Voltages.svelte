<script>
  import { untrack } from 'svelte'
  import { Button } from 'carbon-components-svelte'
  import { showNumber } from '../lib/units.js'
  import { keep } from '../lib/way.svelte.js'
  import Table from './Table.svelte'
  import Time from './Time.svelte'
  /** The lowest and the highest voltage of each voltage level, with its limits. The function onshow gets the objects and the times in the table. */
  let { rows, nameOf, linkOf, onopen, onshow, isMany } = $props()
  const [FIRST, MOST] = [20, 200]
  const most = keep('voltages-most', FIRST)
  const visible = $derived(rows.slice(0, most.value))
  $effect(() => { const objects = visible.map((item) => ({ object: item.object, time: item.highTime })); untrack(() => onshow(objects)) })
  const show = (value) => value === undefined ? '' : showNumber(String(value))
  const kilovolts = (text) => ({ text: `${text} (kV)`, isNumber: true })
</script>

<h3>Voltages</h3>
{#if !rows.length}<p>The results contain no voltages of a voltage level.</p>
{:else}
  <p class="quiet">Violated limits come first, then the largest differences from the nominal voltage. An empty limit is not in the data.</p>
  <Table label="Voltages" columns={['Voltage level', kilovolts('Nominal'), kilovolts('Lower limit'), kilovolts('Lowest value'), ...isMany ? ['Time (lowest)'] : [], kilovolts('Highest value'), ...isMany ? ['Time (highest)'] : [], kilovolts('Upper limit')]}>
    {#each visible as { object, nominal, low, high, lowest, highest, lowTime, highTime } (object)}
      {#snippet value(number, isBad)}{#if isBad}<strong class="missing">{number.toFixed(1)}<span class="hidden">, limit violated</span></strong>{:else}{number.toFixed(1)}{/if}{/snippet}
      <tr><th scope="row"><a href={linkOf({ object, time: lowest < low ? lowTime : highTime })} onclick={onopen}>{nameOf(object)}</a></th><td class="number">{show(nominal)}</td><td class="number">{show(low)}</td>
        <td class="number">{@render value(lowest, lowest < low)}</td>{#if isMany}<td><Time time={lowTime} /></td>{/if}<td class="number">{@render value(highest, highest > high)}</td>{#if isMany}<td><Time time={highTime} /></td>{/if}<td class="number">{show(high)}</td></tr>
    {/each}
  </Table>
  {#if rows.length > most.value && most.value < MOST}<Button size="small" kind="ghost" on:click={() => { most.value = MOST }}>Show {rows.length > MOST ? `${MOST} voltage levels` : `all ${rows.length} voltage levels`}</Button>
  {:else if rows.length > most.value}<p class="quiet">The table contains {MOST} of {rows.length.toLocaleString('en')} voltage levels.</p>{/if}
{/if}
