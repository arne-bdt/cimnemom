<script>
  import { Button, Checkbox, Search } from 'carbon-components-svelte'
  import { changedValues, groupsOf } from '../lib/calculations.js'
  import { counted } from '../lib/names.js'
  import ParameterField from './ParameterField.svelte'
  /** The form for the parameters of a module. */
  let { module, values, onchange } = $props()
  let search = $state('')
  let isAll = $state(false)
  const changed = $derived(Object.keys(changedValues(module, values)))
  /** A changed value is always visible, also if most users do not need the parameter. */
  const shown = $derived(module.parameters.filter((item) => isAll || search || !item.advanced || changed.includes(item.name)))
  const groups = $derived(groupsOf(shown, search))
</script>

<details class="selection">
  <summary>Parameters: {changed.length ? `${counted(changed.length, 'value')} changed` : 'usual values'}</summary>
  <div class="filter">
    <Search size="sm" placeholder="Find a parameter" labelText="Find a parameter" bind:value={search} />
    <Checkbox labelText={`Also show the ${module.parameters.filter((item) => item.advanced).length} parameters for experts`} bind:checked={isAll} />
    {#if changed.length}<Button size="small" kind="ghost" on:click={() => onchange(Object.fromEntries(module.parameters.map((item) => [item.name, item.initial])))}>Use the usual values</Button>{/if}
  </div>
  {#each groups as [group, items] (group)}
    <fieldset class="parameters">
      <legend>{group}</legend>
      {#each items as parameter (parameter.name)}<ParameterField {parameter} value={values[parameter.name]} onchange={(value) => onchange({ ...values, [parameter.name]: value })} />{/each}
    </fieldset>
  {:else}<p>No parameter contains this text.</p>{/each}
</details>
