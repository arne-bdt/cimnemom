<script>
  import { Checkbox, Select, SelectItem } from 'carbon-components-svelte'
  import { VIEWS } from '../lib/refresh.js'
  import { APPEARANCE, toggled } from '../lib/settings.js'
  import { APPEARANCES } from '../lib/theme.js'
  /** The control for the value of one setting. */
  let { name, value, disabled = false, onchange } = $props()
</script>

{#if name === APPEARANCE}
  <Select size="sm" labelText="Appearance" {disabled} selected={value} on:update={(event) => event.detail !== value && onchange(event.detail)}>
    {#each Object.entries(APPEARANCES) as [id, text] (id)}<SelectItem value={id} {text} />{/each}
  </Select>
{:else}
  <fieldset {disabled}>
    <legend class="bx--label">Reload these views automatically after a change of the data</legend>
    <div class="choices">
      {#each Object.entries(VIEWS) as [id, text] (id)}
        <Checkbox labelText={text} {disabled} checked={value.includes(id)} on:check={(event) => event.detail !== value.includes(id) && onchange(toggled(value, id, event.detail))} />
      {/each}
    </div>
  </fieldset>
{/if}
