<script>
  import { Button, InlineLoading, TextInput } from 'carbon-components-svelte'
  import { localName } from '@cimnemom/cim'
  import { counted, readable } from '../lib/names.js'
  /** Select the objects to which a property refers. The user searches for a name or an identifier. onchange also gets the selected object. */
  let { id, label, helper, value, names, find, isMany, onchange } = $props()
  let isOpen = $state(false)
  let text = $state('')
  let found = $state.raw(null)
  let problem = $state('')
  let isBusy = $state(false)
  let more = $state.raw(new Map())
  const nameOf = (iri) => (more.get(iri) ?? names.get(iri))?.name || (more.get(iri) ?? names.get(iri))?.label || localName(iri)
  async function search(event) {
    event.preventDefault()
    isBusy = true
    problem = ''
    try {
      found = await find(text)
    } catch (error) {
      problem = error.message
    }
    isBusy = false
  }
  function select(object) {
    more = new Map([...more, [object.iri, object]])
    onchange(isMany ? [...value.filter((iri) => iri !== object.iri), object.iri] : [object.iri], object)
    isOpen = false
    found = null
  }
</script>

<div class="link" role="group" aria-labelledby={`${id}-label`}>
  <span class="bx--label" id={`${id}-label`}>{label}</span>
  {#each value as iri (iri)}
    <div class="chosen"><span title={iri}>{nameOf(iri)}</span>
      <Button kind="ghost" size="small" aria-label={`Clear ${nameOf(iri)}`} on:click={() => onchange(value.filter((other) => other !== iri))}>Clear</Button></div>
  {:else}<div class="chosen quiet">No object</div>{/each}
  {#if isOpen}
    <form class="row" onsubmit={search}>
      <TextInput size="sm" {id} labelText="Name or identifier" placeholder="for example T1*" bind:value={text} />
      <Button type="submit" size="small" kind="tertiary">Find</Button>
      <Button size="small" kind="ghost" on:click={() => { isOpen = false }}>Close</Button>
    </form>
    {#if isBusy}<InlineLoading description="Searching …" />{/if}
    {#if problem}<p class="missing" role="alert">{problem}</p>{/if}
    {#if found}
      <p role="status">{found.objects.length ? `${Math.min(20, found.objects.length)} of ${found.isComplete ? '' : 'more than '}${counted(found.objects.length, 'object')}` : 'No object was found.'}</p>
      <ul class="results">{#each found.objects.slice(0, 20) as object (object.iri)}
        <li><Button kind="ghost" size="small" title={object.iri} on:click={() => select(object)}>{object.name || object.label || localName(object.iri)} ({readable(object.type)})</Button></li>
      {/each}</ul>
    {/if}
  {:else}
    <Button kind="tertiary" size="small" aria-label={`${isMany || !value.length ? 'Select' : 'Change'} ${label}`} on:click={() => { isOpen = true }}>{isMany || !value.length ? 'Select' : 'Change'}</Button>
  {/if}
  {#if helper}<div class="bx--form__helper-text">{helper}</div>{/if}
</div>
