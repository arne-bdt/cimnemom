<script>
  import { Button } from 'carbon-components-svelte'
  import { localName } from '@cimnemom/cim'
  import ObjectSearch from './ObjectSearch.svelte'
  /** Select the objects to which a property refers. The user searches for a name or an identifier. onchange also gets the selected object. */
  let { id, label, helper, value, names, find, isMany, onchange } = $props()
  let more = $state.raw(new Map())
  const nameOf = (iri) => (more.get(iri) ?? names.get(iri))?.name || (more.get(iri) ?? names.get(iri))?.label || localName(iri)
  const action = $derived(isMany || !value.length ? 'Select' : 'Change')
  function select(object) {
    more = new Map([...more, [object.iri, object]])
    onchange(isMany ? [...value.filter((iri) => iri !== object.iri), object.iri] : [object.iri], object)
  }
</script>

<div class="link" role="group" aria-labelledby={`${id}-label`}>
  <span class="bx--label" id={`${id}-label`}>{label}</span>
  {#each value as iri (iri)}
    <div class="chosen"><span title={iri}>{nameOf(iri)}</span>
      <Button kind="ghost" size="small" aria-label={`Clear ${nameOf(iri)}`} on:click={() => onchange(value.filter((other) => other !== iri))}>Clear</Button></div>
  {:else}<div class="chosen quiet">No object</div>{/each}
  <ObjectSearch {id} text={action} label={`${action} ${label}`} {find} onselect={select} />
  {#if helper}<div class="bx--form__helper-text">{helper}</div>{/if}
</div>
