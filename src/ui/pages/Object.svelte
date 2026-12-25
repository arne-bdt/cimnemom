<script>
  import { may } from '../lib/access.js'
  import * as model from '../lib/model.js'
  import { factsQuery, linkCountsQuery, linksQuery, propertiesQuery, readFacts, readProperties } from '../lib/objects.js'
  import { placesQuery, sourcesOf } from '../lib/picture.js'
  import { localName } from '../lib/schema.js'
  import { branchOf, isEdit } from '../lib/session.js'
  import { openContext, readNames } from '../lib/view.js'
  import ContextForm from '../parts/ContextForm.svelte'
  import Gaps from '../parts/Gaps.svelte'
  import Loader from '../parts/Loader.svelte'
  import StartEdit from '../parts/StartEdit.svelte'
  import ObjectLink from '../parts/ObjectLink.svelte'
  import Table from '../parts/Table.svelte'
  import Value from '../parts/Value.svelte'
  let { selection, data, navigate } = $props()
  let title = $state('Object')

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
      const properties = [...new Set(factRows.map((row) => row.property.value))]
      const isUsedBy = (name) => users.some((item) => localName(item.property) === name)
      const [names, propertyRows, places] = await Promise.all([readNames(context, iris), properties.length ? ask(propertiesQuery(properties)) : [],
        isUsedBy('DiagramObject.IdentifiedObject') ? Promise.all(sourcesOf(classes, graphs, 'DiagramObject').map((source) => ask(placesQuery(source, wanted.object)))) : []])
      title = object.name || localName(wanted.object)
      return { report, object: factRows.length ? object : null, users, names, properties: readProperties(propertyRows),
        diagrams: places.flat().map((row) => ({ id: row.diagram.value, name: row.name?.value || 'without a name' })), isOnMap: isUsedBy('Location.PowerSystemResources') }
    }
  })
</script>

<svelte:head><title>{title} – {selection.dataset} – cimnemom</title></svelte:head>

<ContextForm entries={data.entries} {selection} {navigate} isShort />
<Loader {load}>
  {#snippet children({ report, object, users, names, properties, diagrams, isOnMap })}
    {#if !object}
      <h1>Object</h1>
      <Gaps {report} {selection} />
      <p role="status">This context contains no facts about <code>{selection.object}</code>. {#if users?.length}Other objects refer to it.{/if}</p>
    {:else}
      <h1>{object.name || localName(selection.object)}</h1>
      <p>{#if object.type}<a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'objects', type: object.type })} title={object.type}>{localName(object.type)}</a>{:else}No type{/if} <code>{selection.object}</code></p>
      <p><StartEdit {selection} {navigate} change={{ view: 'edit' }}>Edit</StartEdit></p>
      {#if localName(object.type ?? '') === 'Substation' && may('EDIT') && (isEdit(selection) || branchOf(selection))}<p><a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'draw', with: selection.object })}>Make a diagram of this substation</a></p>{/if}
      {#if isOnMap || diagrams.length}
        <ul class="pages">{#if isOnMap}<li><a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'map', with: selection.object })}>Show on the map</a></li>{/if}
          {#each diagrams as diagram (diagram.id)}<li><a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'diagram', object: diagram.id, with: selection.object })}>Show on the diagram {diagram.name}</a></li>{/each}</ul>
      {/if}
      <Gaps {report} {selection} />
      {#if !object.isCreated}<p class="problem">No profile in this context creates this object. The data only describes it.</p>{/if}
      {#if object.contradictions.length}
        <section class="problem">
          <h2>Different values</h2>
          <ul>{#each object.contradictions as item}<li>{item.name}: <code>{item.graph}</code> contains {item.values.map((value) => value.value).join(', ')}, but <code>{item.firstGraph}</code> contains a different value.</li>{/each}</ul>
        </section>
      {/if}
      {#each object.groups as group (group.graph)}
        <h2>{group.profile}{group.isHome ? '' : ': more values'}</h2>
        <p class="quiet"><code>{group.graph}</code>{group.isHome ? ' creates this object.' : ' describes this object.'}</p>
        <Table label={`Values from ${group.graph}`} columns={['Property', 'Value', 'Description']}>
          {#each group.properties as item (item.property)}
            <tr><th scope="row" title={item.property}>{item.name}</th>
              <td class="text">{#each item.values as value}<div><Value {value} info={properties.get(item.property)} {names} {selection} /></div>{/each}</td>
              <td class="text"><div class="short" title={properties.get(item.property)?.comment}>{properties.get(item.property)?.comment ?? ''}</div></td></tr>
          {/each}
        </Table>
      {/each}
    {/if}
    {#if users?.length}
      <h2>Objects that refer to this object</h2>
      {#each users as { property, count, iris } (property)}
        <details open={count <= 20}>
          <summary><strong title={property}>{localName(property)}</strong> <span class="quiet">{count.toLocaleString('en')}</span></summary>
          <ul>
            {#each iris as iri (iri)}<li><ObjectLink {selection} object={names.get(iri) ?? { iri, name: '' }} /> <span class="quiet">{localName(names.get(iri)?.type ?? '')}</span></li>{/each}
            {#if iris.length < count}<li class="quiet">and {(count - iris.length).toLocaleString('en')} more</li>{/if}
          </ul>
        </details>
      {/each}
    {/if}
  {/snippet}
</Loader>
