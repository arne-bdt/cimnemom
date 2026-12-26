<script>
  import { localName, profileOf } from '@cimnemom/cim'
  import { readable } from '../lib/names.js'
  import PropertyTable from './PropertyTable.svelte'
  /** The changed objects with the values before and after the change. */
  let { result, linkOf, action } = $props()
  const nameOf = (object) => object.name || localName(object.iri)
</script>

{#if result.count > result.objects.length}<p>These are the first {result.objects.length} of {result.count} objects.</p>{/if}
{#each result.objects as object (`${object.graph} ${object.iri}`)}
  <h3>{#if object.state === 'deleted'}{nameOf(object)}{:else}<a href={linkOf(object)}>{nameOf(object)}</a>{/if}
    <span class="quiet">{object.type ? readable(object.type) : ''} – {object.state}</span></h3>
  <p class="quiet"><code>{object.graph}</code> {@render action?.(object)}</p>
  <PropertyTable label={`Changes of ${nameOf(object)}`} properties={object.properties} sides={[['before', 'Before'], ['after', 'After']]} names={result.names} profile={profileOf(object.graph)} />
{/each}
