<script>
  import { localName } from '@cimnemom/cim'
  import * as model from '../lib/model.js'
  import { readable } from '../lib/names.js'
  import { useTerms } from '../lib/terms.svelte.js'
  /** The usual equipment with the number of the objects. */
  let { types, selection } = $props()
  const MOST = 2
  const terms = useTerms()
  const nameOf = (type) => terms.mode === 'cim' ? localName(type) : readable(type)
  const linkOf = (type) => model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'objects', type })
</script>

<ul class="type-tiles" aria-label="Usual types">
  {#each types as item (item.type)}
    <li><a class="all" href={linkOf(item.type)}><strong>{item.total.toLocaleString('en')}</strong> <span>{nameOf(item.type)}</span></a>
      {#if item.parts.length}<small class="quiet">{#each item.parts.slice(0, MOST) as part (part.type)}<a href={linkOf(part.type)}>{part.count.toLocaleString('en')} {nameOf(part.type)}</a>{/each}{item.parts.length > MOST ? `and ${item.parts.length - MOST} more` : ''}</small>{/if}</li>
  {/each}
</ul>
