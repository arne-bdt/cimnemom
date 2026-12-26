<script>
  import { localName } from '@cimnemom/cim'
  import { namesOfProperties } from '../lib/names.js'
  import { useTerms } from '../lib/terms.svelte.js'
  import Table from './Table.svelte'
  import Term from './Term.svelte'
  import Values from './Values.svelte'
  /** Properties with their values from two or more sides, for example before and after a change. */
  let { label, properties, sides, names, profile = null, selection = null } = $props()
  const terms = useTerms()
  const texts = $derived(namesOfProperties(properties.map(({ property }) => property), terms.mode))
</script>

<Table {label} columns={['Property', ...sides.map(([, title]) => title)]}>
  {#each properties as item (item.property)}
    <tr><th scope="row">{#if /#type$/.test(item.property)}Type{:else}<Term iri={item.property} name={texts.get(item.property)} {profile} />{/if}</th>
      {#each sides as [key] (key)}<td class="text">{#if /#type$/.test(item.property)}{(item[key] ?? []).map(({ value }) => localName(value)).join(', ') || '–'}{:else}<Values values={item[key] ?? []} property={item.property} {names} {selection} />{/if}</td>{/each}</tr>
  {/each}
</Table>
