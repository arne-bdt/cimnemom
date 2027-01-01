<script>
  import { Button, Checkbox, Search } from 'carbon-components-svelte'
  import { changedValues, groupsOf } from '../lib/calculations.js'
  import { counted } from '../lib/names.js'
  import ParameterField from './ParameterField.svelte'
  /** The form for the parameters of a module. The text "about" names the module. */
  let { module, values, about = '', onchange } = $props()
  let search = $state('')
  let isAll = $state(false)
  const changed = $derived(Object.keys(changedValues(module, values)))
  /** A changed value is always visible, also if most users do not need the parameter. */
  const shown = $derived(module.parameters.filter((item) => isAll || search || !item.advanced || changed.includes(item.name)))
  const groups = $derived(groupsOf(shown, search))
</script>

<details class="selection">
  <summary>Parameters: {changed.length ? `${counted(changed.length, 'value')} changed` : 'usual'}</summary>
  {#if about}<p class="quiet">{about}</p>{/if}
  <div class="filter">
    <Search size="sm" placeholder="Find a parameter" labelText="Find a parameter" bind:value={search} />
    <Checkbox labelText={`For experts (${module.parameters.filter((item) => item.advanced).length})`} bind:checked={isAll} />
    {#if changed.length}<Button size="small" kind="ghost" on:click={() => onchange(Object.fromEntries(module.parameters.map((item) => [item.name, item.initial])))}>Reset<span class="hidden">{' '}to the usual values</span></Button>{/if}
  </div>
  {#each groups as [group, items] (group)}
    <fieldset class="parameters">
      <legend>{group}</legend>
      {#each items as parameter (parameter.name)}<ParameterField {parameter} value={values[parameter.name]} onchange={(value) => onchange({ ...values, [parameter.name]: value })} />{/each}
    </fieldset>
  {:else}<p>No parameter contains this text.</p>{/each}
</details>
