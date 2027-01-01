<script>
  import { tick } from 'svelte'
  import { Button } from 'carbon-components-svelte'
  import { localName } from '@cimnemom/cim'
  import { whoChangesProfile } from '../lib/access.js'
  import { choiceName, namesOfProperties, readable } from '../lib/names.js'
  import { TSM } from '../lib/seriesnames.js'
  import { useTerms } from '../lib/terms.svelte.js'
  import FormField from './FormField.svelte'
  import Profile from './Profile.svelte'
  /**
   * The targets of time series in the form of their object. The tag of the design item is in seriesform.js.
   * @param series   the result of seriesForm
   * @param find     gives the search for a field and a stored graph
   * @param onadd    gets the type of a new target and its graph
   * @param onremove gets a target. The other functions also get the target first.
   */
  let { series, result, selection, objectOf, find, onselect, onadd, onremove, onkeep, onenter, onforget } = $props()
  const terms = useTerms()
  const titleOf = (type) => terms.mode === 'cim' ? localName(type) : readable(type)
  /** For example "p from PLAN.1" */
  function nameOf(target) {
    const input = (name) => { const field = target.section.fields.find(({ property }) => property === name); return field ? [target.inputOf(target.section, field)].flat()[0] : '' }
    const [property, id] = [input(TSM.propertyOf), input(TSM.seriesOf)]
    return property || id ? `${property ? choiceName(property) : 'No property'} from ${id ? objectOf(id)?.name || localName(id) : 'no series'}` : `${target.isNew ? 'New ' : ''}${titleOf(target.type)}`
  }
  let section = $state(null)
  /** The keyboard continues at the new target. After the removal of a new target, it continues at the heading of the section. */
  async function add(type) {
    onadd(type, series.graph)
    await tick()
    const headings = section.querySelectorAll('.target h3')
    headings[headings.length - 1]?.focus()
  }
  async function change(target) {
    if (target.isRemoved) return onkeep(target)
    onremove(target)
    if (target.isNew) {
      await tick()
      section.querySelector('summary').focus()
    }
    return undefined
  }
  const NO_FINDINGS = []
  const shared = $derived({ ...result, findings: NO_FINDINGS })
</script>

<details class="group" open id="series" bind:this={section}>
  <summary><h2>Values from series <Profile of={series.profile} /></h2>{#if series.changed}<span class="count">{series.changed} changed</span>{/if}</summary>
  {#if series.isLocked}<p class="locked" role="status">{whoChangesProfile([series.profile])}</p>{/if}
  {#each series.targets as target, i (target.object)}
    {const name = $derived(nameOf(target))}
    {const labels = $derived(namesOfProperties(target.section.fields.map(({ property }) => property), terms.mode))}
    <div class="target" role="group" aria-labelledby={`target-${i}`}>
      <div class="title-line"><h3 id={`target-${i}`} tabindex="-1">{name}</h3>
        {#if !series.isLocked}<Button kind="ghost" size="small" aria-label={`${target.isRemoved ? 'Keep' : 'Delete'} ${name}`} on:click={() => change(target)}>{target.isRemoved ? 'Keep' : 'Delete'}</Button>{/if}</div>
      {#if target.isRemoved}<p role="status">Your changes delete this target. The series stays.</p>
      {:else}
        <div class="fields">
          {#each target.shown as field (field.property)}
            <FormField {field} section={target.section} form={target} result={shared} {labels} {selection} isNew={target.isNew} {objectOf} find={find(field, field.property === TSM.seriesOf ? target.graph : '')} {onselect}
              onenter={(pairs) => onenter(target, pairs)} onforget={(key) => onforget(target, key)} />
          {/each}
        </div>
        {#if target.missing.length}<p class="problem" role="status">The schema makes these values necessary: {target.missing.map((field) => labels.get(field.property)).join(', ')}. You can add them later.</p>{/if}
      {/if}
    </div>
  {:else}<p class="note">No series supplies values for this object.</p>{/each}
  {#if !series.isLocked && series.graph}
    {#if series.isFirst}<p class="note" role="status">This authority has no mapping of time series. The page makes the mapping together with your first target. A new mapping contains no series, thus you can select the series only later.</p>{/if}
    <div class="row note">{#each series.types as type (type)}<Button kind="tertiary" size="small" on:click={() => add(type)}>New {titleOf(type)}</Button>{/each}</div>
  {/if}
</details>
