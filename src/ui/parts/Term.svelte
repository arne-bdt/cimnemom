<script>
  import { localName } from '@cimnemom/cim'
  import { choiceName, readable } from '../lib/names.js'
  import { useTerms } from '../lib/terms.svelte.js'
  import Profile from './Profile.svelte'
  /**
   * The name of a class, a property or a value of an enumeration, with its description.
   * The description opens below the pointer, and also if the user selects the name with the keyboard or on a touch screen.
   */
  let { iri, name = '', unit = '', profile = null, isIcon = false } = $props()
  const terms = useTerms()
  const term = $derived(terms.get(iri))
  const text = $derived(name || (terms.mode === 'cim' ? localName(iri) : term?.kind === 'value' ? choiceName(iri) : readable(iri)))
  const isOpen = $derived(terms.card?.iri === iri && terms.card.isPinned)
</script>

<button type="button" class={isIcon ? 'about' : 'term'} aria-expanded={isOpen} aria-label={isIcon ? `About ${text}` : undefined}
  onclick={(event) => { event.preventDefault(); event.stopPropagation(); terms.toggle(event.currentTarget, { iri }) }}
  onpointerenter={(event) => event.pointerType === 'mouse' && terms.hover(event.currentTarget, { iri })} onpointerleave={() => terms.leave()}>{isIcon ? 'i' : text}</button>{#if unit && !isIcon}<span class="unit">{' '}in {unit}</span>{/if}{#if profile}<Profile of={profile} />{/if}
