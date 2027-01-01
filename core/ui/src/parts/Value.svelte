<script>
  import { readable, valueName } from '../lib/names.js'
  import { studyLink } from '../lib/session.svelte.js'
  import { text } from '../lib/texts.js'

  /**
   * One value that a person can change at its place. A reference to an object is a link.
   * The function "save" tells if it was successful.
   */
  let { property, study, save } = $props()
  const label = $derived(readable(property.property.name))
  const first = $derived(property.values[0])
  const isNumber = $derived(property.kind === 'number')
  const shown = $derived(first?.text ?? '')
  let isOn = $derived(first?.text === 'true')

  /** A decimal comma is also correct. An empty field deletes the value. After an error, the value of the grid comes back. */
  async function finish({ target }) {
    const value = isNumber ? target.value.trim().replace(',', '.').replace('−', '-') : target.value.trim()
    if (value !== shown && !await save(value ? [value] : [])) target.value = shown
  }
  async function select({ target }) {
    if (!await save(target.value ? [target.value] : [])) target.value = first?.object ?? ''
  }
  async function toggle() {
    isOn = !isOn
    if (!await save([`${isOn}`])) isOn = !isOn
  }
  function key(event) {
    if (event.key === 'Enter') event.target.blur()
    if (event.key === 'Escape') {
      event.target.value = shown
      event.target.blur()
    }
  }
</script>

{#if property.kind === 'object'}
  {#each property.values as value (value.object)}<a href={studyLink(study, value.object)}>{value.text}</a>{:else}<span class="nothing">{text('value.empty')}</span>{/each}
{:else if property.values.length > 1}
  {property.values.map((value) => valueName(value)).join(', ')}
{:else if property.kind === 'boolean' && first}
  <button class="yes-no" role="switch" aria-checked={isOn} aria-label={label} onclick={toggle}>
    <span class="track"></span>{isOn ? text('value.yes') : text('value.no')}
  </button>
{:else if property.kind === 'boolean' || property.kind === 'choice'}
  <select class="value" aria-label={label} value={first?.object ?? ''} onchange={select}>
    <option value="">{text('value.empty')}</option>
    {#if property.kind === 'boolean'}
      <option value="true">{text('value.yes')}</option><option value="false">{text('value.no')}</option>
    {:else}
      {#each property.choices as choice (choice.object)}<option value={choice.object}>{readable(choice.text)}</option>{/each}
    {/if}
  </select>
{:else}
  <input class={['value', { number: isNumber }]} aria-label={label} value={shown} placeholder={text('value.empty')} inputmode={isNumber ? 'text' : undefined} size="1" autocomplete="off" onchange={finish} onkeydown={key}>
{/if}
