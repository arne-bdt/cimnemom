<script>
  import { may } from '../lib/access.js'
  import { changeable } from '../lib/edit.js'
  import { withFirstData } from '../lib/firstdata.js'
  import * as model from '../lib/model.js'
  import { namesOfObjectQuery, readNamesOfObject } from '../lib/externalnames.js'
  import { ofProperty, readFindings } from '../lib/findings.js'
  import { NECESSARY_LINKS, possibleParts, readLinks } from '../lib/parts.js'
  import { namesOfProperties, readable } from '../lib/names.js'
  import { describe, factsQuery, linkCountsQuery, linksQuery, readFacts } from '../lib/objects.js'
  import { findBaseVoltage, needsVoltage, perUnit } from '../lib/perunit.js'
  import { BASE_POWER, settingOf } from '../lib/settings.js'
  import { useTerms } from '../lib/terms.svelte.js'
  import { placesQuery } from '@cimnemom/diagrams'
  import { isContainer } from '@cimnemom/hierarchy'
  import { localName, sourcesOf } from '@cimnemom/cim'
  import { branchOf, isEdit } from '../lib/session.js'
  import { readSeriesOf, isWhole } from '../lib/series.js'
  import { openContext, readNames, readProfileNames } from '../lib/view.js'
  import Chosen from '../parts/Chosen.svelte'
  import Copy from '../parts/Copy.svelte'
  import AbsentReports from '../parts/AbsentReports.svelte'
  import Findings from '../parts/Findings.svelte'
  import Gaps from '../parts/Gaps.svelte'
  import Loader from '../parts/Loader.svelte'
  import StartEdit from '../parts/StartEdit.svelte'
  import AbsentAuthorities from '../parts/AbsentAuthorities.svelte'
  import ObjectLink from '../parts/ObjectLink.svelte'
  import Table from '../parts/Table.svelte'
  import Path from '../parts/Path.svelte'
  import ProjectHint from '../parts/ProjectHint.svelte'
  import Profile from '../parts/Profile.svelte'
  import Term from '../parts/Term.svelte'
  import Values from '../parts/Values.svelte'
  let { selection, data, navigate, settings } = $props()
  const power = $derived(settingOf(settings.list, BASE_POWER).value)
  const terms = useTerms()
  let title = $state('Object')
  /** The container of the object in the grid structure. */
  const placeOf = (object) => isContainer(object.type) ? selection.object : object.groups.flatMap((group) => group.properties).find(({ name }) => name === 'Equipment.EquipmentContainer')?.values[0].value

  const load = $derived.by(() => {
    const [now, wanted] = [data, selection]
    return async (signal) => {
      const context = await openContext(now, wanted, signal)
      const { report, classes, graphs, ask } = context
      if (!graphs.length) return { report, object: null }
      const [factRows, countRows, linkRows] = await Promise.all([ask(factsQuery(wanted.object, graphs)), ask(linkCountsQuery(wanted.object, graphs)), ask(linksQuery(wanted.object, graphs))])
      const object = readFacts(factRows, classes)
      const users = countRows.filter((row) => row.property).map((row) => ({ property: row.property.value, count: Number(row.count.value),
        iris: linkRows.filter((other) => other.property.value === row.property.value && other.s.type === 'uri').map((other) => other.s.value) }))
        .sort((a, b) => localName(a.property).localeCompare(localName(b.property), 'en'))
      const iris = [...new Set([...factRows.filter((row) => row.value.type === 'uri').map((row) => row.value.value), ...linkRows.filter((row) => row.s.type === 'uri').map((row) => row.s.value)])]
      const isUsedBy = (name) => users.some((item) => localName(item.property) === name)
      const [names, { findings, absent }, places, links, external, profileNames, series] = await Promise.all([readNames(context, [...iris, wanted.object]), readFindings(now.base, report.commit, { mas: wanted.mas, scenarioTime: report.scenarioTime ?? '' }, wanted.object, signal),
        isUsedBy('DiagramObject.IdentifiedObject') ? Promise.all(sourcesOf(classes, graphs, 'DiagramObject').map((source) => ask(placesQuery(source, wanted.object)))) : [],
        isEdit(wanted) && object.isCreated ? ask(NECESSARY_LINKS).then(readLinks) : [], ask(namesOfObjectQuery(wanted.object)).then(readNamesOfObject), readProfileNames(now, wanted), readSeriesOf(context, wanted.object)])
      const results = new Set(now.entries.filter((entry) => entry.result).map((entry) => entry.data.data))
      await terms.load([...new Set([...factRows.map((row) => row.property.value), ...series.map(({ property }) => property)])].filter(Boolean))
      const voltage = factRows.some((row) => needsVoltage(terms.get(row.property.value)?.unit)) ? await findBaseVoltage(factRows, ask, graphs) : null
      title = object.name || names.get(wanted.object)?.label || localName(wanted.object)
      return { report, context, object: factRows.length ? object : null, users, possible: possibleParts(links, changeable(withFirstData(report.models, now.entries, classes)).filter((item) => !results.has(item.data)), classes, object.type), names, findings, absent, external, voltage, profileNames, series,
        diagrams: places.flat().map((row) => ({ id: row.diagram.value, name: row.name?.value || 'without a name' })), isOnMap: isUsedBy('Location.PowerSystemResources') }
    }
  })
