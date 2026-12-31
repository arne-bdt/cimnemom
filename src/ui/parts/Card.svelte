<script>
  import { localName } from '@cimnemom/cim'
  import { keyProperties } from '../lib/keys.js'
  import { contextParameters, withTime } from '../lib/model.js'
  import { choiceName, readable } from '../lib/names.js'
  import { once } from '../lib/once.js'
  import { factsQuery, readFacts } from '../lib/objects.js'
  import { useTerms } from '../lib/terms.svelte.js'
  import { openContext, readNames } from '../lib/view.js'
  import Copy from './Copy.svelte'
  import Profile from './Profile.svelte'
  import Values from './Values.svelte'
  /** The description of a name from the schemas, or the most important values of an object. There is only one card on the page. */
  const terms = useTerms()
  const card = $derived(terms.card)
  const term = $derived(card?.iri ? terms.get(card.iri) : null)
  let size = $state({ width: 0, height: 0 })
  let position = $state.raw({ left: 0, top: 0 })
  $effect(() => {
    if (!card) return
    if (!card.anchor.isConnected) { terms.close(); return }
    const box = card.anchor.getBoundingClientRect()
    const isBelow = box.bottom + size.height + 12 < innerHeight || box.top < size.height + 12
    position = { left: Math.max(8, Math.min(box.left, document.documentElement.clientWidth - size.width - 8)) + scrollX, top: (isBelow ? box.bottom + 6 : box.top - size.height - 6) + scrollY }
  })

  const contexts = new Map()
  /** Many previews on one page have the same context. */
  function contextOf(selection) {
    const key = `${terms.data.base} ${terms.data.commit} ${contextParameters(withTime(selection, terms.data.entries))}`
    if (!contexts.has(key)) { contexts.clear(); contexts.set(key, once(() => openContext(terms.data, selection))) }
    return contexts.get(key)()
  }
  // [impl->dsn~ui-preview~1]
  async function preview({ object, selection }) {
    const context = await contextOf(selection)
    const facts = readFacts(await context.ask(factsQuery(object.iri, context.graphs)), context.classes)
    const all = facts.groups.flatMap((group) => group.properties.map((item) => ({ ...item, profile: group.profile })))
    const shown = keyProperties(all.map(({ property }) => property), 7).map((iri) => all.find(({ property }) => property === iri))
    const links = shown.flatMap(({ values }) => values).filter((value) => value.type === 'uri').map(({ value }) => value)
    return { type: facts.type, shown, names: await readNames(context, [...new Set(links)]) }
  }
  function onkeydown(event) {
    if (event.key !== 'Escape' || !card) return
    terms.close()
    event.stopPropagation()
  }
  const onpointerdown = (event) => { if (card?.isPinned && !event.target.closest?.('.card, .term, .about')) terms.close() }
</script>

<svelte:document {onkeydown} {onpointerdown} />

<!-- A screen reader tells the content when the user opens the card. -->
<div aria-live="polite">
  {#if card}
    <div class="card" role="group" aria-label={card.iri ? 'Description' : 'Preview'} style:left={`${position.left}px`} style:top={`${position.top}px`} bind:clientWidth={size.width} bind:clientHeight={size.height}
      onpointerenter={() => terms.stay()} onpointerleave={() => terms.leave()}>
      {#if card.iri}
        <p class="title">{term?.kind === 'value' ? choiceName(card.iri) : readable(card.iri)}</p>
        {#each term?.descriptions ?? [] as { text, profiles } (text)}<p>{text}{#if term.descriptions.length > 1}{' '}<Profile of={profiles} isQuiet />{/if}</p>
        {:else}<p>The schemas of this dataset contain no description.</p>{/each}
        <dl>
          {#if term?.unit}<dt>Unit</dt><dd>{term.unit.text}</dd>{/if}
          {#if term?.datatype || term?.range}<dt>Type</dt><dd>{term.datatype || localName(term.range)}</dd>{/if}
          {#if term?.profiles.length}<dt>Profiles</dt><dd><Profile of={term.profiles} /></dd>{/if}
          <dt>CIM name</dt><dd><code title={card.iri}>{localName(card.iri)}</code> <Copy text={card.iri} label="the IRI" /></dd>
        </dl>
      {:else}
        <p class="title">{card.object.name || card.object.label || 'Object without a name'}</p>
        {#await preview(card)}<p class="quiet">Loading …</p>{:then { type, shown, names }}
          <p class="quiet">{type ? readable(type) : 'No type'}</p>
          <dl>{#each shown as { property, values, profile } (property)}<dt>{readable(property)}</dt><dd><Values {values} {property} {names} /> <Profile of={profile} isQuiet /></dd>{/each}</dl>
        {:catch}<p class="quiet">The values are not available.</p>{/await}
      {/if}
    </div>
  {/if}
</div>
