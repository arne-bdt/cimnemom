<script>
  import { Checkbox, Select, SelectItem, TextInput } from 'carbon-components-svelte'
  import { scenarioTimes, showAuthority, showTime, withTime } from '../lib/model.js'
  /** The form that selects the context. The pages about objects do not need the start and the version. */
  let { entries, selection, navigate, isShort = false } = $props()
  const grids = $derived(entries.filter((entry) => entry.kind === 'grid'))
  const authorities = $derived([...new Set([...grids.map((entry) => entry.data.mas).filter(Boolean), ...selection.mas])].sort())
  const times = $derived([...new Set([...scenarioTimes(entries), selection.scenarioTime].filter(Boolean))].sort())
  const profiles = $derived([...new Set([...grids.map((entry) => entry.data.profile), selection.start].filter(Boolean))].sort())
  const toggle = (authority, isSelected) => navigate({ page: '', mas: isSelected ? [...selection.mas, authority] : selection.mas.filter((other) => other !== authority) })
</script>

{#snippet form()}
<form class="context" onsubmit={(event) => event.preventDefault()}>
  <fieldset>
    <legend class="bx--label">Authorities (none selected means all)</legend>
    <div class="choices">
      {#each authorities as authority (authority)}
        <Checkbox labelText={showAuthority(authority)} checked={selection.mas.includes(authority)} on:check={(event) => event.detail !== selection.mas.includes(authority) && toggle(authority, event.detail)} />
      {/each}
    </div>
  </fieldset>
  <Select size="sm" labelText="Scenario time" selected={selection.scenarioTime} on:update={(event) => event.detail !== selection.scenarioTime && navigate({ scenarioTime: event.detail, page: '' })}>
    <SelectItem value="" text="automatic" />
    {#each times as time (time)}<SelectItem value={time} text={showTime(time)} />{/each}
  </Select>
  {#if !isShort}
    <Select size="sm" labelText="Begin with" helperText="The server takes the newest data of this profile, and the data that it depends on." selected={selection.start} on:update={(event) => event.detail !== selection.start && navigate({ start: event.detail, version: '' })}>
      <SelectItem value="" text="newest inputs" />
      {#each profiles as profile (profile)}<SelectItem value={profile} text={`newest ${profile} and its inputs`} />{/each}
    </Select>
    <TextInput size="sm" labelText="Exchanged version" helperText="The version in the header of a file. The server takes the models with this version, and the data that they depend on." value={selection.version} on:change={(event) => navigate({ version: `${event.detail ?? ''}`.trim(), start: '' })} />
  {/if}
</form>
{/snippet}

{#if isShort}
  <details class="selection">
    <summary>{selection.mas.length ? selection.mas.map(showAuthority).join(', ') : 'All authorities'}, {showTime(withTime(selection, entries).scenarioTime || scenarioTimes(entries)[0]) || 'no scenario time'}{selection.start ? `, newest ${selection.start}` : ''}{selection.version ? `, version ${selection.version}` : ''}</summary>
    {@render form()}
  </details>
{:else}
  {@render form()}
{/if}
