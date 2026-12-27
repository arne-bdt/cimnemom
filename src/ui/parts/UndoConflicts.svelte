<script>
  import { Button, RadioButton, RadioButtonGroup } from 'carbon-components-svelte'
  import { profileOf } from '@cimnemom/cim'
  import { nameOf } from '../lib/changetable.js'
  import { readVisible } from '../lib/changes.js'
  import { counted, readable } from '../lib/names.js'
  import { dataText } from '../lib/places.js'
  import { keyOf, readSides } from '../lib/undo.js'
  import Loader from './Loader.svelte'
  import Profile from './Profile.svelte'
  import Table from './Table.svelte'
  import Term from './Term.svelte'
  import Values from './Values.svelte'
  /**
   * The questions of an undo. No side is selected at the start.
   * @param content the conflicts with { conflicts, described }: the names of their objects
   */
  // The tag of the design item is in the file undo.js.
  let { content, isBusy, onready } = $props()
  const ROWS = 50
  let decisions = $state({})
  let page = $state(0)
  const conflicts = $derived(content.conflicts)
  const open = $derived(conflicts.filter((conflict) => !decisions[keyOf(conflict)]).length)
  const visible = $derived(conflicts.slice(page * ROWS, (page + 1) * ROWS))
  const setAll = (keep) => { decisions = Object.fromEntries(conflicts.map((conflict) => [keyOf(conflict), keep])) }
  const load = $derived.by(() => {
    const [{ described }, shown] = [content, visible]
    return async (signal) => {
      const sides = await readSides(described, shown, signal)
      const more = await readVisible(described, [...sides.values()].flatMap(({ now, before }) => [...now.values, ...before.values]), shown.filter(({ subject }) => subject).map(({ subject }) => ({ iri: subject })), signal)
      return { sides, names: new Map([...described.names, ...more]) }
    }
  })
  const objectOf = (iri, names) => names.get(iri) ?? { iri, name: '', type: '' }
  const labelOf = ({ graph, subject }, names) => subject ? names.get(subject)?.label || nameOf(objectOf(subject, names)) : dataText(content.described.places.get(graph))
</script>

{#snippet side(conflict, { values, count, exists }, names)}
  {#if conflict.predicate}<Values {values} property={conflict.predicate} {names} empty="no value" />
  {:else if conflict.subject}{exists ? `the object with ${counted(count, 'value')}` : 'no object'}
  {:else}{count ? counted(count, 'object') : 'no data'}{/if}
{/snippet}

<section class="problem decisions">
  <h2>Decisions</h2>
  <p>Later commits changed the same data. Select what is correct. Nothing changes before you save.</p>
  <div class="row">
    <Button size="small" kind="tertiary" on:click={() => setAll('NOW')}>Keep all present values</Button>
    <Button size="small" kind="tertiary" on:click={() => setAll('BEFORE')}>Use all values before the commit</Button>
  </div>
  <Loader {load}>
    {#snippet children({ sides, names })}
      <Table label="Decisions" columns={['Object', 'Type', 'Property', 'Correct value']}>
        {#each visible as conflict (keyOf(conflict))}
          {const both = $derived(sides.get(keyOf(conflict)))}
          {#if both}
            <tr><th scope="row">{labelOf(conflict, names)}</th>
              <td>{conflict.subject ? readable(objectOf(conflict.subject, names).type || '') : ''}</td>
              <td>{#if conflict.predicate}<Term iri={conflict.predicate} />{:else}{conflict.subject ? 'The complete object' : 'The complete data'}{/if}<Profile of={profileOf(conflict.graph)} /></td>
              <td class="text wide"><RadioButtonGroup hideLegend legendText={`Correct value: ${labelOf(conflict, names)}${conflict.predicate ? `, ${readable(conflict.predicate)}` : ''}`} orientation="vertical" bind:selected={decisions[keyOf(conflict)]}>
                <RadioButton value="NOW">{#snippet labelChildren()}Keep the present {conflict.predicate ? 'value' : 'data'}: {@render side(conflict, both.now, names)}{/snippet}</RadioButton>
                <RadioButton value="BEFORE">{#snippet labelChildren()}Use the {conflict.predicate ? 'value' : 'data'} before the commit: {@render side(conflict, both.before, names)}{/snippet}</RadioButton>
              </RadioButtonGroup></td></tr>
          {/if}
        {/each}
      </Table>
    {/snippet}
  </Loader>
  {#if conflicts.length > ROWS}
    <div class="row centered"><span>{page * ROWS + 1} to {page * ROWS + visible.length} of {counted(conflicts.length, 'decision')}</span>
      <Button size="small" kind="ghost" disabled={!page} on:click={() => { page-- }}>Previous</Button>
      <Button size="small" kind="ghost" disabled={(page + 1) * ROWS >= conflicts.length} on:click={() => { page++ }}>Next</Button></div>
  {/if}
  <div class="row centered"><Button size="small" disabled={isBusy || open > 0} on:click={() => onready(decisions)}>Show the preview</Button>
    <span role="status">{open ? `${counted(open, 'decision is', 'decisions are')} missing.` : 'All decisions are complete.'}</span></div>
</section>
