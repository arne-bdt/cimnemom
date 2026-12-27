<script>
  import { Button, TextInput } from 'carbon-components-svelte'
  import * as calculations from '../lib/calculations.js'
  import { showNumber } from '../lib/units.js'
  import Table from './Table.svelte'
  import Time from './Time.svelte'
  /** The free capacity of each place, the smallest one first. The function linkOf gives the address of an object. */
  let { places, isMany, hasMore, linkOf } = $props()
  const FIRST = 20
  let search = $state('')
  let isAll = $state(false)
  let isDown = $state(false)
  const found = $derived(places.filter(({ name }) => name.toLowerCase().includes(search.trim().toLowerCase())))
  const sorted = $derived(isDown ? found.toReversed() : found)
  const rows = $derived(isAll ? sorted : sorted.slice(0, FIRST))
</script>

<h3>Free capacity</h3>
{#if places.length > FIRST}<div class="row"><TextInput size="sm" labelText="Find a place" bind:value={search} /></div>{/if}
<Table label="Free capacity" sort="capacity" {isDown} onsort={(name, next) => { isDown = next }}
  columns={['Voltage level', { text: 'Nominal voltage (kV)', isNumber: true }, { text: 'Free capacity (MW)', isNumber: true, sort: 'capacity' }, 'Reason for the limit', 'Object', ...isMany ? ['Worst time'] : []]}>
  {#each rows as item (item.object + item.name)}
    <tr><th scope="row"><a href={linkOf(item)}>{item.name}</a></th><td class="number">{showNumber(String(item.nominalVoltage))}</td><td class="number">{showNumber(String(item.capacity))}</td>
      <td>{calculations.capacityReason(item)}</td><td>{#if item.limit}<a href={linkOf({ ...item.limit, time: item.time })}>{item.limit.name}</a>{/if}</td>
      {#if isMany}<td><Time time={item.time} /></td>{/if}</tr>
  {:else}<tr><td colspan={isMany ? 6 : 5}>{places.length ? 'No place has this name.' : 'No voltage level agrees with the parameters.'}</td></tr>{/each}
</Table>
{#if sorted.length > FIRST && !isAll}<Button size="small" kind="ghost" on:click={() => { isAll = true }}>Show all {sorted.length}</Button>{/if}
{#if hasMore}<p class="quiet">For each time, the list contains only the {calculations.MOST_PLACES} places with the smallest capacity. Use the nominal voltages in the parameters to find other places.</p>{/if}
