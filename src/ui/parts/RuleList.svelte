<script>
  import { Button, Checkbox, Search, Select, SelectItem, TextInput } from 'carbon-components-svelte'
  import { localName } from '@cimnemom/cim'
  import { counted } from '../lib/names.js'
  import * as rulelist from '../lib/rulelist.js'
  import * as severities from '../lib/severities.js'
  import { keep } from '../lib/way.svelte.js'
  import { guard } from '../lib/unsaved.svelte.js'
  import Loader from './Loader.svelte'
  import Pages from './Pages.svelte'
  import Reason from './Reason.svelte'
  import Severity from './Severity.svelte'
  import Table from './Table.svelte'
  /**
   * The rules of a rule set with their severities. There can be more than 10,000, thus the page shows some of them.
   * @param rule     the rule set with the changes of the user
   * @param before   the severities without these changes
   * @param canEdit  without it, the page shows the same table and no fields
   * @param onchange gets the new list of own severities
   * @param filter   the filter of the user. The parent keeps it, because this part is made again after saving
   * @param onfilter gets the new filter
   */
  let { rule, before, base, at, canEdit, onchange, filter, onfilter } = $props()
  const SIZE = 50
  const page = keep('rule-page', 0)
  let chosen = $state.raw(new Set())
  let severity = $state('WARNING')
  let reason = $state('')
  let done = $state('')
  // [impl->dsn~ui-unsaved~3]
  $effect(() => guard(() => chosen.size > 0 && Boolean(reason.trim())))
  const load = $derived.by(() => { const [path, version] = [base, at]; return (signal) => rulelist.loadRules(path, version, signal) })
  const own = $derived(new Map(rule.severities.map((entry) => [entry.shape, entry])))
  const changed = $derived(new Set(severities.changedRules(before, rule.severities)))
  const put = (change) => { onfilter({ ...filter, ...change }); page.value = 0 }
  function choose(shapes, isChosen) {
    const next = new Set(chosen)
    for (const shape of shapes) next[isChosen ? 'add' : 'delete'](shape)
    chosen = next
    done = ''
  }
  function apply(shapes, name) {
    onchange(severities.withSeverity(rule.severities, shapes, severity, reason))
    done = `${name}: ${counted(shapes.length, 'rule')}. Save the rule set to use this.`
    chosen = new Set()
  }
  const nameOf = (value) => severities.CHOICES.find(([key]) => key === value)[1]
</script>

