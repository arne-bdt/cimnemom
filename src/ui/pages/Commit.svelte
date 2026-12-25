<script>
  import { query, read, readText } from '../lib/api.js'
  import * as model from '../lib/model.js'
  import { propertiesQuery, readObjects, namesQuery, readProperties } from '../lib/objects.js'
  import { MAX_STATEMENTS, changedObjects, readPatch } from '../lib/patch.js'
  import { localName } from '../lib/schema.js'
  import Loader from '../parts/Loader.svelte'
  import Table from '../parts/Table.svelte'
  import Time from '../parts/Time.svelte'
  let { selection, data } = $props()
  const MAX_OBJECTS = 200

  /** The names at a commit. The stored graphs have their full names, thus no context is necessary. */
  async function names(base, commit, objects, classes, signal) {
    if (!commit || !objects.length) return new Map()
    const rows = await query(base, new URLSearchParams({ commit }), namesQuery([...new Set(objects.map(({ iri }) => iri))], [...new Set(objects.map(({ graph }) => graph))], classes), signal)
    return readObjects(rows, classes)
  }

  const load = $derived.by(() => {
    const [{ base, schema }, id] = [data, selection.commit]
    return async (signal) => {
      const path = `${base}/version/commits/${encodeURIComponent(id)}`
      const commit = await read(path, signal)
      if (commit.additions + commit.deletions > MAX_STATEMENTS) return { commit, objects: null }
      const objects = changedObjects(readPatch(await readText(`${path}/changes`, signal)))
      const shown = objects.slice(0, MAX_OBJECTS)
      const properties = [...new Set(shown.flatMap((object) => object.properties.map(({ property }) => property)))]
      const classes = await schema()
      const [after, before, info] = await Promise.all([names(base, commit.id, shown, classes, signal), names(base, commit.parents[0], shown, classes, signal),
        properties.length ? query(base, new URLSearchParams({ commit: commit.id }), propertiesQuery(properties), signal).then(readProperties) : new Map()])
      return { commit, count: objects.length, info, objects: shown.map((object) => ({ ...object, ...(after.get(object.iri) ?? before.get(object.iri)), graph: object.graph,
        state: !before.has(object.iri) ? 'new' : !after.has(object.iri) ? 'deleted' : 'changed' })) }
    }
  })
  const show = (values, info) => values.map((value) => `${value.type === 'uri' ? localName(value.value) : value.value}${info?.unit && value.type === 'literal' ? ` ${info.unit}` : ''}`).join(', ') || '–'
  const link = (change) => model.writeSelection({ ...selection, ...model.NO_DETAILS, ...change })
  /** The working data gives the context in which the changed object is visible. */
  const objectLink = (object) => {
    const entry = data.entries.find((item) => item.data.data === object.graph)
    return link({ view: 'object', object: object.iri, mas: entry?.kind === 'grid' && entry.data.mas ? [entry.data.mas] : [], scenarioTime: entry && !entry.period ? entry.data.scenarioTime : '', start: '', version: '',
      at: object.state === 'deleted' ? selection.at : `commit=${selection.commit}` })
  }
</script>

<svelte:head><title>Commit {selection.commit.slice(-8)} – {selection.dataset} – cimnemom</title></svelte:head>

<h1>Commit {selection.commit.slice(-8)}</h1>
<Loader {load}>
  {#snippet children({ commit, objects, count, info })}
    <dl>
      <dt>Message</dt><dd>{commit.message || 'none'}</dd>
      <dt>Author and time</dt><dd>{commit.author}, <Time time={commit.time} /></dd>
      <dt>Identifier</dt><dd><code>{commit.id}</code></dd>
      <dt>Parents</dt><dd>{#each commit.parents as parent (parent)}<a href={link({ view: 'commit', commit: parent })}><code>{parent.slice(-8)}</code></a>{' '}{:else}none{/each}</dd>
    </dl>
    <p><a href={link({ view: 'overview', at: `commit=${commit.id}` })}>Show the data of this commit</a></p>
    <h2>Changed objects</h2>
    {#if !objects}
      <p>This commit adds {commit.additions.toLocaleString('en')} and deletes {commit.deletions.toLocaleString('en')} statements in {commit.graphs.length} graphs. This is too much for a list.</p>
    {:else if !objects.length}
      <p>This commit changed no objects of a model.</p>
    {:else}
      {#if count > objects.length}<p>These are the first {objects.length} of {count} objects.</p>{/if}
      {#each objects as object (`${object.graph} ${object.iri}`)}
        <h3>{#if object.state === 'deleted'}{object.name || localName(object.iri)}{:else}<a href={objectLink(object)}>{object.name || localName(object.iri)}</a>{/if}
          <span class="quiet">{localName(object.type ?? '')} – {object.state}</span></h3>
        <p class="quiet"><code>{object.graph}</code></p>
        <Table label={`Changes of ${object.name || object.iri}`} columns={['Property', 'Before', 'After']}>
          {#each object.properties as item (item.property)}
            <tr><th scope="row" title={item.property}>{localName(item.property)}</th><td class="text">{show(item.before, info.get(item.property))}</td><td class="text">{show(item.after, info.get(item.property))}</td></tr>
          {/each}
        </Table>
      {/each}
    {/if}
  {/snippet}
</Loader>