</script>

<svelte:head><title>{title} – {selection.dataset} – cimnemom</title></svelte:head>

<Loader {load} title="The object did not load">
  {#snippet children({ report, context, object, users, names, findings, absent, diagrams, isOnMap, possible, external, voltage, profileNames, series })}
    {#if !object}
      <h1>Object</h1>
      <Gaps {report} {selection} />
      <p role="status">This context contains no facts about <code>{selection.object}</code>. {#if users?.length}Other objects refer to it.{/if}</p>
      <AbsentAuthorities {selection} entries={data.entries} />
    {:else}
      {const labels = $derived(namesOfProperties(object.groups.flatMap((group) => group.properties.map(({ property }) => property)), terms.mode))}
      <Path {context} {object} {selection} />
      <h1>{object.name || names.get(selection.object)?.label || localName(selection.object)}</h1>
      <p>{#if object.type}<a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'objects', type: object.type })}>{terms.mode === 'cim' ? localName(object.type) : readable(object.type)}</a> <Term iri={object.type} isIcon />{:else}No type{/if} <code>{selection.object}</code> <Copy text={selection.object} /></p>
      {#if external.length}<p>Names in other systems: {#each external as item, i}{i ? ', ' : ''}<span title={item.authority}>{item.system}</span> <strong>{item.name}</strong>{/each}</p>{/if}
      <p><StartEdit {selection} {navigate} change={{ view: 'edit' }}>Edit</StartEdit>{' '}{#if object.isCreated}<StartEdit {selection} {navigate} change={{ view: 'copy' }} kind="ghost">Make a copy</StartEdit>{' '}<Chosen {selection} {data} offered={{ iri: selection.object, name: object.name || names.get(selection.object)?.label || '', type: object.type }} isButton />{/if}</p>
      <ProjectHint {selection} {data} />
      {#if possible.length}
        <details><summary>Add a part</summary>
          <ul class="types">{#each possible as part (part.type + part.property)}<li><a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'edit', type: part.type, with: `${part.property} ${selection.object}` })}>{terms.mode === 'cim' ? localName(part.type) : readable(part.type)}</a> <Term iri={part.type} isIcon /></li>{/each}</ul>
        </details>
      {/if}
      {#if localName(object.type ?? '') === 'Substation' && may('EDIT') && (isEdit(selection) || branchOf(selection))}<p><a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'draw', with: selection.object })}>Make a diagram of this substation</a></p>{/if}
      {const place = $derived(placeOf(object))}
      {#if place || isOnMap || diagrams.length}
        <ul class="pages">{#if place}<li><a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'structure', object: place })}>Show in the grid structure</a></li>{/if}{#if isOnMap}<li><a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'map', with: selection.object })}>Show on the map</a></li>{/if}
          {#each diagrams as diagram (diagram.id)}<li><a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'diagram', object: diagram.id, with: selection.object })}>Show on the diagram {diagram.name}</a></li>{/each}</ul>
      {/if}
      <Gaps {report} {selection} />
      {#if !object.isCreated}<p class="problem">No profile in this context creates this object. The data only describes it.</p>{/if}
      {#if object.contradictions.length}
        <section class="problem">
          <h2>Different values</h2>
          <ul>{#each object.contradictions as item}<li><Term iri={item.property} />: <code>{item.graph}</code> contains <Values values={item.values} property={item.property} {names} {selection} />, but <code>{item.firstGraph}</code> contains <Values values={object.groups.flatMap((group) => group.properties).find(({ property }) => property === item.property)?.values ?? []} property={item.property} {names} {selection} />.</li>{/each}</ul>
        </section>
      {/if}
      {const general = $derived(findings.filter(({ path }) => !path.length || !labels.has(path[0])))}
      {#if general.length}<section class="problem"><h2>Results of the validation</h2><Findings findings={general} {selection} /></section>{/if}
      <AbsentReports {absent} {selection} />
      {#snippet relative({ property, values })}
        {const text = $derived(values.length === 1 ? perUnit(values[0].value, terms.get(property)?.unit, power, voltage) : '')}
        {#if text}{' '}<span class="quiet" title={`Per unit, with the base power ${power} MVA${needsVoltage(terms.get(property).unit) ? ` and the base voltage ${voltage} kV` : ''}`}>{text}</span>{/if}
      {/snippet}
      {#each object.groups as group (group.graph)}
        <h2>{profileNames.get(group.profile) ?? 'Values from the profile'}{' '}<Profile of={group.profile} /></h2>
        <div class="by-profile"><Table label={`Values from the profile ${group.profile}`} columns={['Property', 'Profile', 'Value', 'Description']}>
          {#each group.properties as item (item.property)}
            <tr><th scope="row"><Term iri={item.property} name={labels.get(item.property)} /></th><td><Profile of={group.profile} /></td>
              <td class="text"><Values values={item.values} property={item.property} {names} {selection} hasTypes />{@render relative(item)}<Findings findings={ofProperty(findings, item.property)} {selection} /></td>
              <td class="text"><div class="short">{describe(terms.get(item.property), group.profile)}</div></td></tr>
          {/each}
        </Table></div>
      {/each}
      {#if series.length}
        <h2>Values from series</h2>
        <Table label="Values from series" columns={['Series', 'Property', 'Profile', 'Group', { text: 'Share in %', isNumber: true }, { text: 'Sum of all shares in %', isNumber: true }, 'Target']}>
          {#each series as item (`${item.target} ${item.series} ${item.property}`)}
            <tr><th scope="row">{#if item.series}<ObjectLink {selection} object={{ iri: item.series, name: item.name }} />{:else}–{/if}</th><td>{#if item.property}<Term iri={item.property} name={labels.get(item.property)} />{:else}–{/if}</td><td><Profile of={item.profile} /></td><td>{item.group || '–'}</td>
              <td class="number">{item.share ?? '–'}</td><td class="number">{#if item.sum !== null && !isWhole(item.sum / 100)}<span class={['mark', item.sum > 100 ? 'missing' : 'outdated']} title="The sum of all shares is usually 100 %.">{item.sum > 100 ? '✖' : '▲'}</span>{' '}{/if}{item.sum ?? '–'}</td>
              <td><ObjectLink {selection} object={{ iri: item.target, name: '' }} text="Show the target" /></td></tr>
          {/each}
        </Table>
      {/if}
      <details><summary>Origin of the values</summary>
        <ul>{#each object.groups as group (group.graph)}<li><Profile of={group.profile} />{' '}{group.isHome ? 'creates this object' : 'adds more values'}: <code>{group.graph}</code></li>{/each}</ul></details>
    {/if}
    {#if users?.length}
      <h2>Objects that refer to this object</h2>
      {#each users as { property, count, iris } (property)}
        <details open={count <= 20}>
          <summary><strong title={property}>{terms.mode === 'cim' ? localName(property) : `${readable(names.get(iris[0])?.type ?? property)}: ${readable(property)}`}</strong> <span class="quiet">{count.toLocaleString('en')}</span></summary>
          <ul>
            {#each iris as iri (iri)}<li><ObjectLink {selection} object={names.get(iri) ?? { iri, name: '' }} /> <span class="quiet">{names.has(iri) ? readable(names.get(iri).type) : ''}</span></li>{/each}
            {#if iris.length < count}<li class="quiet">and {(count - iris.length).toLocaleString('en')} more</li>{/if}
          </ul>
        </details>
      {/each}
    {/if}
  {/snippet}
</Loader>