{#snippet entries(list, text)}
  {#if list.length}
    <div class="problem">
      <p>{text}</p>
      <details><summary>{counted(list.length, 'entry', 'entries')}</summary>
        <ul>{#each list as entry (entry.shape)}<li><strong>{localName(entry.shape)}</strong> <Severity severity={entry.severity} /> <Reason {entry} /><br /><code>{entry.shape}</code></li>{/each}</ul></details>
      {#if canEdit}<Button size="small" kind="tertiary" on:click={() => onchange(severities.withSeverity(rule.severities, list.map((entry) => entry.shape), severities.PUBLISHED, ''))}>Delete {list.length === 1 ? 'this entry' : 'these entries'}</Button>{/if}
    </div>
  {/if}
{/snippet}

<Loader {load} title="The rules did not load">
  {#snippet children({ list, nameless })}
    {const used = $derived(list.filter((item) => item.sets.some((set) => rulelist.isUsed(rule, set))))}
    {const sets = $derived(rulelist.setsOf(rule, used))}
    {const found = $derived(rulelist.filterRules(used, filter, own))}
    {const shown = $derived(Math.min(page.value, Math.max(0, Math.ceil(found.length / SIZE) - 1)))}
    {const off = $derived(rulelist.offByGroup(list, own))}
    {const lost = $derived(rulelist.withoutEffect(rule, list))}
    {const selected = $derived(used.filter((item) => chosen.has(item.iri)))}
    {const parts = $derived(rulelist.splitSelection(selected, severity))}
    {const without = $derived(nameless.filter((set) => rulelist.isUsed(rule, set.name)))}
    {@render entries(lost.unknown, 'The sets of shapes in this version do not contain these rules. Possibly, a new version of the shapes has other rules. The entries have no effect.')}
    {@render entries(lost.unused, 'This rule set does not use the sets of these rules. The entries have no effect.')}
    <div class="row filters rule-filters">
      <Search size="sm" labelText="Filter the rules" placeholder="Name, message or IRI" value={filter.text} on:input={(event) => put({ text: event.target.value })} on:clear={() => put({ text: '' })} />
      <Select size="sm" labelText="Set of shapes" selected={filter.set} on:update={(event) => event.detail !== filter.set && put({ set: event.detail })}><SelectItem value="" text="All sets" />{#each sets as set (set)}<SelectItem value={set} text={set} />{/each}</Select>
      <Select size="sm" labelText="Published severity" selected={filter.published} on:update={(event) => event.detail !== filter.published && put({ published: event.detail })}><SelectItem value="" text="All" />{#each severities.CHOICES.slice(1, 4) as [value, text] (value)}<SelectItem {value} {text} />{/each}<SelectItem value={rulelist.GROUP} text="Only groups" /></Select>
      <Select size="sm" labelText="Own severity" selected={filter.own} on:update={(event) => event.detail !== filter.own && put({ own: event.detail })}><SelectItem value="" text="All" /><SelectItem value="ANY" text="With an own severity" />{#each severities.CHOICES.slice(1) as [value, text] (value)}<SelectItem {value} {text} />{/each}</Select>
    </div>
    {#if canEdit}
      <form class="editing" onsubmit={(event) => event.preventDefault()}>
        <div class="row centered"><span role="status">{selected.length ? `${counted(selected.length, 'rule')} selected` : done || 'Select rules in the table to change their severity.'}</span>
          {#if found.length}<Button size="small" kind="ghost" on:click={() => choose(found.map((item) => item.iri), true)}>Select {found.length === 1 ? 'the rule' : `all ${counted(found.length, 'rule')}`} of the filter</Button>{/if}
          {#if selected.length}<Button size="small" kind="ghost" on:click={() => { chosen = new Set() }}>Select none</Button>{/if}</div>
        {#if selected.length}
          <div class="row reasoned">
            <Select size="sm" labelText="New severity" bind:selected={severity}>{#each severities.CHOICES as [value, text] (value)}<SelectItem {value} {text} />{/each}</Select>
            {#if severity !== severities.PUBLISHED}<TextInput size="sm" labelText="Reason" placeholder="Why does the published severity not apply here?" maxlength={severities.MAX_REASON} bind:value={reason} />{/if}
            <Button size="small" kind="secondary" type="submit" disabled={!parts.applies.length || severity !== severities.PUBLISHED && !reason.trim()} on:click={() => apply(parts.applies.map((item) => item.iri), nameOf(severity))}>Set for {counted(parts.applies.length, 'rule')}</Button>
          </div>
          {#if parts.groups.length}<p class="quiet">{counted(parts.groups.length, 'selected group')} only {parts.groups.length === 1 ? 'contains' : 'contain'} other rules, thus only "Off" has an effect on {parts.groups.length === 1 ? 'it' : 'them'}.
            <Button size="small" kind="ghost" on:click={() => choose(parts.groups.flatMap((item) => item.parts), true)}>Also select their rules</Button></p>{/if}
          {#if severity === 'OFF'}<p class="quiet">The service does not examine a rule that is off, thus its problems stay unknown. After you save, a new validation is necessary.</p>{/if}
        {/if}
      </form>
    {/if}
    {#if found.length}
      <Table label="Rules" columns={['Rule', 'Set', 'Published', 'Own severity', 'Reason']}>
        {#each found.slice(shown * SIZE, (shown + 1) * SIZE) as item (item.iri)}
          {const entry = $derived(own.get(item.iri))}
          <tr class={{ chosen: chosen.has(item.iri) }}><th scope="row" title={item.iri}>{#if canEdit}<Checkbox labelText={item.name} checked={chosen.has(item.iri)} on:check={(event) => { if (event.detail !== chosen.has(item.iri)) choose([item.iri], event.detail) }} />{:else}{item.name}{/if}
              {#if item.message}<div class="quiet about-rule">{item.message}</div>{/if}
              {#if item.parts.length}<div class="quiet about-rule">Group of {counted(item.parts.length, 'rule')}{#if canEdit}{' '}<button type="button" class="plain" onclick={() => choose(item.parts, true)}>Select {item.parts.length === 1 ? 'it' : 'them'}<span class="hidden"> of {item.name}</span></button>{/if}</div>{/if}</th>
            <td class="text">{item.sets.join(', ')}</td><td>{#if item.isGroup}<span class="quiet">–</span>{:else}<Severity severity={item.published} published={item.published} />{/if}</td>
            <td>{#if entry}<Severity severity={entry.severity} published={entry.severity} />{:else if off.has(item.iri)}<span class="quiet">Off with {off.get(item.iri)}</span>{/if}{#if changed.has(item.iri)}<div class="count">not saved</div>{/if}</td>
            <td class="text">{#if entry}<Reason {entry} />{/if}</td></tr>
        {/each}
      </Table>
      <Pages page={shown} size={SIZE} count={found.length} unit="rule" label="Pages of the rules" open={(next) => { page.value = next }} />
    {:else}<p role="status">{used.length ? 'No rule agrees with the filter.' : 'The sets of this rule set contain no rules.'}</p>{/if}
    {#if without.length}
      <details><summary>{counted(without.reduce((sum, set) => sum + set.count, 0), 'rule')} without an IRI</summary>
        <p>These rules have no name in the file, thus they always keep their published severity. You have two other possibilities: switch off the group around such a rule, or remove its set from the rule set.</p>
        <Table label="Rules without an IRI" columns={['Set', { text: 'Rules without an IRI', isNumber: true }]}>{#each without as set (set.name)}<tr><th scope="row">{set.name}</th><td class="number">{set.count.toLocaleString('en')}</td></tr>{/each}</Table></details>
    {/if}
  {/snippet}
</Loader>
