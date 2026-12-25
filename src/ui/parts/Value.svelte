<script>
  import { localName } from '../lib/schema.js'
  import { showTime } from '../lib/model.js'
  import ObjectLink from './ObjectLink.svelte'
  /** One value: a link to an object, a value of an enumeration, or a text with its unit. */
  let { value, info, names, selection } = $props()
  const target = $derived(value.type === 'uri' ? names.get(value.value) : null)
</script>

{#if target}<ObjectLink {selection} object={target} /> <span class="quiet">{localName(target.type)}</span>
{:else if value.type === 'uri' && (info?.isEnumeration || !/^urn:uuid:/i.test(value.value))}<span title={value.value}>{info?.isEnumeration ? localName(value.value).replace(/^.*\./, '') : value.value}</span>
{:else if value.type === 'uri'}<code>{value.value}</code> <span class="mark missing" title="The context contains no object with this identifier.">✖ missing</span>
{:else if value.datatype?.endsWith('#dateTime')}<span title={value.value}>{showTime(value.value)}</span>
{:else}{value.value}{info?.unit ? ` ${info.unit}` : ''}{/if}
