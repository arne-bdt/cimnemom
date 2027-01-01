<script>
  import { Checkbox, Select, SelectItem, TextInput } from 'carbon-components-svelte'
  import { problemOfValue, valueText } from '../lib/calculations.js'
  /** One parameter of a module. All values are texts. */
  let { parameter, value, onchange } = $props()
  const problem = $derived(problemOfValue(parameter, value))
  /** A list with a few permitted values has one box for each value. */
  const boxes = $derived(parameter.type === 'LIST' && parameter.values?.length <= 8 ? parameter.values : null)
  const selected = $derived(value.split(',').filter(Boolean))
  const toggle = (item, isOn) => onchange(boxes.filter((other) => other === item ? isOn : selected.includes(other)).join(','))
  const isChanged = $derived(value !== parameter.initial)
</script>

<div class="parameter">
  {#if parameter.type === 'BOOLEAN'}
    <Checkbox labelText={parameter.title} checked={value === 'true'} on:check={(event) => `${event.detail}` !== value && onchange(`${event.detail}`)} />
  {:else if boxes}
    <fieldset><legend class="bx--label">{parameter.title}</legend>
      <div class="choices">{#each boxes as item (item)}<Checkbox labelText={valueText(item)} checked={selected.includes(item)} on:check={(event) => event.detail !== selected.includes(item) && toggle(item, event.detail)} />{/each}</div></fieldset>
  {:else if parameter.values && parameter.type !== 'LIST'}
    <Select size="sm" labelText={parameter.title} selected={value} on:update={(event) => event.detail !== value && onchange(event.detail)}>
      {#each parameter.values as item (item)}<SelectItem value={item} text={valueText(item)} />{/each}
    </Select>
  {:else}
    <TextInput size="sm" labelText={parameter.title} {value} invalid={Boolean(problem)} invalidText={problem} placeholder={parameter.type === 'LIST' ? 'Values with a comma between them' : ''} on:input={(event) => onchange(`${event.detail ?? ''}`.trim())} />
  {/if}
  <p class="quiet">{#if parameter.description}{parameter.description}{' '}{/if}<code>{parameter.name}</code>{#if isChanged}{' '}<span class="edited">Changed.</span>{' '}<button type="button" class="plain" onclick={() => onchange(parameter.initial)}>Use {boxes ? 'the usual values' : parameter.type === 'BOOLEAN' ? (parameter.initial === 'true' ? 'on' : 'off') : valueText(parameter.initial) || 'no value'}</button>{/if}</p>
</div>
