<script>
  import { Checkbox, Select, SelectItem } from 'carbon-components-svelte'
  import { localName } from '@cimnemom/cim'
  import { hasSum } from '../lib/differences.js'
  import { withFirstData } from '../lib/firstdata.js'
  import * as model from '../lib/model.js'
  import { counted, readable } from '../lib/names.js'
  import * as series from '../lib/series.js'
  import { SERIES_PROFILE, TSM } from '../lib/seriesnames.js'
  import { readCovered } from '../lib/seriesdata.js'
  import { useTerms } from '../lib/terms.svelte.js'
  import { scaleOf, showNumber } from '../lib/units.js'
  import { VIEWS, hasProfile } from '../lib/views.js'
  import { keep } from '../lib/way.svelte.js'
  import Gaps from '../parts/Gaps.svelte'
  import Loader from '../parts/Loader.svelte'
  import ObjectLink from '../parts/ObjectLink.svelte'
  import Pages from '../parts/Pages.svelte'
  import Profile from '../parts/Profile.svelte'
  import SeriesGaps from '../parts/SeriesGaps.svelte'
  import StartEdit from '../parts/StartEdit.svelte'
  import Hint from '../parts/Hint.svelte'
  import Table from '../parts/Table.svelte'
  import Term from '../parts/Term.svelte'
  let { selection, data, navigate } = $props()
  const terms = useTerms()
  const PROBLEMS = 20
  const problemPage = keep('problemPage', 0)
  // Only these parts of the selection change the numbers. The page does not read them again after the user opens a line.
  const place = $derived(JSON.stringify({ at: selection.at, mas: selection.mas, scenarioTime: selection.scenarioTime, start: selection.start, version: selection.version }))
  const group = $derived(selection.group)
  const hasOthers = $derived(selection.mode === 'all')

  const load = $derived.by(() => {
    const [now, wanted, wantedGroup, others] = [data, JSON.parse(place), group, hasOthers]
    return async () => {
      const profiles = (await now.schemas()).flatMap(({ versions }) => versions ?? [])
      if (!hasProfile(profiles, SERIES_PROFILE)) return { mode: 'profile' }
      const { report, source, mapping, checked } = await readCovered(now, wanted)
      if (!mapping) return { mode: 'empty', report, canAdd: withFirstData(report.models, now.entries, source.classes).some((item) => item.isFirst) }
      const shown = checked.groups.includes(wantedGroup) ? wantedGroup : checked.groups[0] ?? ''
      const rows = await series.readRows(source, checked, shown, others)
      await terms.load(rows.map(({ property }) => property))
      return { mode: 'coverage', report, source, checked, group: shown, rows, isComplete: mapping.isComplete }
    }
  })
  const isCim = $derived(terms.mode === 'cim')
  const nameOf = (iri) => isCim ? localName(iri) : readable(iri)
  const isOpen = (row) => row.type === selection.type && row.property === selection.property && row.profile === selection.profile
  const open = (row) => navigate(isOpen(row) ? { type: '', property: '', profile: '', with: '', page: '' } : { type: row.type, property: row.property, profile: row.profile, with: '', page: '' })
  const number = (count) => count.toLocaleString('en')
</script>

<svelte:head><title>Time series – {selection.dataset} – cimnemom</title></svelte:head>

