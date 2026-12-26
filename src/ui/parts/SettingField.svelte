<script>
  import { Button, Checkbox, Select, SelectItem } from 'carbon-components-svelte'
  import { readable } from '../lib/names.js'
  import { APPEARANCE, CALCULATION, COLUMNS, NAMES, toggled } from '../lib/settings.js'
  import { APPEARANCES } from '../lib/theme.js'
  import { RELOADS } from '../lib/views.js'
  /** The control for the value of one setting. An administrator can use the own columns as the default. */
  let { name, value, own = undefined, disabled = false, onchange } = $props()
  const LISTS = { [APPEARANCE]: ['Appearance', APPEARANCES], [NAMES]: ['Names of classes and properties', { readable: 'Short names, for example "Normally in service"', cim: 'CIM names, for example "Equipment.normallyInService"' }] }
</script>

{#if LISTS[name]}
  <Select size="sm" labelText={LISTS[name][0]} {disabled} selected={value} on:update={(event) => event.detail !== value && onchange(event.detail)}>
    {#each Object.entries(LISTS[name][1]) as [id, text] (id)}<SelectItem value={id} {text} />{/each}
  </Select>
{:else if name === COLUMNS}
  <p>{Object.keys(value).length ? `Selected columns for: ${Object.keys(value).map(readable).join(', ')}.` : 'Each table shows the usual columns.'}{own ? '' : ' You select the columns above each table.'}</p>
  {#if own && JSON.stringify(own) !== JSON.stringify(value)}<Button size="small" kind="tertiary" on:click={() => onchange(own)}>Use my columns as the default</Button>{/if}
{:else if name === CALCULATION}
  {const changed = $derived(Object.entries(value.parameters ?? {}).flatMap(([module, values]) => Object.entries(values).map(([parameter, item]) => `${module}: ${parameter} = ${item}`)))}
  <p>{changed.length ? `Changed parameters: ${changed.join(', ')}.` : 'All parameters have their usual values.'}{own ? '' : ' The page for the power flow remembers your last choice.'}</p>
  {#if own && JSON.stringify(own) !== JSON.stringify(value)}<Button size="small" kind="tertiary" on:click={() => onchange(own)}>Use my parameters as the default</Button>{/if}
{:else}
  <fieldset {disabled}>
    <legend class="bx--label">Reload these views automatically after a change of the data</legend>
    <div class="choices">
      {#each Object.entries(RELOADS) as [id, text] (id)}
        <Checkbox labelText={text} {disabled} checked={value.includes(id)} on:check={(event) => event.detail !== value.includes(id) && onchange(toggled(value, id, event.detail))} />
      {/each}
    </div>
  </fieldset>
{/if}
