<script>
  import { Button, Select, SelectItem } from 'carbon-components-svelte'
  import { localName, profileOf } from '@cimnemom/cim'
  import { may } from '../lib/access.js'
  import { readCalculations } from '../lib/calculations.js'
  import * as differences from '../lib/differences.js'
  import * as model from '../lib/model.js'
  import { counted, readable } from '../lib/names.js'
  import { useTerms } from '../lib/terms.svelte.js'
  import { scaleOf, showNumber } from '../lib/units.js'
  import { openContext, readNames } from '../lib/view.js'
  import ContextForm from '../parts/ContextForm.svelte'
  import Loader from '../parts/Loader.svelte'
  import ObjectLink from '../parts/ObjectLink.svelte'
  import Profile from '../parts/Profile.svelte'
  import Table from '../parts/Table.svelte'
  import Term from '../parts/Term.svelte'
  import Values from '../parts/Values.svelte'
  let { selection, data, navigate } = $props()
  const terms = useTerms()
  const other = $derived(differences.readOther(selection.with))
  const page = $derived(Number(selection.page) || 0)
  const authorities = $derived([...new Set(data.entries.filter((entry) => entry.kind === 'grid').map((entry) => entry.data.mas).filter(Boolean))].sort())
  /** A different state has different groups. Thus the selected group is not valid any more. */
  const change = (part) => navigate({ with: differences.writeOther({ ...other, ...part }), page: '' })
  const upper = (text) => text[0].toUpperCase() + text.slice(1)
  const KINDS = { NEW: 'New objects', DELETED: 'Missing objects' }

  const load = $derived.by(() => {
    const [now, current, wanted, group, at] = [data, { ...selection, start: '', version: '' }, other, selection.graph && selection.type ? { graph: selection.graph, kind: selection.mode || 'VALUE', name: selection.type } : null, page]
    return async (signal) => {
      const [entries, calculations] = await Promise.all([wanted.at && wanted.at !== current.at ? differences.readEntries(now.base, wanted.at, signal) : now.entries,
        may('EDIT') ? readCalculations(now.base, signal).catch(() => []) : []])
      // With only one scenario time, the page also needs it to compare the two states.
      const own = model.withTime(current, now.entries)
      const here = { ...own, scenarioTime: own.scenarioTime || (model.scenarioTimes(now.entries.filter((entry) => !own.mas.length || own.mas.includes(entry.data.mas))).at(-1) ?? '') }
      const there = differences.selectionOf(here, wanted, entries)
      const results = calculations.filter((item) => item.branch && item.status === 'DONE').map((item) => ({ at: `branch=${item.branch}`, text: `the power flow of ${model.showTime(item.created)}` }))
      const facts = { here, there, times: model.scenarioTimes(entries.filter((entry) => !there.mas.length || there.mas.includes(entry.data.mas))), results }
      if (differences.isSameState(here, there)) return { ...facts, report: null }
      const report = await differences.readDifferences(now.base, here, there, group, at, signal)
      if (!report.items) return { ...facts, report }
      const iris = [...new Set(report.items.flatMap((item) => [item.object, ...[...item.before, ...item.after].filter(({ type }) => type === 'uri').map(({ value }) => value)]))]
      const contexts = await Promise.all([openContext({ ...now, entries }, { ...current, ...there }, signal), openContext(now, here, signal)])
      const names = await Promise.all(contexts.map((context) => readNames(context, iris)))
      return { ...facts, report, names: new Map(names.flatMap((map) => [...map])), known: names[1] }
    }
  })
  const versionName = (at, results) => {
    const [type, name] = model.versionParameters(at)[0] ?? ['branch', 'main']
    return results.find((item) => item.at === at)?.text ?? (type === 'commit' ? `commit ${name.slice(-8)}` : name)
  }
  const isCim = $derived(terms.mode === 'cim')
  const nameOf = (iri) => isCim ? localName(iri) : readable(iri)
  /** The class that defines a property, or the class of the new objects. */
  const classOf = (group) => { const name = localName(group.name).split('.')[0]; return isCim ? name : readable(name) }
  const whatOf = (group) => KINDS[group.kind] ?? nameOf(group.name)
  const open = (group) => navigate({ graph: group.graph, type: group.name, mode: group.kind === 'VALUE' ? '' : group.kind, page: '' })
  const show = (node) => node.scrollIntoView({ block: 'center', behavior: matchMedia('(prefers-reduced-motion: reduce)').matches ? 'auto' : 'smooth' })
</script>

<svelte:head><title>Compare – {selection.dataset} – cimnemom</title></svelte:head>