<h1>Time series</h1>
<Loader {load} title="The mapping of time series did not load">
  {#snippet children(result)}
    {#if result.mode === 'profile'}
      <p role="status">This dataset does not contain the profile for the mapping of time series. An administrator can add it on the page <a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'datasets' })}>{VIEWS.datasets.title}</a>.</p>
    {:else if result.mode === 'empty'}
      <Gaps report={result.report} {selection} />
      <p role="status">The selected data contains no mapping of time series. {#if result.canAdd}It starts with the first provider.{/if}</p>
      {#if result.canAdd}<StartEdit {selection} {navigate} change={{ ...model.NO_DETAILS, view: 'edit', type: TSM.provider }}>New {nameOf(TSM.provider)}</StartEdit>{/if}
    {:else}
      {const { problems, groups } = $derived(result.checked)}
      {const errors = $derived(problems.filter((item) => !item.isWarning).length)}
      {const page = $derived(Math.min(problemPage.value, Math.max(0, Math.ceil(problems.length / PROBLEMS) - 1)))}
      <Gaps report={result.report} {selection} />
      {#if !result.isComplete}<p class="problem" role="status">The mapping has more than {number(series.MOST_TARGETS)} entries, and the page reads only these. Thus the numbers are not correct. Select one authority above.</p>{/if}
      <h2>Problems</h2>
      {#if problems.length}
        <p role="status">{counted(errors, 'error')} and {counted(problems.length - errors, 'warning')}. A target with an error gives no value.</p>
        <Table label="Problems" columns={['Object', 'Level', 'Problem', 'Group']}>
          {#each problems.slice(page * PROBLEMS, (page + 1) * PROBLEMS) as item, i (`${page} ${i}`)}
            <tr><th scope="row"><ObjectLink {selection} object={{ iri: item.iri, name: item.label }} /></th><td>{#if item.isWarning}<span class="mark outdated">▲ warning</span>{:else}<span class="mark missing">✖ error</span>{/if}</td><td class="text wide">{item.text}</td><td>{item.group}</td></tr>
          {/each}
        </Table>
        <Pages {page} size={PROBLEMS} count={problems.length} unit="problem" label="Pages of the problems" open={(next) => { problemPage.value = next }} />
      {:else}<p role="status"><span class="good" aria-hidden="true">✔</span> No problems</p>{/if}

      <h2>Coverage</h2>
      <div class="filter">
        {#if groups.length > 1}<Select size="sm" inline labelText="Group" selected={result.group} on:update={(event) => event.detail !== result.group && navigate({ group: event.detail, page: '', with: '' })}>{#each groups as name (name)}<SelectItem value={name} text={name} />{/each}</Select>
        {:else if groups.length}<span>Group: <strong>{result.group}</strong></span>{/if}
        {#if result.rows.length}<Checkbox labelText="Other types too" checked={hasOthers} on:check={(event) => { if (event.detail !== hasOthers) navigate({ mode: event.detail ? 'all' : '' }) }} />{/if}
      </div>
      {#if result.rows.length}

        {#snippet powerHeader()}Power without a series <Hint about="the power without a series">The sum of the absolute values at the selected time. Thus generation and load do not cancel each other.</Hint>{/snippet}
        <Table label="Coverage" columns={['Type and property', 'Profile', { text: 'With a series', isNumber: true }, { text: 'Without', isNumber: true }, { header: powerHeader, isNumber: true }, 'Unit']}>
          {#each result.rows as row (series.keyOf(row))}
            {const unit = $derived(terms.get(row.property)?.unit)}
            {const scale = $derived(scaleOf([String(row.sum)], unit))}
            {const isPower = $derived(row.isNumber && hasSum(row, unit))}
            {const show = $derived((value) => Number(Number(showNumber(String(value), scale.shift)).toFixed(1)).toLocaleString('en'))}
            <tr class={{ chosen: isOpen(row) }}><th scope="row"><button type="button" class="plain" aria-pressed={isOpen(row)} onclick={() => open(row)}>{nameOf(row.type)}: {nameOf(row.property)}</button> <Term iri={row.property} isIcon /></th><td><Profile of={row.profile} /></td>
              <td class="number">{number(row.connected.size)} of {number(row.total)}</td><td class="number">{number(row.total - row.connected.size)}</td>
              <td class="number">{isPower ? `${show(row.rest)} of ${show(row.sum)}` : '–'}</td><td>{isPower ? scale.text : ''}</td></tr>
          {/each}
        </Table>
      {:else}<p role="status">{groups.length ? `No target of the group ${result.group} has an object and a property that the selected data contains.` : 'The mapping contains no provider with a group.'}</p>{/if}
      {const row = $derived(result.rows.find(isOpen))}
      {#if row}{#key series.keyOf(row)}<SeriesGaps {row} source={result.source} {selection} {data} {navigate} />{/key}{/if}
    {/if}
  {/snippet}
</Loader>
