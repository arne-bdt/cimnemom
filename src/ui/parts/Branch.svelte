<script>
  import { counted, readable } from '../lib/names.js'
  import { toggled } from '../lib/settings.js'
  import { keep } from '../lib/way.svelte.js'
  import Branch from './Branch.svelte'
  /** Some containers and everything below them. A list with more than one type has one group for each type. The place is different for each list. */
  let { place, nodes, read, open, selected, link, isTop = false } = $props()
  const groups = $derived(Object.entries(Object.groupBy(nodes, ({ type }) => type)))
  /** The selected container is visible after the user comes from a different page. */
  const show = (element) => { if (element.classList.contains('selected') && !matchMedia('(max-width: 56rem)').matches) element.scrollIntoView({ block: 'nearest' }) }
  const plural = (type) => counted(2, readable(type)).slice(2)
  const closed = keep((() => `closed ${place}`)(), [])
  const opened = keep((() => `opened ${place}`)(), [])
  const isOpen = (key, byDefault) => opened.value.includes(key) || byDefault && !closed.value.includes(key)
  function toggle(key, byDefault) {
    const now = isOpen(key, byDefault)
    opened.value = toggled(opened.value, key, !now)
    closed.value = toggled(closed.value, key, now)
  }
</script>

{#snippet list(items)}
  {#each items as node (node.iri)}
    {const isFirst = $derived(open.includes(node.iri))}
    <li>
      <div class={['node', node.iri === selected && 'selected']} {@attach show}>
        {#if node.count}<button type="button" class="open" aria-expanded={isOpen(node.iri, isFirst)} aria-label={`Containers in ${node.name || node.iri}`} onclick={() => toggle(node.iri, isFirst)}><span aria-hidden="true">{isOpen(node.iri, isFirst) ? '▾' : '▸'}</span></button>{:else}<span class="open"></span>{/if}
        <a href={link(node.iri)} aria-current={node.iri === selected ? 'true' : undefined}>{node.name || node.iri}</a>{#if groups.length < 2 && !isTop}{' '}<span class="quiet">{readable(node.type)}</span>{/if}
      </div>
      {#if node.count && isOpen(node.iri, isFirst)}
        {#await read(node.iri)}<p class="quiet">Loading …</p>{:then children}<Branch place={node.iri} nodes={children} {read} {open} {selected} {link} />{:catch error}<p class="missing">{error.message}</p>{/await}
      {/if}
    </li>
  {/each}
{/snippet}

<ul class="branches">
  {#if groups.length < 2}{@render list(nodes)}
  {:else}
    {#each groups as [type, items], i (type)}
      {const byDefault = $derived(i === 0 && !(isTop && open.length) || items.some(({ iri }) => open.includes(iri) || iri === selected))}
      <li><div class="node"><button type="button" class="open group" aria-expanded={isOpen(type, byDefault)} onclick={() => toggle(type, byDefault)}><span aria-hidden="true">{isOpen(type, byDefault) ? '▾' : '▸'}</span> {plural(type)} <span class="quiet">{items.length.toLocaleString('en')}</span></button></div>
        {#if isOpen(type, byDefault)}<ul class="branches">{@render list(items)}</ul>{/if}</li>
    {/each}
  {/if}
</ul>