<h1>Compare</h1>
<ContextForm entries={data.entries} {selection} {navigate} isShort />
<Loader {load} title="The comparison did not load">
  {#snippet children({ here, there, times, results, report, names, known })}
    {const [hereName, thereName] = $derived(differences.namesOfStates(here, there, (at) => versionName(at, results), model.showAuthority))}
    <div class="row">
      <Select size="sm" labelText="Compare with the version" selected={other.at} on:update={(event) => event.detail !== other.at && change({ at: event.detail, scenarioTime: '' })}>
        <SelectItem value="" text={`the same (${versionName(selection.at, results)})`} />
        {#each data.refs as ref (ref.type + ref.name)}{#if `${ref.type}=${ref.name}` !== (selection.at || 'branch=main')}<SelectItem value={`${ref.type}=${ref.name}`} text={`${ref.type} ${ref.name}`} />{/if}{/each}
        {#each results as item (item.at)}{#if item.at !== selection.at}<SelectItem value={item.at} text={item.text} />{/if}{/each}
        {#if other.at && !data.refs.some((ref) => `${ref.type}=${ref.name}` === other.at) && !results.some((item) => item.at === other.at)}<SelectItem value={other.at} text={versionName(other.at, results)} />{/if}
      </Select>
      {#if times.length > 1}
        <Select size="sm" labelText="and the scenario time" selected={there.scenarioTime} on:update={(event) => event.detail !== there.scenarioTime && change({ scenarioTime: event.detail })}>
          {#each times as time (time)}<SelectItem value={time} text={model.showTime(time)} />{/each}
        </Select>
      {/if}
      {#if authorities.length > 1}
        <Select size="sm" labelText="and the authority" selected={other.mas[0] ?? ''} on:update={(event) => event.detail !== (other.mas[0] ?? '') && change({ mas: event.detail ? [event.detail] : [], scenarioTime: '' })}>
          <SelectItem value="" text="the same" />
          {#each authorities as authority (authority)}<SelectItem value={authority} text={model.showAuthority(authority)} />{/each}
        </Select>
      {/if}
    </div>
    {#if !report}
      <p role="status">These are the same data. Select a different version, time or authority.</p>
    {:else}
      {const groups = $derived(differences.sortGroups(report.groups))}
      {const selected = $derived(groups.find((group) => differences.isGroup(group, selection)))}
      <p role="status">{groups.length ? `${upper(hereName)} is different from ${thereName}.` : `The data that ${hereName} and ${thereName} both contain is the same.`}</p>
      {#each differences.missingTexts(report.graphs, hereName, thereName) as text (text)}<p>{text}</p>{/each}
      {#if report.limited}<p class="quiet">You cannot see all data. Thus there are possibly more differences.</p>{/if}
      {#if groups.length}
        <Table label="Differences" columns={['Difference', 'Class', 'Profile', { text: 'Objects', isNumber: true }, { text: 'Largest difference', isNumber: true }, { text: 'Sum', isNumber: true }, 'Unit']}>
          {#each groups as group (`${group.kind} ${group.graph} ${group.name}`)}
            {const unit = $derived(terms.get(group.name)?.unit)}
            {const scale = $derived(scaleOf([String(group.largest ?? '')], unit))}
            <tr><th scope="row"><button type="button" class="plain" aria-pressed={group === selected} onclick={() => open(group)}>{whatOf(group)}</button> <Term iri={group.name} isIcon /></th><td>{classOf(group)}</td>
              <td><Profile of={profileOf(group.graph)} /></td><td class="number">{group.count.toLocaleString('en')}</td>
              <td class="number">{group.largest === undefined ? '' : showNumber(String(group.largest), scale.shift)}</td>
              <td class="number">{differences.hasSum(group, unit) ? showNumber(String(group.sum), scale.shift) : ''}</td><td>{group.largest === undefined ? '' : scale.text}</td></tr>
          {/each}
        </Table>
      {/if}
      {#if selected && report.items}
        {const isValue = $derived(selected.kind === 'VALUE')}
        {const unit = $derived(terms.get(selected.name)?.unit)}
        {const scale = $derived(scaleOf(report.items.flatMap((item) => [...item.before, ...item.after]).map(({ value }) => value), unit))}
        {const title = $derived(`${classOf(selected)}: ${whatOf(selected)}`)}
        {const isNumber = $derived(selected.largest !== undefined)}
        {const unitText = $derived(scale.text ? ` (${scale.text})` : '')}
        {#key title}<h2 {@attach show}>{title}</h2>{/key}
        <Table label={title} columns={['Object', 'Type', ...isValue ? [...differences.headersOf(thereName, hereName), ...isNumber ? ['Difference'] : []].map((text) => ({ text: `${text}${unitText}`, isNumber })) : []]}>
          {#each report.items as item (item.object)}
            {const object = $derived(names.get(item.object) ?? { iri: item.object, name: '', type: '' })}
            <tr><th scope="row"><ObjectLink selection={{ ...selection, ...known.has(item.object) ? here : there }} {object} /></th><td>{object.type ? nameOf(object.type) : ''}</td>
              {#if isValue}
                <td class={isNumber ? 'number' : 'text'}><Values values={item.before} property={selected.name} {names} scale={unit ? scale : null} /></td><td class={isNumber ? 'number' : 'text'}><Values values={item.after} property={selected.name} {names} scale={unit ? scale : null} /></td>
                {#if isNumber}<td class="number">{item.difference === undefined ? '' : showNumber(String(item.difference), scale.shift)}</td>{/if}
              {/if}</tr>
          {/each}
        </Table>
        {#if selected.count > differences.ROWS}
          <div class="row"><Button size="small" kind="ghost" disabled={!page} on:click={() => navigate({ page: page > 1 ? String(page - 1) : '' })}>Previous</Button>
            <span>{page * differences.ROWS + 1} to {Math.min(selected.count, (page + 1) * differences.ROWS)} of {counted(selected.count, 'object')}</span>
            <Button size="small" kind="ghost" disabled={(page + 1) * differences.ROWS >= selected.count} on:click={() => navigate({ page: String(page + 1) })}>Next</Button></div>
        {/if}
      {/if}
    {/if}
  {/snippet}
</Loader>
