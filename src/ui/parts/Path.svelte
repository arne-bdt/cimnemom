<script>
  import { factsQuery, readFacts } from '../lib/objects.js'
  import { containerOf } from '../lib/keys.js'
  import { readNames } from '../lib/view.js'
  import ObjectLink from './ObjectLink.svelte'
  /** The way from the region to the object, for example region, substation and voltage level. */
  let { context, object, selection } = $props()
  const MOST = 8
  let path = $state.raw([])
  /** The line keeps its space during the queries. Otherwise the page moves below the pointer. */
  let isReading = $state(true)
  // [impl->dsn~ui-path~1]
  async function read(start, signal) {
    const found = []
    let next = containerOf(start.groups.flatMap(({ properties }) => properties.flatMap(({ property, values }) => values.map((value) => ({ property, value })))))
    while (next && found.length < MOST && !found.some(({ iri }) => iri === next)) {
      const [rows, names] = await Promise.all([context.ask(factsQuery(next, context.graphs)), readNames(context, [next])])
      if (signal.aborted) return
      if (!names.has(next)) break
      found.unshift(names.get(next))
      path = [...found]
      next = containerOf(readFacts(rows, context.classes).groups.flatMap(({ properties }) => properties.flatMap(({ property, values }) => values.map((value) => ({ property, value })))))
    }
  }
  $effect(() => {
    const request = new AbortController()
    // Without the path, the page is still complete.
    read(object, request.signal).catch(() => {}).finally(() => { if (!request.signal.aborted) isReading = false })
    return () => request.abort()
  })
</script>

{#if path.length || isReading}
  <nav class="path" aria-label="Location of the object"><ol>{#if !path.length}<li aria-hidden="true">&nbsp;</li>{/if}{#each path as item (item.iri)}<li><ObjectLink {selection} object={item} /></li>{/each}</ol></nav>
{/if}
