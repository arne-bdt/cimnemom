<script>
  import { Button, InlineLoading, TextInput } from 'carbon-components-svelte'
  import { localName } from '@cimnemom/cim'
  import { counted, readable } from '../lib/names.js'
  /**
   * Search for an object with its name or its identifier. Before that, only a button is visible.
   * @param text  the text of the button
   * @param label the name of the button for a screen reader
   * @param find  gets the text of the user, and gives { objects, isComplete }
   */
  let { id, text, label, find, onselect, kind = 'tertiary' } = $props()
  let isOpen = $state(false)
  let wanted = $state('')
  let found = $state.raw(null)
  let problem = $state('')
  let isBusy = $state(false)
  async function search(event) {
    event.preventDefault()
    isBusy = true
    problem = ''
    try {
      found = await find(wanted)
    } catch (error) {
      problem = error.message
    }
    isBusy = false
  }
  function select(object) {
    isOpen = false
    found = null
    onselect(object)
  }
</script>

{#if isOpen}
  <form class="row" onsubmit={search}>
    <TextInput size="sm" {id} labelText="Name or identifier" placeholder="for example T1*" bind:value={wanted} />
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
  <Button {kind} size="small" aria-label={label} on:click={() => { isOpen = true }}>{text}</Button>
{/if}
