<script>
  import { localName } from '@cimnemom/cim'
  import { readable } from '../lib/names.js'
  import { identifier } from '../lib/objects.js'
  import { Proposals } from '../lib/proposals.svelte.js'
  import ProposalList from './ProposalList.svelte'
  /** A cell of a table with a link. It shows the name of the object. The user writes a part of a name and selects an object from the list. */
  let { id, label, text, nameOf, find, isMany, isChanged, problem, onchange, onpaste } = $props()
  let field = $state(null)
  const proposals = new Proposals((entered, signal) => find(entered, signal))
  const links = $derived(text.split(/\s+/).filter(Boolean))
  const isKnown = $derived(links.length > 0 && links.every((item) => identifier(item) && nameOf(identifier(item))))
  const shown = $derived(isKnown ? links.map((item) => nameOf(identifier(item))).join(', ') : text)
  function select({ object }) {
    const old = isMany && isKnown ? links.filter((item) => item !== object.iri) : []
    onchange([...old, object.iri].join(' '), object)
  }
</script>

<input {id} class={['cell', isChanged && 'changed']} role="combobox" autocomplete="off" spellcheck="false" bind:this={field} value={shown} title={text} aria-label={label} aria-invalid={Boolean(problem)} aria-describedby={problem ? id.replace('cell', 'note') : undefined}
  aria-expanded={proposals.isOpen} aria-controls={`${id}-list`} aria-autocomplete="list" aria-activedescendant={proposals.isOpen && proposals.active >= 0 ? `${id}-list-${proposals.active}` : undefined}
  onfocus={() => field.select()} oninput={(event) => { onchange(event.currentTarget.value); proposals.enter(event.currentTarget.value) }} onkeydown={(event) => proposals.key(event, select)} onblur={() => proposals.close()} {onpaste} />
<ProposalList id={`${id}-list`} {proposals} anchor={field} label="Objects" onselect={select}>
  {#snippet item({ object })}<span>{object.name || object.label || localName(object.iri)}</span> <span class="quiet">{readable(object.type)}</span>{/snippet}
</ProposalList>
