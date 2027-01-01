<script>
  import { Button, Checkbox } from 'carbon-components-svelte'
  import { COLUMNS, settingOf } from '../lib/settings.js'
  /** The columns of a table. The settings of the user contain them for each type. */
  let { type, all, shown, names, settings } = $props()
  const setting = $derived(settingOf(settings.list, COLUMNS))
  const isOwn = $derived(Object.hasOwn(setting.value, type))
  const save = (columns) => settings.save(COLUMNS, { ...setting.value, [type]: columns })
  function reset() {
    const { [type]: _, ...others } = setting.value
    settings.save(COLUMNS, others)
  }
</script>

<details class="selection columns"><summary>Columns <span aria-hidden="true">{shown.length}/{all.length}</span><span class="hidden">: {shown.length} of {all.length}</span></summary>
  <div class="choices" role="group" aria-label="Columns">{#each all as property (property)}<Checkbox labelText={names.get(property)} disabled={!setting.canChange} checked={shown.includes(property)}
    on:check={(event) => event.detail !== shown.includes(property) && save(event.detail ? [...shown, property] : shown.filter((other) => other !== property))} />{/each}</div>
  {#if isOwn && setting.canChange}<Button size="small" kind="ghost" on:click={reset}>Reset<span class="hidden">{' '}to the usual columns</span></Button>{/if}
</details>
