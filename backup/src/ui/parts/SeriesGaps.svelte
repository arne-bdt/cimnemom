<script>
  import { Checkbox } from 'carbon-components-svelte'
  import { localName } from '@cimnemom/cim'
  import { withFirstData } from '../lib/firstdata.js'
  import { serviceOf } from '../lib/keys.js'
  import * as model from '../lib/model.js'
  import { counted, readable } from '../lib/names.js'
  import { hasSum } from '../lib/differences.js'
  import { nounOf } from '../lib/places.js'
  import { propertyName } from '../lib/references.js'
  import { ROWS, connectTo, readGaps, withMappings } from '../lib/series.js'
  import { useTerms } from '../lib/terms.svelte.js'
  import { columnScale, scaleOf, showFixed, showNumber } from '../lib/units.js'
  import { readNames } from '../lib/view.js'
  import Loader from './Loader.svelte'
  import ObjectLink from './ObjectLink.svelte'
  import Pages from './Pages.svelte'
  import StartEdit from './StartEdit.svelte'
  import Table from './Table.svelte'
  /**
   * The objects of one type that have a value for a property, but no series.
   * The tag of the design item is in series.js.
   * @param row    a line of the coverage
   * @param source the data in which the functions of series.js search
   */
  let { row, source, selection, data, navigate } = $props()
  const terms = useTerms()
  const page = $derived(Math.max(0, Number.parseInt(selection.page, 10) || 0))
  const region = $derived(selection.with)
  const isInService = $derived(selection.state === 'in')
  const load = $derived.by(() => {
    const [own, now, filter] = [row, source, { page, region, isInService }]
    return async () => {
      const found = await readGaps(now, own, filter)
      // The stored graphs contain all objects of the page, thus the names are the same.
      const graphs = [...new Set(now.models.map((item) => item.data))]
      const names = await readNames({ ...now, graphs }, [...found.regions.map((item) => item.region), ...found.objects.filter(({ name }) => !name).map(({ iri }) => iri)].filter(Boolean))
      return { ...found, names }
    }
  })
  const hasService = $derived(Boolean(serviceOf(source.properties)))
  const unit = $derived(terms.get(row.property)?.unit)
  const isPower = $derived(row.isNumber && hasSum(row, unit))
  const models = $derived(withMappings(withFirstData(source.models, data.entries, source.classes), source.classes))
  const title = $derived(`${propertyName(row.property, terms.mode)}: ${nounOf(row.type, 2, terms.mode)} without a series`)
  const inUnit = (text, scale) => scale.text ? `${text} in ${scale.text}` : text
  const show = (node) => node.scrollIntoView({ block: 'nearest', behavior: matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth' })
</script>

<h2 {@attach show}>{title}</h2>
{#if hasService}
  <div class="filter"><Checkbox labelText="Hide objects that are out of service" checked={isInService} on:check={(event) => { if (event.detail !== isInService) navigate({ state: event.detail ? 'in' : '', page: '' }) }} /></div>
{/if}
<Loader {load} title="The objects without a series did not load">
  {#snippet children({ regions, count, objects, names })}
    {const nameOf = $derived((id) => id && id !== 'none' ? names.get(id)?.name || names.get(id)?.label || id : 'without a region')}
    {const hasRegions = $derived(regions.some((item) => item.region))}
    {const choose = (id) => navigate({ with: id === region ? '' : id, page: '' })}
    {#if hasRegions}
      {const scale = $derived(scaleOf(regions.map(({ rest }) => String(rest)), unit))}
      <Table label="Regions" columns={['Region', { text: 'With a series', isNumber: true }, { text: 'Without', isNumber: true }, ...isPower ? [{ text: inUnit('Power without a series', scale), isNumber: true }] : []]}>
        {#each regions as item (item.region)}
          {const id = $derived(item.region || 'none')}
          <tr class={{ chosen: id === region }}><th scope="row"><button type="button" class="plain" aria-pressed={id === region} onclick={() => choose(id)}>{nameOf(id)}</button></th><td class="number">{item.connected.toLocaleString('en')} of {item.total.toLocaleString('en')}</td><td class="number">{(item.total - item.connected).toLocaleString('en')}</td>
            {#if isPower}<td class="number">{Number(Number(showNumber(String(item.rest), scale.shift)).toFixed(1)).toLocaleString('en')}</td>{/if}</tr>
        {/each}
      </Table>
    {/if}
    <p role="status">{counted(count, 'object')} without a series{region ? `, ${region === 'none' ? '' : 'region '}${nameOf(region)}` : ''}.{#if region}{' '}<button type="button" class="copy" onclick={() => choose(region)}>Show all regions</button>{/if}</p>
    {#if objects.length}
      {const scale = $derived(row.isNumber ? columnScale(objects.map(({ value }) => value), unit) : { text: '', shift: 0, decimals: null })}
      <Table label="Objects without a series" columns={['Object', { text: inUnit(terms.mode === 'cim' ? localName(row.property) : readable(row.property), scale), isNumber: row.isNumber }, ...hasRegions ? ['Region'] : [], ...hasService ? ['In service'] : [], { header: action }]}>
        {#each objects as object (object.iri)}
          <tr><th scope="row"><ObjectLink {selection} object={{ ...object, label: names.get(object.iri)?.label }} /></th><td class={{ number: row.isNumber }}>{row.isNumber ? showFixed(object.value, scale.shift, scale.decimals) : object.value}</td>
            {#if hasRegions}<td>{object.region ? nameOf(object.region) : '–'}</td>{/if}{#if hasService}<td>{object.isOut === null ? '–' : object.isOut ? 'no' : 'yes'}</td>{/if}
            <td><div class="actions"><StartEdit {selection} {navigate} kind="ghost" change={{ ...model.NO_DETAILS, view: 'edit', ...connectTo(object, row, models) }}>Connect<span class="hidden">{' '}{object.name || object.iri}</span></StartEdit></div></td></tr>
        {/each}
      </Table>
    {/if}
    <Pages {page} size={ROWS} {count} unit="object" label="Pages of the objects" open={(next) => navigate({ page: next ? String(next) : '' })} />
  {/snippet}
</Loader>
{#snippet action()}<span class="hidden">Action</span>{/snippet}
