<script>
  import { localName } from '../lib/schema.js'
  import Table from './Table.svelte'
  /** The changed objects with the values before and after the change. */
  let { result, linkOf, action } = $props()
  const show = (values, info) => values.map((value) => `${value.type === 'uri' ? localName(value.value) : value.value}${info?.unit && value.type === 'literal' ? ` ${info.unit}` : ''}`).join(', ') || '–'
</script>

{#if result.count > result.objects.length}<p>These are the first {result.objects.length} of {result.count} objects.</p>{/if}
{#each result.objects as object (`${object.graph} ${object.iri}`)}
  <h3>{#if object.state === 'deleted'}{object.name || localName(object.iri)}{:else}<a href={linkOf(object)}>{object.name || localName(object.iri)}</a>{/if}
    <span class="quiet">{localName(object.type ?? '')} – {object.state}</span></h3>
  <p class="quiet"><code>{object.graph}</code> {@render action?.(object)}</p>
  <Table label={`Changes of ${object.name || object.iri}`} columns={['Property', 'Before', 'After']}>
    {#each object.properties as item (item.property)}
      <tr><th scope="row" title={item.property}>{localName(item.property)}</th><td class="text">{show(item.before, result.info.get(item.property))}</td><td class="text">{show(item.after, result.info.get(item.property))}</td></tr>
    {/each}
  </Table>
{/each}
