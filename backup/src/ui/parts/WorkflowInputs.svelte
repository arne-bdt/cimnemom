<script>
  import { Checkbox, Select, SelectItem, TextInput } from 'carbon-components-svelte'
  import { showAuthority } from '../lib/model.js'
  import { authorityInputs, inputsOf, problemOfInput } from '../lib/workflows.js'
  /**
   * The form for the inputs of a workflow.
   * @param authorities the authorities of the data. The user selects one of them for the result of a calculation.
   */
  let { item, values, authorities, onchange } = $props()
  const forAuthority = $derived(authorityInputs(item))
  const put = (name, value) => { if (value !== values[name]) onchange({ ...values, [name]: value }) }
  const toggle = (name, value, isSelected) => { if (isSelected !== values[name].includes(value)) put(name, isSelected ? [...values[name], value] : values[name].filter((other) => other !== value)) }
</script>

{#each inputsOf(item) as input (input.name)}
  {const [value, title] = $derived([values[input.name], input.title ?? input.name])}
  {#if input.type === 'BOOLEAN'}
    <Checkbox labelText={title} checked={value} on:check={(event) => put(input.name, event.detail)} />
  {:else if input.type === 'AUTHORITIES'}
    <fieldset><legend class="bx--label">{title}</legend>
      <div class="choices">{#each [...new Set([...authorities, ...value])] as authority (authority)}<Checkbox labelText={showAuthority(authority)} checked={value.includes(authority)} on:check={(event) => toggle(input.name, authority, event.detail)} />{/each}</div></fieldset>
  {:else if forAuthority.has(input.name) && authorities.length}
    <Select size="sm" labelText={title} selected={value} on:update={(event) => put(input.name, event.detail)}>
      <SelectItem value="" text="Select an authority" />
      {#each [...new Set([...authorities, ...value ? [value] : []])] as authority (authority)}<SelectItem value={authority} text={showAuthority(authority)} />{/each}
    </Select>
  {:else}
    {const problem = $derived(value === '' ? '' : problemOfInput(input, value))}
    <TextInput size="sm" labelText={title} {value} invalid={Boolean(problem)} invalidText={problem} on:input={(event) => put(input.name, `${event.detail ?? ''}`)} />
  {/if}
{/each}
