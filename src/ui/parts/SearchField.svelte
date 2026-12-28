<script>
  import { localName, profileOf } from '@cimnemom/cim'
  import { findProposals } from '../lib/find.js'
  import * as model from '../lib/model.js'
  import { counted, readable } from '../lib/names.js'
  import { Proposals } from '../lib/proposals.svelte.js'
  import { useTerms } from '../lib/terms.svelte.js'
  import ProposalList from './ProposalList.svelte'
  /** The search for objects. While the user writes, it proposes types and objects. "Enter" shows all results. */
  let { id, selection, data, navigate, value = $bindable(''), field = $bindable(null), label, placeholder, onclear = undefined, ...rest } = $props()
  const terms = useTerms()
  const nameOf = (type) => terms.mode === 'cim' ? localName(type) : readable(type)
  const proposals = new Proposals((text, signal) => data?.base && !data.problem ? findProposals(data, selection, text, signal) : [])
  const isPicture = ({ graph }) => ['DL', 'GL'].includes(profileOf(graph ?? ''))
  function select({ type, object }) {
    navigate({ ...model.NO_DETAILS, ...type ? { view: 'objects', type: type.type } : { view: 'object', object: object.iri } })
    value = ''
    field.blur()
  }
</script>

<input {id} type="search" role="combobox" autocomplete="off" spellcheck="false" bind:this={field} bind:value {placeholder} aria-label={label} aria-expanded={proposals.isOpen} aria-controls={`${id}-list`} aria-autocomplete="list"
  aria-activedescendant={proposals.isOpen && proposals.active >= 0 ? `${id}-list-${proposals.active}` : undefined} oninput={(event) => { proposals.enter(event.currentTarget.value); if (!event.currentTarget.value) onclear?.() }}
  onkeydown={(event) => proposals.key(event, select)} onblur={() => proposals.close()} {...rest} />
<ProposalList id={`${id}-list`} {proposals} anchor={field} label="Proposals" onselect={select}>
  {#snippet item({ type, object })}
    {#if type}<strong>{nameOf(type.type)}</strong> <span class="quiet">all {counted(type.total, 'object')}</span>
    {:else}<span>{object.name || object.label || localName(object.iri)}</span> <span class="quiet">{nameOf(object.type)}{isPicture(object) ? ' (drawing)' : ''}</span>{/if}
  {/snippet}
</ProposalList>
