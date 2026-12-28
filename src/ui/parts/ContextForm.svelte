<script>
  import { Checkbox, Select, SelectItem, TextInput } from 'carbon-components-svelte'
  import { choicesOf } from '../lib/contextbar.js'
  import { showAuthority, showTime } from '../lib/model.js'
  /** The form for the parts of the context. The bar above the page contains the authorities and the time. With "isComplete", they are also here, for a page without them in the bar. */
  let { entries, selection, navigate, isComplete = false } = $props()
  const grids = $derived(entries.filter((entry) => entry.kind === 'grid'))
  const { authorities, times } = $derived(choicesOf(entries, selection))
  const profiles = $derived([...new Set([...grids.map((entry) => entry.data.profile), selection.start].filter(Boolean))].sort())
  const toggle = (authority, isSelected) => navigate({ page: '', mas: isSelected ? [...selection.mas, authority] : selection.mas.filter((other) => other !== authority) })
</script>

<form class="context" onsubmit={(event) => event.preventDefault()}>
  {#if isComplete}<fieldset>
    <legend class="bx--label">Authorities (none selected means all)</legend>
    <div class="choices">
      {#each authorities as authority (authority)}
        <Checkbox labelText={showAuthority(authority)} checked={selection.mas.includes(authority)} on:check={(event) => event.detail !== selection.mas.includes(authority) && toggle(authority, event.detail)} />
      {/each}
    </div>
  </fieldset>
  <Select size="sm" labelText="Scenario time" selected={selection.scenarioTime} on:update={(event) => event.detail !== selection.scenarioTime && navigate({ scenarioTime: event.detail, page: '' })}>
    <SelectItem value="" text="Automatic" />
    {#each times as time (time)}<SelectItem value={time} text={showTime(time)} />{/each}
  </Select>{/if}
  <Select size="sm" labelText="Begin with" helperText="The server takes the newest data of this profile, and the data that it depends on." selected={selection.start} on:update={(event) => event.detail !== selection.start && navigate({ start: event.detail, version: '' })}>
    <SelectItem value="" text="Newest inputs" />
    {#each profiles as profile (profile)}<SelectItem value={profile} text={`Newest ${profile} and its inputs`} />{/each}
  </Select>
  <TextInput size="sm" labelText="Exchanged version" helperText="The version in the header of a file. The server takes the models with this version, and the data that they depend on." value={selection.version} on:change={(event) => navigate({ version: `${event.detail ?? ''}`.trim(), start: '' })} />
</form>
