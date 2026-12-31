<script>
  import { Checkbox, Select, SelectItem, TextInput } from 'carbon-components-svelte'
  import { choicesOf } from '../lib/contextbar.js'
  import { showAuthority } from '../lib/model.js'
  import Hint from './Hint.svelte'
  import TimeSelect from './TimeSelect.svelte'
  /** The form for the parts of the context. The bar above the page contains the authorities and the time. With "isComplete", they are also here, for a page without them in the bar. */
  let { entries, selection, navigate, isComplete = false } = $props()
  const grids = $derived(entries.filter((entry) => entry.kind === 'grid'))
  const authorities = $derived(choicesOf(entries, selection))
  const profiles = $derived([...new Set([...grids.map((entry) => entry.data.profile), selection.start].filter(Boolean))].sort())
  const toggle = (authority, isSelected) => navigate({ page: '', mas: isSelected ? [...selection.mas, authority] : selection.mas.filter((other) => other !== authority) })
</script>

<form class="context" onsubmit={(event) => event.preventDefault()}>
  {#if isComplete}<fieldset>
    <legend class="bx--label">Authorities: {selection.mas.length ? 'only the selected ones' : 'all'}</legend>
    <div class="choices">
      {#each authorities as authority (authority)}
        <Checkbox labelText={showAuthority(authority)} checked={selection.mas.includes(authority)} on:check={(event) => event.detail !== selection.mas.includes(authority) && toggle(authority, event.detail)} />
      {/each}
    </div>
  </fieldset>
  <TimeSelect {entries} {selection} {navigate} />{/if}
  <Select size="sm" labelText="Begin with" selected={selection.start} on:update={(event) => event.detail !== selection.start && navigate({ start: event.detail, version: '' })}>
    <SelectItem value="" text="Newest inputs" />
    {#each profiles as profile (profile)}<SelectItem value={profile} text={`Newest ${profile} and its inputs`} />{/each}
  </Select>
  <TextInput size="sm" labelText="Exchanged version" value={selection.version} on:change={(event) => navigate({ version: `${event.detail ?? ''}`.trim(), start: '' })} />
  {#if !isComplete}<Hint about="the start of the context">Begin with: the server takes the newest data of this profile, and the data that it depends on. Exchanged version: this is the version in the header of a file. The server takes the models with this version, and the data that they depend on.</Hint>{/if}
</form>
