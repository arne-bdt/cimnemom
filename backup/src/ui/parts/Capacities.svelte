<script>
  import { Button, TextInput } from 'carbon-components-svelte'
  import * as calculations from '../lib/calculations.js'
  import { showNumber } from '../lib/units.js'
  import { keep } from '../lib/way.svelte.js'
  import Hint from './Hint.svelte'
  import Table from './Table.svelte'
  import Time from './Time.svelte'
  /** The free capacity of each place, the smallest one first. The texts in "absent" tell why places are missing. The function linkOf gives the address of an object. */
  let { places, isMany, absent, linkOf } = $props()
  const FIRST = 20
  const search = keep('capacity-search', '')
  const isAll = keep('capacity-all', false)
  const isDown = keep('capacity-down', false)
  const found = $derived(places.filter(({ name }) => name.toLowerCase().includes(search.value.trim().toLowerCase())))
  const sorted = $derived(isDown.value ? found.toReversed() : found)
  const rows = $derived(isAll.value ? sorted : sorted.slice(0, FIRST))
</script>

<h3>Free capacity</h3>
<!-- The result promises power to a customer. Thus the limit of the method is always visible. -->
<p><strong class="outdated"><span aria-hidden="true">▲</span> Without outages (N-0), one new connection at a time</strong> <Hint about="this result">The calculation adds a new connection at one voltage level only, and then at the next one. It does not examine the failure of an element. Thus the free capacity can be smaller with an outage, or with two new connections.</Hint></p>
{#each absent as text (text)}<p class="problem">{text}</p>{/each}
{#if places.length > FIRST}<div class="row"><TextInput size="sm" labelText="Find a place" bind:value={search.value} /></div>{/if}
<Table label="Free capacity" sort="capacity" isDown={isDown.value} onsort={(name, next) => { isDown.value = next }}
  columns={['Voltage level', { text: 'Nominal voltage (kV)', isNumber: true }, { text: 'Free capacity (MW)', isNumber: true, sort: 'capacity' }, 'Reason for the limit', 'Object', ...isMany ? ['Worst time'] : []]}>
  {#each rows as item (item.object + item.name)}
    <tr><th scope="row"><a href={linkOf(item)}>{item.name}</a></th><td class="number">{showNumber(String(item.nominalVoltage))}</td><td class="number">{showNumber(String(item.capacity))}</td>
      <td>{calculations.capacityReason(item)}</td><td>{#if item.limit}<a href={linkOf({ ...item.limit, time: item.time })}>{item.limit.name}</a>{/if}</td>
      {#if isMany}<td><Time time={item.time} /></td>{/if}</tr>
  {:else}<tr><td colspan={isMany ? 6 : 5}>{places.length ? 'No place has this name.' : 'No voltage level agrees with the parameters.'}</td></tr>{/each}
</Table>
{#if sorted.length > FIRST && !isAll.value}<Button size="small" kind="ghost" on:click={() => { isAll.value = true }}>Show all {sorted.length}</Button>{/if}
