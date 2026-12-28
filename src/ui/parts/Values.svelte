<script>
  import { localName } from '@cimnemom/cim'
  import { showTime } from '../lib/model.js'
  import { choiceName, readable } from '../lib/names.js'
  import { useTerms } from '../lib/terms.svelte.js'
  import { isNumeric, scaleOf, showFixed } from '../lib/units.js'
  import { propertyName } from '../lib/references.js'
  import ObjectLink from './ObjectLink.svelte'
  import Term from './Term.svelte'
  /**
   * The values of one property: links to objects, values of an enumeration, times, or numbers with their unit.
   * @param scale the unit and the decimals of a column. Then the cells show no unit, because the header shows it.
   */
  let { values, property, names = new Map(), selection = null, scale = null, empty = '–', hasTypes = false } = $props()
  const terms = useTerms()
  const term = $derived(terms.get(property))
  const isObject = (value) => /^urn:uuid:/i.test(value.value)
  const isNumber = (value) => isNumeric(value.datatype) || Boolean(term?.unit)
</script>

{#each values as value, i}{#if i}{', '}{/if}
  {#if value.type === 'uri'}
    {const target = $derived(names.get(value.value))}
    {#if target && selection}<ObjectLink {selection} object={target} />{#if hasTypes}{' '}<span class="quiet">{readable(target.type)}</span>{/if}
    {:else if target}{target.name || target.label || localName(value.value)}
    {:else if isObject(value)}<code>{value.value}</code> <span class="mark missing" title="The context contains no object with this identifier.">✖ missing</span>
    {:else if term?.isEnumeration || terms.get(value.value)?.kind === 'value'}<span title={terms.get(value.value)?.comment || value.value}>{choiceName(value.value)}</span>
    {:else if terms.get(value.value)?.kind === 'property'}<Term iri={value.value} name={propertyName(value.value, terms.mode)} />
    {:else}{value.value}{/if}
  {:else if value.datatype?.endsWith('#dateTime')}<time datetime={value.value} title={value.value}>{showTime(value.value)}</time>
  {:else if isNumber(value)}
    {const own = $derived(scale ?? scaleOf([value.value], term?.unit))}
    <span class="quantity" title={`${value.value}${term?.unit ? ` ${term.unit.text}` : ''}`}>{showFixed(value.value, own.shift, own.decimals)}{scale || !own.text ? '' : ` ${own.text}`}</span>
  {:else}{value.value}{/if}
{:else}<span class="quiet">{empty}</span>{/each}
