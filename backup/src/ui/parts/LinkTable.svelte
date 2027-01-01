<script>
  import { localName } from '@cimnemom/cim'
  import { PAGE } from '../lib/movetexts.js'
  import { readable } from '../lib/names.js'
  import { dataText, placeOf } from '../lib/places.js'
  import { useTerms } from '../lib/terms.svelte.js'
  import ObjectLink from './ObjectLink.svelte'
  import Pages from './Pages.svelte'
  import Table from './Table.svelte'
  import Term from './Term.svelte'
  /**
   * Links that a move cut. A user knows the line and not its terminal, thus the line comes first.
   * @param links the links from the service: { object, type, name, equipment, property, target, targetName, graph }
   * @param count the number of all links, if the list contains only some of them
   */
  let { selection, links, count = links.length, label, entries } = $props()
  const ROWS = 50
  const terms = useTerms()
  let page = $state(0)
  const hasData = $derived(links.some(({ graph }) => graph))
  const typeText = (type) => !type ? '' : terms.mode === 'cim' ? localName(type) : readable(type)
</script>

<!-- [impl->dsn~ui-move-open-links~1] -->
<Table {label} columns={[...PAGE.linkColumns, ...hasData ? [PAGE.linkData] : []]}>
  {#each links.slice(page * ROWS, (page + 1) * ROWS) as item (`${item.graph} ${item.object} ${item.property} ${item.target}`)}
    {const main = $derived(item.equipment ?? item)}
    <tr><th scope="row"><ObjectLink {selection} object={{ iri: main.object, name: main.name, label: typeText(main.type) }} />{#if item.equipment}{' '}<span class="quiet">{PAGE.partOf(item.name ? `${typeText(item.type)} ${item.name}` : typeText(item.type))}</span>{/if}</th>
      <td><Term iri={item.property} /></td><td class="text"><ObjectLink {selection} object={{ iri: item.target, name: item.targetName }} /></td>{#if hasData}<td class="text">{item.graph ? dataText(placeOf(item.graph, entries)) : ''}</td>{/if}</tr>
  {/each}
</Table>
<Pages {page} size={ROWS} count={links.length} unit="link" {label} open={(number) => { page = number }} />
{#if count > links.length}<p>{PAGE.doneMore(count - links.length)}</p>{/if}
